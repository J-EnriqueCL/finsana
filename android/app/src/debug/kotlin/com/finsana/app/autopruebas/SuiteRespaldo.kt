package com.finsana.app.autopruebas

import android.net.Uri
import com.finsana.app.Servicios
import com.finsana.app.datos.Migraciones
import com.finsana.app.datos.Respaldo
import com.finsana.app.json.Json
import com.finsana.app.respaldo.Fase
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import java.math.BigDecimal
import java.util.concurrent.Callable

/**
 * Bloque 5: respaldo y restauración sobre SQLite REAL con un «sistema de archivos» en memoria (los selectores del sistema no se
 * pueden manejar desde aquí; el flujo con ellos se prueba aparte, en la interfaz). Cubre el formato, la validación completa, los
 * archivos dañados o manipulados, la confirmación explícita, la atomicidad y la conservación de los identificadores.
 */
object SuiteRespaldo {

    internal fun uri(nombre: String): Uri = Uri.parse("mem://$nombre")

    internal fun esperar(r: Resp, estado: Int, codigo: String? = null, contexto: String) {
        afirmar(r.estado == estado && (codigo == null || r.codigo == codigo)) { "$contexto: esperado $estado ${codigo ?: ""}, obtenido ${r.estado} ${r.texto}" }
    }

    private fun id(r: Resp): Long = (r.mapa["id"] as BigDecimal).toLong()

    internal fun mov(s: Servicios, tipo: String, monto: String, fecha: String, categoria: String? = null, deuda: Long? = null): Long {
        val cuerpo = mutableMapOf<String, Any?>("tipo" to tipo, "monto" to monto, "fecha" to fecha)
        if (categoria != null) cuerpo["categoria"] = categoria
        if (deuda != null) cuerpo["deudaId"] = deuda
        val r = llamar(s, "POST", "/api/v1/movimientos", cuerpo)
        esperar(r, 201, contexto = "alta de $tipo")
        return id(r)
    }

    /** Datos completos y variados: patrimonio, movimientos, un mes cerrado con saldos y un análisis; y un hueco en los identificadores. */
    internal fun poblar(s: Servicios): Long {
        val deuda = s.deudaService.crear(1, DatosDeuda("Tarjeta Ñandú", TipoDeuda.TARJETA_CREDITO, BigDecimal("1000.50"), BigDecimal("600"), BigDecimal("36.00"), true)).id
        val caja = s.activoService.crear(1, DatosActivo("Caja «ahorro»", TipoActivo.LIQUIDO, BigDecimal("5000"))).id
        s.activoService.definirReservaEmergencia(1, caja, true)
        s.activoService.crear(1, DatosActivo("Fondo", TipoActivo.INVERSION, BigDecimal("2000")))
        s.pasivoService.crear(1, DatosPasivo("Préstamo familiar", BigDecimal("300")))
        mov(s, "INGRESO", "10000", "2026-10-01", "SALARIO")
        mov(s, "GASTO", "4000.55", "2026-10-03", "VIVIENDA")
        mov(s, "PAGO_DEUDA", "500", "2026-10-15", deuda = deuda)
        // Un movimiento creado y borrado: deja el contador de identificadores por encima del máximo presente.
        val borrado = mov(s, "GASTO", "1", "2026-09-05", "SALUD")
        esperar(llamar(s, "DELETE", "/api/v1/movimientos/$borrado"), 204, contexto = "baja")
        mov(s, "GASTO", "2", "2026-09-06", "SALUD")
        esperar(
            llamar(
                s, "PUT", "/api/v1/periodos/2026-10/saldos",
                mapOf(
                    "fechaSaldo" to "2026-10-31", "procedencia" to "DECLARADO_USUARIO", "activosTotales" to "10000", "activosLiquidos" to "5000",
                    "inversiones" to "2000", "reservaEmergencia" to "3000", "saldoDeudas" to "1000", "pasivosRegistrados" to "300",
                    "cuotasPrevistas" to "600", "gastoEsencialEstimado" to "2000",
                ),
            ),
            200, contexto = "saldos",
        )
        esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
        val analisis = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
        esperar(analisis, 201, contexto = "análisis")
        return id(analisis)
    }

