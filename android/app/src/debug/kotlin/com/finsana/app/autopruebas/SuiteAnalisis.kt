package com.finsana.app.autopruebas

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.finsana.app.Servicios
import com.finsana.app.datos.Migraciones
import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.finanzas.domain.CodigoRecomendacion
import com.finsana.finanzas.domain.Niveles
import com.finsana.finanzas.domain.ParametrosModelo
import com.finsana.shared.domain.RecursoNoEncontradoException
import java.time.LocalDate
import java.time.YearMonth

/**
 * Bloque 4: análisis, indicadores y recomendaciones sobre SQLite REAL con el motor difuso de producción (`MotorDifusoKotlin`) y el FCL
 * copiado del backend. Reloj fijo: hoy es 2026-11-03, así que octubre de 2026 y anteriores están terminados.
 */
object SuiteAnalisis {

    private const val HUELLA_FCL = "d45f840a1c5356d7efa2b70be0101201aab098476e666826ba26eeb39a58edad"

    private fun escalar(bd: SQLiteDatabase, sql: String): String? =
        bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun contar(s: Servicios, tabla: String): Long = escalar(s.almacen.bd, "SELECT count(*) FROM $tabla")!!.toLong()

    private fun esperar(r: Resp, estado: Int, codigo: String? = null, contexto: String) {
        afirmar(r.estado == estado && (codigo == null || r.codigo == codigo)) { "$contexto: esperado $estado ${codigo ?: ""}, obtenido ${r.estado} ${r.texto}" }
    }

    private fun id(r: Resp): Long = (r.mapa["id"] as java.math.BigDecimal).toLong()

    private fun mov(s: Servicios, tipo: String, monto: String, fecha: String, categoria: String? = null, deuda: Long? = null) {
        val cuerpo = mutableMapOf<String, Any?>("tipo" to tipo, "monto" to monto, "fecha" to fecha)
        if (categoria != null) cuerpo["categoria"] = categoria
        if (deuda != null) cuerpo["deudaId"] = deuda
        esperar(llamar(s, "POST", "/api/v1/movimientos", cuerpo), 201, contexto = "alta de $tipo")
    }

    private fun saldos(
        fecha: String = "2026-10-31", cuotas: String = "600", estimado: String? = "2000", reserva: String = "3000", mes: String = "2026-10",
    ) = mapOf(
        "fechaSaldo" to fecha, "procedencia" to "DECLARADO_USUARIO", "activosTotales" to "10000", "activosLiquidos" to "5000", "inversiones" to "2000",
        "reservaEmergencia" to reserva, "saldoDeudas" to "1000", "pasivosRegistrados" to "0", "cuotasPrevistas" to cuotas,
    ) + (if (estimado != null) mapOf("gastoEsencialEstimado" to estimado) else emptyMap()) + mapOf("_mes" to mes)

    private fun declarar(s: Servicios, d: Map<String, String>) {
        val mes = d.getValue("_mes")
        esperar(llamar(s, "PUT", "/api/v1/periodos/$mes/saldos", d - "_mes"), 200, contexto = "saldos de $mes")
    }

    /** Octubre de 2026 completo y cerrado: ingresos 10000, consumo 4000, pagos 500; cuotas 600, estimado 2000, reserva 3000. */
    private fun octubreCerrado(s: Servicios) {
        val deuda = s.deudaService.crear(1, com.finsana.finanzas.domain.DatosDeuda("Tarjeta", com.finsana.finanzas.domain.TipoDeuda.TARJETA_CREDITO, java.math.BigDecimal("1000"), java.math.BigDecimal("600"), null, true)).id
        mov(s, "INGRESO", "10000", "2026-10-01", "SALARIO")
        mov(s, "GASTO", "4000", "2026-10-03", "VIVIENDA")
        mov(s, "PAGO_DEUDA", "500", "2026-10-15", deuda = deuda)
        declarar(s, saldos())
        esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
    }