    /** Todo lo que la interfaz puede leer, como texto exacto: dos fotografías iguales significan datos idénticos. */
    internal fun fotografia(s: Servicios, analisis: Long?): String = buildString {
        for (ruta in listOf(
            "/activos", "/deudas", "/pasivos", "/movimientos?mes=2026-10&tamano=100", "/movimientos?mes=2026-09&tamano=100",
            "/periodos/2026-10", "/periodos/2026-09", "/periodos/2026-10/analisis",
        )) appendLine("$ruta => ${llamar(s, "GET", "/api/v1$ruta").texto}")
        if (analisis != null) appendLine("/analisis/$analisis => ${llamar(s, "GET", "/api/v1/analisis/$analisis").texto}")
    }

    internal fun exportarA(s: Servicios, e: Entorno, nombre: String): ByteArray {
        s.respaldo.selector = SelectorFalso()
        val e1 = s.respaldo.exportar()
        igual(Fase.ESPERANDO_SELECTOR, e1.fase, "tras pedir exportar")
        s.respaldo.procesarGuardado(uri(nombre))
        val st = s.respaldo.estado()
        igual(Fase.EXPORTADO, st.fase, "tras guardar: ${st.mensaje}")
        return e.archivos.archivos.getValue(uri(nombre).toString())
    }

    /** Elige el archivo y lo valida (sin confirmar). */
    internal fun abrirArchivo(s: Servicios, nombre: String) = s.respaldo.apply {
        selector = SelectorFalso()
        seleccionarRestauracion()
        procesarAbierto(uri(nombre))
    }.estado()

    private fun reFirmar(bytes: ByteArray, editar: (Respaldo.Contenido) -> Respaldo.Contenido): ByteArray {
        val a = Respaldo.interpretar(bytes)
        return Respaldo.serializar(editar(a.contenido), a.esquema, a.creadoEn)
    }

    private fun conFilas(c: Respaldo.Contenido, tabla: String, cambio: (List<Map<String, Any?>>) -> List<Map<String, Any?>>) =
        Respaldo.Contenido(c.tablas + (tabla to cambio(c.tablas.getValue(tabla))), c.secuencias)

    private fun conEncabezado(bytes: ByteArray, cambio: (Map<String, Any?>) -> Map<String, Any?>): ByteArray {
        val salto = bytes.indexOf('\n'.code.toByte())
        @Suppress("UNCHECKED_CAST")
        val enc = Json.leer(String(bytes, 0, salto, Charsets.UTF_8)) as Map<String, Any?>
        return Json.escribir(cambio(enc)).toByteArray(Charsets.UTF_8) + bytes.copyOfRange(salto, bytes.size)
    }

    fun suite(): Suite = Suite("Respaldo").apply {

        caso("exportar y restaurar en otra base reproduce TODO idéntico y conserva los contadores de identificadores") { e ->
            val origen = e.nueva("rb1.db")
            val analisis = poblar(origen)
            val esperado = fotografia(origen, analisis)
            val archivo = exportarA(origen, e, "r1")
            // El archivo trae encabezado propio y no está vacío.
            val encabezado = Json.leer(String(archivo, 0, archivo.indexOf('\n'.code.toByte()), Charsets.UTF_8)) as Map<*, *>
            igual("finsana-respaldo", encabezado["formato"], "formato")
            igual(Migraciones.VERSION_ACTUAL.toString(), (encabezado["esquema"] as BigDecimal).toPlainString(), "esquema")
            val secOrigen = origen.almacen.bd.rawQuery("SELECT seq FROM sqlite_sequence WHERE name='movimiento'", null).use { it.moveToFirst(); it.getLong(0) }

            // Otra base, con OTROS datos que deben desaparecer.
            val destino = e.nueva("rb2.db")
            destino.activoService.crear(1, DatosActivo("Se perderá", TipoActivo.OTRO, BigDecimal("9.99")))
            mov(destino, "GASTO", "7", "2026-08-01", "SALUD")
            val st = abrirArchivo(destino, "r1")
            igual(Fase.VALIDADO, st.fase, "validado: ${st.mensaje}")
            igual(fotografia(destino, null).length > 0, true, "sigue leyéndose")
            // Nada cambia hasta confirmar.
            igual("Se perderá", destino.activoService.listar(1).single().nombre, "los datos actuales siguen intactos antes de confirmar")
            val resumen = (st.detalle!!["respaldo"] as Map<*, *>)
            igual(4, resumen["movimientos"], "el resumen cuenta los movimientos del respaldo (3 de octubre y 1 de septiembre; el borrado no cuenta)")
            igual(1, (st.detalle!!["actual"] as Map<*, *>)["movimientos"], "y los actuales")
            val hecho = destino.respaldo.confirmarRestauracion(st.huella!!)
            igual(Fase.RESTAURADO, hecho.fase, "restaurado")
            igual(esperado, fotografia(destino, analisis), "la restauración reproduce los datos exactamente (importes, análisis, traza, evidencia)")
            // Los contadores se conservan: el siguiente id no reutiliza uno ya usado (aunque se haya borrado).
            val secDestino = destino.almacen.bd.rawQuery("SELECT seq FROM sqlite_sequence WHERE name='movimiento'", null).use { it.moveToFirst(); it.getLong(0) }
            afirmar(secDestino >= secOrigen) { "contador de movimientos: $secDestino < $secOrigen" }
            val nuevo = mov(destino, "GASTO", "3", "2026-09-07", "SALUD")
            afirmar(nuevo > secOrigen) { "el movimiento nuevo ($nuevo) debe tener un id mayor que el contador original ($secOrigen)" }
            // Restaurar el mismo archivo encima de los mismos datos también funciona (idempotente).
            val st2 = abrirArchivo(origen, "r1")
            origen.respaldo.confirmarRestauracion(st2.huella!!)
            igual(esperado, fotografia(origen, analisis), "restaurar sobre los mismos datos los deja iguales")
        }

        caso("un respaldo validado no cambia nada hasta confirmar; cancelar descarta y la huella debe coincidir") { e ->
            val s = e.nueva("rb3.db")
            val analisis = poblar(s)
            exportarA(s, e, "r3")
            val otra = e.nueva("rb3b.db")
            otra.activoService.crear(1, DatosActivo("Propio", TipoActivo.LIQUIDO, BigDecimal("1")))
            val antes = fotografia(otra, null)
            val st = abrirArchivo(otra, "r3")
            igual(Fase.VALIDADO, st.fase, "validado")
            igual(antes, fotografia(otra, null), "validar no toca los datos")
            lanza<com.finsana.shared.domain.ConflictoException>("huella distinta") { otra.respaldo.confirmarRestauracion("0".repeat(64)) }
            igual(antes, fotografia(otra, null), "una huella distinta no restaura nada")
            igual(Fase.INACTIVO, otra.respaldo.cancelar().fase, "cancelar")
            lanza<com.finsana.shared.domain.ConflictoException>("confirmar tras cancelar") { otra.respaldo.confirmarRestauracion(st.huella!!) }
            igual(antes, fotografia(otra, null), "nada cambió")
            check(analisis > 0)
        }

        caso("los archivos vacíos, ajenos, truncados, alterados o de otra versión se rechazan sin cambiar nada") { e ->
            val origen = e.nueva("rb4.db")
            poblar(origen)
            val bueno = exportarA(origen, e, "bueno")
            val s = e.nueva("rb4b.db")
            s.activoService.crear(1, DatosActivo("Intacto", TipoActivo.LIQUIDO, BigDecimal("42")))
            val antes = fotografia(s, null)
            var n = 0
            fun rechaza(nombre: String, bytes: ByteArray, texto: String) {
                val destino = "malo${n++}"
                e.archivos.archivos[uri(destino).toString()] = bytes
                val st = abrirArchivo(s, destino)
                igual(Fase.ERROR, st.fase, "$nombre: fase (${st.mensaje})")
                afirmar(st.mensaje!!.contains(texto)) { "$nombre: el mensaje debía contener «$texto»: ${st.mensaje}" }
                afirmar(st.mensaje!!.contains("No se cambió nada")) { "$nombre: debe decir que no se cambió nada: ${st.mensaje}" }
                igual(antes, fotografia(s, null), "$nombre: los datos no cambiaron")
                lanza<com.finsana.shared.domain.ConflictoException>("$nombre: no debe quedar nada que confirmar") { s.respaldo.confirmarRestauracion("a".repeat(64)) }
            }
            rechaza("archivo vacío", ByteArray(0), "vacío")
            rechaza("texto cualquiera", "hola, esto no es un respaldo".toByteArray(), "no es un respaldo")
            rechaza("otro formato", conEncabezado(bueno) { it + ("formato" to "otra-cosa") }, "no es un respaldo")
            rechaza("versión de formato desconocida", conEncabezado(bueno) { it + ("version" to 2) }, "no es compatible")
            rechaza("datos de una versión más nueva", conEncabezado(bueno) { it + ("esquema" to 99) }, "más nueva")
            rechaza("datos de una versión anterior a los respaldos", conEncabezado(bueno) { it + ("esquema" to 2) }, "anterior")
            rechaza("tamaño del cuerpo que no coincide", conEncabezado(bueno) { it + ("bytesCuerpo" to 5) }, "incompleto")
            rechaza("huella que no coincide", conEncabezado(bueno) { it + ("huellaCuerpo" to "0".repeat(64)) }, "huella")
            rechaza("archivo truncado", bueno.copyOf(bueno.size - 7), "incompleto")
            val alterado = bueno.copyOf().also { it[it.size - 30] = (it[it.size - 30].toInt() xor 0x01).toByte() }
            rechaza("un byte alterado", alterado, "huella")
            // Manipulaciones «bien firmadas»: la huella es válida, pero el contenido no.
            rechaza("monto negativo (la base lo rechaza)", reFirmar(bueno) { c -> conFilas(c, "movimiento") { f -> f.mapIndexed { i, m -> if (i == 0) m + ("monto" to "-5.00") else m } } }, "rechaza")
            rechaza("pago a una deuda inexistente (clave foránea)", reFirmar(bueno) { c -> conFilas(c, "movimiento") { f -> f.map { m -> if (m["tipo"] == "PAGO_DEUDA") m + ("deuda_id" to 9999L) else m } } }, "rechaza")
            rechaza("usuario repetido", reFirmar(bueno) { c -> conFilas(c, "usuario") { f -> f + f } }, "rechaza")
            rechaza("saldos que no son del último día del mes (análisis incoherente)", reFirmar(bueno) { c -> conFilas(c, "analisis_financiero") { f -> f.map { m -> m + ("fecha_saldo" to "2026-10-15") } } }, "rechaza")
            rechaza("tabla faltante", reFirmar(bueno) { c -> Respaldo.Contenido(c.tablas - "recomendacion", c.secuencias) }, "tablas esperadas")
            rechaza("columna de más", reFirmar(bueno) { c -> conFilas(c, "deuda") { f -> f.map { m -> m + ("extra" to "x") } } }, "columnas")
            rechaza("columna faltante", reFirmar(bueno) { c -> conFilas(c, "deuda") { f -> f.map { m -> m - "nombre" } } }, "columnas")
        }

        caso("una restauración que falla a mitad se revierte por completo y deja los datos anteriores") { e ->
            val s = e.nueva("rb5.db")
            val analisis = poblar(s)
            val antes = fotografia(s, analisis)
            val bueno = s.transacciones.lectura("prueba") { Respaldo.leer(s.almacen.bd) }
            // La fila rota va en una tabla POSTERIOR a otras ya borradas y reinsertadas: el fallo ocurre con la base a medio reemplazar.
            val roto = conFilas(bueno, "movimiento") { f -> f.mapIndexed { i, m -> if (i == 2) m + ("monto" to "-1.00") else m } }
            lanza<RuntimeException>("aplicar un contenido roto") { s.transacciones.escritura("prueba") { Respaldo.aplicar(s.almacen.bd, roto) } }
            igual(antes, fotografia(s, analisis), "tras el fallo, TODO sigue exactamente igual")
            // Fuera de una transacción, aplicar se niega.
            lanza<IllegalStateException>("aplicar sin transacción") { Respaldo.aplicar(s.almacen.bd, bueno) }
            // Y un contenido bueno sí se aplica, en la misma conexión, sin secuelas del fallo anterior.
            s.transacciones.escritura("prueba") { Respaldo.aplicar(s.almacen.bd, bueno) }
            igual(antes, fotografia(s, analisis), "aplicar el contenido bueno deja los mismos datos")
        }

        caso("si el destino falla al guardar o guarda incompleto, se avisa y se puede reintentar; cancelar no deja nada") { e ->
            val s = e.nueva("rb6.db")
            poblar(s)
            val antes = fotografia(s, null)
            s.respaldo.selector = SelectorFalso()
            e.archivos.fallarAlEscribir = true
            s.respaldo.exportar()
            s.respaldo.procesarGuardado(uri("r6"))
            igual(Fase.ERROR, s.respaldo.estado().fase, "disco lleno")
            afirmar(!e.archivos.archivos.containsKey(uri("r6").toString())) { "no debe quedar archivo" }
            e.archivos.fallarAlEscribir = false
            e.archivos.truncarAlEscribir = true
            s.respaldo.exportar()
            s.respaldo.procesarGuardado(uri("r6"))
            val st = s.respaldo.estado()
            igual(Fase.ERROR, st.fase, "guardado incompleto: se detecta al leer de vuelta")
            afirmar(st.mensaje!!.contains("No confíes")) { "debe advertir que no se confíe en el archivo: ${st.mensaje}" }
            e.archivos.truncarAlEscribir = false
            s.respaldo.exportar()
            s.respaldo.procesarGuardado(null)
            igual(Fase.CANCELADO, s.respaldo.estado().fase, "selector cancelado")
            s.respaldo.exportar()
            s.respaldo.procesarGuardado(uri("r6"))
            igual(Fase.EXPORTADO, s.respaldo.estado().fase, "al reintentar funciona")
            igual(antes, fotografia(s, null), "exportar no cambia los datos")
            s.respaldo.seleccionarRestauracion()
            s.respaldo.procesarAbierto(null)
            igual(Fase.CANCELADO, s.respaldo.estado().fase, "abrir cancelado")
            igual(antes, fotografia(s, null), "cancelar no cambia los datos")
        }

        caso("contrato HTTP del respaldo: estados, una sola operación a la vez y confirmación explícita") { e ->
            val s = e.nueva("rb7.db")
            poblar(s)
            val estado = llamar(s, "GET", "/api/v1/respaldo/estado")
            esperar(estado, 200, contexto = "estado inicial")
            igual("INACTIVO", estado.mapa["fase"], "fase inicial")
            esperar(llamar(s, "POST", "/api/v1/respaldo/exportar"), 409, "SELECTOR_NO_DISPONIBLE", "sin selector")
            val selector = SelectorFalso()
            s.respaldo.selector = selector
            val exp = llamar(s, "POST", "/api/v1/respaldo/exportar")
            esperar(exp, 202, contexto = "exportar")
            igual("ESPERANDO_SELECTOR", exp.mapa["fase"], "esperando al selector")
            afirmar(selector.nombreGuardar!!.startsWith("finsana-respaldo-2026") && selector.nombreGuardar!!.endsWith(".finsana")) { "nombre sugerido: ${selector.nombreGuardar}" }
            esperar(llamar(s, "POST", "/api/v1/respaldo/exportar"), 409, "OPERACION_EN_CURSO", "segunda exportación")
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/seleccionar"), 409, "OPERACION_EN_CURSO", "restaurar durante exportar")
            igual("INACTIVO", llamar(s, "POST", "/api/v1/respaldo/restaurar/cancelar").mapa["fase"], "cancelar libera")
            // Confirmar: cuerpo y confirmación explícita.
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar"), 400, "CUERPO_INVALIDO", "sin cuerpo")
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar", mapOf("huella" to "x", "otra" to 1)), 400, "CUERPO_INVALIDO", "propiedad desconocida")
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar", mapOf("huella" to "x")), 400, "VALIDACION_FALLIDA", "sin confirmo")
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar", mapOf("huella" to "x", "confirmo" to false)), 400, "VALIDACION_FALLIDA", "confirmo en falso")
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar", mapOf("huella" to "x", "confirmo" to true)), 409, "SIN_RESPALDO_VALIDADO", "nada validado")
            // Flujo completo por las rutas.
            esperar(llamar(s, "POST", "/api/v1/respaldo/exportar"), 202, contexto = "exportar")
            s.respaldo.procesarGuardado(uri("r7"))
            val hecho = llamar(s, "GET", "/api/v1/respaldo/estado")
            igual("EXPORTADO", hecho.mapa["fase"], "exportado")
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/seleccionar"), 202, contexto = "seleccionar")
            igual(1, selector.aperturas, "se abrió el selector de apertura")
            s.respaldo.procesarAbierto(uri("r7"))
            val val_ = llamar(s, "GET", "/api/v1/respaldo/estado")
            igual("VALIDADO", val_.mapa["fase"], "validado")
            val huella = val_.mapa["huella"] as String
            afirmar((((val_.mapa["detalle"] as Map<*, *>)["respaldo"] as Map<*, *>)["movimientos"] as BigDecimal).toInt() == 4) { "resumen del respaldo: ${val_.texto}" }
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar", mapOf("huella" to "f".repeat(64), "confirmo" to true)), 409, "RESPALDO_NO_COINCIDE", "huella distinta")
            val fin = llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar", mapOf("huella" to huella, "confirmo" to true))
            esperar(fin, 200, contexto = "confirmar")
            igual("RESTAURADO", fin.mapa["fase"], "restaurado")
            esperar(llamar(s, "POST", "/api/v1/respaldo/restaurar/confirmar", mapOf("huella" to huella, "confirmo" to true)), 409, "SIN_RESPALDO_VALIDADO", "no se puede confirmar dos veces")
        }

        casoFueraDelHilo("durante una restauración, las demás operaciones ven los datos completos de antes o de después, nunca a medias") { e ->
            val hilo = EjecutorDatos.hilo
            val origen = hilo.submit<Servicios> { e.nueva("rb8a.db") }.get()
            val destino = hilo.submit<Servicios> { e.nueva("rb8b.db") }.get()
            hilo.submit {
                (1..3).forEach { origen.activoService.crear(1, DatosActivo("Nuevo $it", TipoActivo.LIQUIDO, BigDecimal("10"))) }
                origen.deudaService.crear(1, DatosDeuda("D", TipoDeuda.OTRA, BigDecimal("5"), BigDecimal("1"), null, true))
                destino.activoService.crear(1, DatosActivo("Viejo", TipoActivo.LIQUIDO, BigDecimal("1")))
                exportarA(origen, e, "r8")
            }.get()
            val huella = hilo.submit<String> { abrirArchivo(destino, "r8").huella }.get()!!
            val lecturas = java.util.Collections.synchronizedList(ArrayList<Pair<Int, Int>>())
            val hilos = (1..4).map {
                Thread {
                    repeat(60) {
                        hilo.submit(Callable { destino.activoService.listar(1).size to destino.deudaService.listar(1, null).size }).get().also { lecturas += it }
                    }
                }
            }
            hilos.forEach { it.start() }
            val restauracion = hilo.submit<Unit> { destino.respaldo.confirmarRestauracion(huella); Unit }
            hilos.forEach { it.join(30_000) }
            restauracion.get()
            val permitidos = setOf(1 to 0, 3 to 1) // (activos, deudas) antes y después; nunca una mezcla
            afirmar(lecturas.size == 240 && lecturas.all { it in permitidos }) { "lecturas fuera de lo permitido: ${lecturas.filter { it !in permitidos }.take(5)}" }
            afirmar(lecturas.any { it == 3 to 1 }) { "alguna lectura debía ver los datos restaurados" }
            val despues = hilo.submit(Callable { destino.activoService.listar(1).size to destino.deudaService.listar(1, null).size }).get()
            igual(3 to 1, despues, "al final están los datos restaurados")
        }
    }
}