    fun suite(): Suite = Suite("Análisis").apply {

        caso("la migración 2 -> 3 conserva los datos y agrega análisis y recomendaciones con sus disparadores") { e ->
            e.contexto.deleteDatabase("n0.db")
            val v2 = e.abrir("n0.db", 2)
            mov(v2, "GASTO", "12.34", "2026-10-05", "SALUD")
            igual("2", escalar(v2.almacen.bd, "PRAGMA user_version"), "versión previa")
            afirmar(escalar(v2.almacen.bd, "SELECT name FROM sqlite_master WHERE name='analisis_financiero'") == null) { "no debía existir en la versión 2" }
            v2.almacen.close()
            val v3 = e.abrir("n0.db")
            igual(Migraciones.VERSION_ACTUAL.toString(), escalar(v3.almacen.bd, "PRAGMA user_version"), "versión tras migrar")
            igual("12.34", escalar(v3.almacen.bd, "SELECT monto FROM movimiento"), "el movimiento sigue ahí")
            igual("0", escalar(v3.almacen.bd, "SELECT count(*) FROM analisis_financiero"), "sin análisis")
            val disparadores = v3.almacen.bd.rawQuery("SELECT name FROM sqlite_master WHERE type='trigger'", null)
                .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
            igual(setOf("analisis_inmutable", "recomendacion_inmutable"), disparadores, "disparadores de inmutabilidad")
        }

        caso("el FCL de la app es exactamente el del backend: la huella SHA-256 coincide") { e ->
            val s = e.nueva("n1.db")
            igual(HUELLA_FCL, s.motor.huellaModelo, "huella del FCL empaquetado")
        }

        caso("calcular un análisis: indicadores exactos, recorte, referencia estimada, resultado del motor y recomendaciones") { e ->
            val s = e.nueva("n2.db")
            octubreCerrado(s)
            val r = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(r, 201, contexto = "calcular")
            igual("2026-10", r.mapa["periodo"], "periodo")
            igual(HUELLA_FCL, r.mapa["huellaModelo"], "huella guardada")
            afirmar((r.mapa["versionModelo"] as String).startsWith("formulas=")) { "versión completa del modelo" }
            val flujo = (r.mapa["datos"] as Map<*, *>)["flujo"] as Map<*, *>
            igual(listOf("10000.00", "4000.00", "500.00", "4500.00", "5500.00"),
                listOf("ingresosNetos", "gastosConsumo", "pagosDeudaReales", "egresosTotales", "excedente").map { flujo[it] }, "flujo (consumo y pagos separados)")
            val ref = (r.mapa["datos"] as Map<*, *>)["referenciaGasto"] as Map<*, *>
            igual("ESTIMADO_USUARIO", ref["metodo"], "referencia: sin 3 meses cerrados se usa el estimado")
            igual(emptyList<Any>(), ref["mesesUtilizados"], "sin meses de historial")
            igual("2600.00", ref["gastoReferenciaMensual"], "referencia = estimado 2000 + cuotas 600")
            val ind = r.mapa["indicadores"] as Map<*, *>
            val tasa = ind["tasaExcedente"] as Map<*, *>
            igual(listOf("tasa_ahorro", "55.00", "50.00", true), listOf(tasa["variableFcl"], tasa["valorOriginal"], tasa["valorEvaluado"], tasa["recortado"]), "tasa 55 recortada a 50")
            val carga = ind["cargaDeuda"] as Map<*, *>
            igual(listOf("6.00", "6.00", false), listOf(carga["valorOriginal"], carga["valorEvaluado"], carga["recortado"]), "carga = cuotas previstas / ingresos")
            val cobertura = ind["coberturaEmergencia"] as Map<*, *>
            igual(listOf("1.15", false), listOf(cobertura["valorOriginal"], cobertura["recortado"]), "cobertura 3000 / 2600 en meses")
            // El resultado es el del motor de producción para las entradas evaluadas (50, 6, 1.15) y el nivel sale del puntaje mostrado.
            val m = s.motor.evaluar(EntradaDifusa(50.0, 6.0, 1.15))
            val salud = (r.mapa["resultado"] as Map<*, *>)["salud"] as Map<*, *>
            val riesgo = (r.mapa["resultado"] as Map<*, *>)["riesgo"] as Map<*, *>
            val saludMostrada = ParametrosModelo.puntajeMostrado(m.saludFinanciera)
            val riesgoMostrado = ParametrosModelo.puntajeMostrado(m.riesgoFinanciero)
            igual(saludMostrada.toPlainString(), salud["puntaje"], "puntaje de salud")
            igual(riesgoMostrado.toPlainString(), riesgo["puntaje"], "puntaje de riesgo")
            igual(Niveles.salud(saludMostrada).name, salud["nivel"], "nivel de salud")
            igual(Niveles.riesgo(riesgoMostrado).name, riesgo["nivel"], "nivel de riesgo")
            igual(ParametrosModelo.puntajeOriginal(m.saludFinanciera).toPlainString(), salud["puntajeOriginal"], "puntaje original de salud (6 decimales)")
            // Recomendaciones: códigos de reglas explícitas, prioridades únicas desde 1, con evidencia.
            val recs = (r.mapa["recomendaciones"] as List<*>).map { it as Map<*, *> }
            val codigos = recs.map { it["codigo"] }
            afirmar(CodigoRecomendacion.COBERTURA_INSUFICIENTE.name in codigos) { "cobertura < 3 meses debía generar COBERTURA_INSUFICIENTE: $codigos" }
            afirmar(CodigoRecomendacion.REFERENCIA_ESTIMADA.name in codigos) { "la referencia estimada debía avisarse: $codigos" }
            igual((1..recs.size).toList(), recs.map { (it["prioridad"] as java.math.BigDecimal).toInt() }, "prioridades 1..n sin repetir")
            afirmar(recs.all { (it["evidencia"] as Map<*, *>).isNotEmpty() }) { "toda recomendación lleva su evidencia" }
            // Traza REAL del motor (no inventada) y limitaciones.
            val expl = r.mapa["explicacion"] as Map<*, *>
            afirmar((expl["trazaInferencia"] as Map<*, *>)["reglas"].let { (it as List<*>).isNotEmpty() }) { "traza de reglas activadas" }
            igual(7, (expl["limitaciones"] as List<*>).size, "limitaciones")
            igual(3, (expl["porIndicadores"] as List<*>).size, "explicación por indicadores")
            // Lo consultado es idéntico a lo calculado.
            val leido = llamar(s, "GET", "/api/v1/analisis/${id(r)}")
            esperar(leido, 200, contexto = "consulta")
            igual(r.texto, leido.texto, "lo calculado y lo consultado coinciden")
        }

        caso("un excedente negativo se guarda con su signo, dispara la alerta y evalúa la tasa recortada a 0") { e ->
            val s = e.nueva("n3.db")
            mov(s, "INGRESO", "1000", "2026-10-01", "SALARIO")
            mov(s, "GASTO", "3000", "2026-10-02", "VIVIENDA")
            declarar(s, saldos(cuotas = "100"))
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            val r = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(r, 201, contexto = "calcular")
            igual("-2000.00", ((r.mapa["datos"] as Map<*, *>)["flujo"] as Map<*, *>)["excedente"], "excedente negativo")
            val tasa = (r.mapa["indicadores"] as Map<*, *>)["tasaExcedente"] as Map<*, *>
            igual(listOf("-200.00", "0.00", true), listOf(tasa["valorOriginal"], tasa["valorEvaluado"], tasa["recortado"]), "tasa -200 recortada a 0")
            igual(true, r.mapa["hayAlertas"], "hay alertas")
            afirmar((r.mapa["recomendaciones"] as List<*>).any { (it as Map<*, *>)["codigo"] == "EXCEDENTE_NEGATIVO" }) { "debía generar EXCEDENTE_NEGATIVO" }
            igual("-2000.00", escalar(s.almacen.bd, "SELECT excedente FROM analisis_financiero"), "guardado como texto con signo")
        }

        caso("sin datos suficientes o con el periodo en otro estado no se calcula ni se guarda nada") { e ->
            val s = e.nueva("n4.db")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-11/analisis"), 409, "ANALISIS_PERIODO_ABIERTO", "mes en curso")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-09/analisis"), 409, "ANALISIS_PERIODO_ABIERTO", "mes terminado pero abierto")
            // Cerrado sin saldos.
            mov(s, "INGRESO", "1000", "2026-10-01", "SALARIO")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            val sinSaldos = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(sinSaldos, 422, "DATOS_INSUFICIENTES", "sin saldos")
            afirmar((sinSaldos.mapa["detalles"] as List<*>).any { (it as Map<*, *>)["campo"] == "SALDOS_NO_DECLARADOS" }) { "debía explicar el motivo: ${sinSaldos.texto}" }
            // Saldos que no son del último día del mes.
            declarar(s, saldos(fecha = "2026-10-15"))
            val mitad = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(mitad, 422, "DATOS_INSUFICIENTES", "saldos de mitad de mes")
            afirmar((mitad.mapa["detalles"] as List<*>).any { (it as Map<*, *>)["campo"] == "SALDOS_NO_SON_DEL_CIERRE_DEL_MES" }) { mitad.texto ?: "" }
            // Reabierto: los saldos piden reconfirmación y, tras cerrar de nuevo, aún no son definitivos hasta reconfirmarse.
            declarar(s, saldos())
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/reabrir"), 200, contexto = "reabrir")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cerrar otra vez")
            val reconf = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(reconf, 422, "DATOS_INSUFICIENTES", "saldos por reconfirmar")
            afirmar((reconf.mapa["detalles"] as List<*>).any { (it as Map<*, *>)["campo"] == "SALDOS_REQUIEREN_RECONFIRMACION" }) { reconf.texto ?: "" }
            igual(0L, contar(s, "analisis_financiero"), "ningún intento guardó un análisis")
            igual(0L, contar(s, "recomendacion"), "ni recomendaciones")
        }

        caso("sin ingresos el análisis no se calcula (la tasa no es 0) y no queda nada guardado") { e ->
            val s = e.nueva("n5.db")
            mov(s, "GASTO", "100", "2026-10-02", "SALUD")
            declarar(s, saldos())
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            val r = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(r, 422, "DATOS_INSUFICIENTES", "sin ingresos")
            afirmar((r.mapa["detalles"] as List<*>).any { (it as Map<*, *>)["campo"] == "INGRESOS_NETOS_CERO" }) { r.texto ?: "" }
            igual(0L, contar(s, "analisis_financiero"), "nada guardado")
        }

        caso("un nuevo cálculo crea otro análisis y el anterior no cambia aunque cambien los datos") { e ->
            val s = e.nueva("n6.db")
            octubreCerrado(s)
            val a1 = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(a1, 201, contexto = "primer cálculo")
            val a2 = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(a2, 201, contexto = "segundo cálculo con los mismos datos")
            afirmar(id(a2) > id(a1)) { "otro identificador" }
            // Cambian los datos: reabrir, agregar un ingreso, reconfirmar saldos y cerrar.
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/reabrir"), 200, contexto = "reabrir")
            mov(s, "INGRESO", "2000", "2026-10-20", "NEGOCIO")
            declarar(s, saldos())
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cerrar")
            val a3 = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(a3, 201, contexto = "tercer cálculo")
            igual("7500.00", ((a3.mapa["datos"] as Map<*, *>)["flujo"] as Map<*, *>)["excedente"], "el tercero usa los datos nuevos (12000 - 4500)")
            igual("12000.00", ((a3.mapa["datos"] as Map<*, *>)["flujo"] as Map<*, *>)["ingresosNetos"], "ingresos nuevos")
            // El primero sigue idéntico (fotografía), con sus valores y fechas de entonces.
            igual(a1.texto, llamar(s, "GET", "/api/v1/analisis/${id(a1)}").texto, "el primer análisis no cambió")
            igual("10000.00", ((llamar(s, "GET", "/api/v1/analisis/${id(a1)}").mapa["datos"] as Map<*, *>)["flujo"] as Map<*, *>)["ingresosNetos"], "sigue con 10000")
            // Lista: más reciente primero, y pagina.
            val lista = llamar(s, "GET", "/api/v1/periodos/2026-10/analisis")
            esperar(lista, 200, contexto = "lista")
            igual(listOf(id(a3), id(a2), id(a1)), (lista.mapa["elementos"] as List<*>).map { ((it as Map<*, *>)["id"] as java.math.BigDecimal).toLong() }, "orden: creado_en e id descendentes")
            igual(java.math.BigDecimal(3), lista.mapa["total"], "total")
            val p = llamar(s, "GET", "/api/v1/periodos/2026-10/analisis?tamano=2&pagina=1")
            igual(listOf(id(a1)), (p.mapa["elementos"] as List<*>).map { ((it as Map<*, *>)["id"] as java.math.BigDecimal).toLong() }, "segunda página")
            igual(java.math.BigDecimal(2), p.mapa["totalPaginas"], "páginas")
            igual(java.math.BigDecimal.ZERO, llamar(s, "GET", "/api/v1/periodos/2026-09/analisis").mapa["total"], "otro mes sin análisis")
        }

        caso("la base impide modificar un análisis o una recomendación y no existen rutas para editar ni borrar") { e ->
            val s = e.nueva("n7.db")
            octubreCerrado(s)
            val a = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            val bd = s.almacen.bd
            lanza<SQLiteException>("UPDATE de un análisis") { bd.execSQL("UPDATE analisis_financiero SET salud_nivel = 'BAJA'") }
            lanza<SQLiteException>("UPDATE de una recomendación") { bd.execSQL("UPDATE recomendacion SET titulo = 'otro'") }
            igual(a.texto, llamar(s, "GET", "/api/v1/analisis/${id(a)}").texto, "nada cambió")
            esperar(llamar(s, "PUT", "/api/v1/analisis/${id(a)}", mapOf("x" to 1)), 405, "METODO_NO_PERMITIDO", "PUT")
            esperar(llamar(s, "DELETE", "/api/v1/analisis/${id(a)}"), 405, "METODO_NO_PERMITIDO", "DELETE")
            esperar(llamar(s, "PATCH", "/api/v1/analisis/${id(a)}", mapOf("x" to 1)), 405, "METODO_NO_PERMITIDO", "PATCH")
        }

        caso("las restricciones de la base rechazan una fotografía incoherente") { e ->
            val s = e.nueva("n8.db")
            octubreCerrado(s)
            val base = s.analisisService.calcular(1, YearMonth.of(2026, 10)).contenido
            val antes = contar(s, "analisis_financiero")
            fun intentar(nombre: String, c: com.finsana.finanzas.domain.NuevoAnalisis) {
                lanza<SQLiteConstraintException>(nombre) { s.transacciones.escritura("prueba") { s.analisisRepositorio.guardar(1, c) } }
                igual(antes, contar(s, "analisis_financiero"), "$nombre: no quedó el análisis")
            }
            intentar("saldos que no son del último día del mes", base.copy(saldos = base.saldos.copy(fechaSaldo = LocalDate.of(2026, 10, 15))))
            intentar("huella que no es SHA-256 en hexadecimal", base.copy(huellaModelo = "xyz"))
            // Atomicidad: una recomendación que viola la unicidad de prioridad revierte también el análisis ya insertado.
            val r0 = base.recomendaciones.first()
            intentar("dos recomendaciones con la misma prioridad", base.copy(recomendaciones = listOf(r0, r0.copy(codigo = CodigoRecomendacion.MANTENER_PLAN, prioridad = r0.prioridad))))
            igual(1L, contar(s, "analisis_financiero"), "solo el análisis válido")
        }

        caso("un usuario no ve los análisis de otro y el análisis de otro mes no se mezcla") { e ->
            val s = e.nueva("n9.db")
            s.almacen.bd.execSQL("INSERT INTO usuario (id, email, nombre, creado_en) VALUES (2, 'otro@x', 'Otro', '2026-01-01')")
            octubreCerrado(s)
            val a = s.analisisService.calcular(1, YearMonth.of(2026, 10))
            lanza<RecursoNoEncontradoException>("obtener ajeno") { s.analisisService.obtener(2, a.id) }
            igual(0L, s.analisisService.listar(2, YearMonth.of(2026, 10), 0, 20).total, "el listado del otro usuario está vacío")
            igual(1L, s.analisisService.listar(1, YearMonth.of(2026, 10), 0, 20).total, "el propio conserva su análisis")
            esperar(llamar(s, "GET", "/api/v1/analisis/${a.id + 100}"), 404, "RECURSO_NO_ENCONTRADO", "inexistente")
            esperar(llamar(s, "GET", "/api/v1/analisis/abc"), 400, "PARAMETRO_INVALIDO", "id no numérico")
            esperar(llamar(s, "GET", "/api/v1/periodos/2026-13/analisis"), 400, "PARAMETRO_INVALIDO", "mes imposible")
            esperar(llamar(s, "GET", "/api/v1/periodos/2026-10/analisis?tamano=101"), 400, "PARAMETRO_INVALIDO", "tamaño excesivo")
        }

        caso("el análisis, sus recomendaciones y su traza sobreviven a cerrar y reabrir la base, idénticos") { e ->
            val s = e.nueva("n10.db")
            octubreCerrado(s)
            val a = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(a, 201, contexto = "calcular")
            s.almacen.close()
            val r = e.abrir("n10.db")
            val leido = llamar(r, "GET", "/api/v1/analisis/${id(a)}")
            esperar(leido, 200, contexto = "consulta tras reiniciar")
            igual(a.texto, leido.texto, "idéntico tras reiniciar (importes, puntajes a 6 decimales, traza y evidencia)")
        }
    }
}
