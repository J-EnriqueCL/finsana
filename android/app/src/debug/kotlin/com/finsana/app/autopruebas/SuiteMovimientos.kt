package com.finsana.app.autopruebas

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.finsana.app.Servicios
import com.finsana.app.datos.Migraciones
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.shared.domain.RecursoNoEncontradoException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/**
 * Bloque 3: movimientos, periodos y saldos sobre SQLite REAL (reloj fijo: hoy es 2026-11-03, así que octubre de 2026 y anteriores
 * están terminados y noviembre no). Cubre la migración 1 -> 2 con datos, las restricciones de la base, el contrato HTTP completo por el
 * puente, cierre y reapertura, saldos, rollback de la cabecera, aislamiento por propietario y persistencia tras reiniciar.
 */
object SuiteMovimientos {

    private const val T0 = "2026-11-03T19:00:00.000000Z"

    private fun escalar(bd: SQLiteDatabase, sql: String): String? =
        bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun contar(s: Servicios, tabla: String): Long = escalar(s.almacen.bd, "SELECT count(*) FROM $tabla")!!.toLong()

    private fun id(r: Resp): Long = (r.mapa["id"] as BigDecimal).toLong()

    private fun esperar(r: Resp, estado: Int, codigo: String? = null, contexto: String) {
        afirmar(r.estado == estado && (codigo == null || r.codigo == codigo)) {
            "$contexto: esperado $estado ${codigo ?: ""}, obtenido ${r.estado} ${r.texto}"
        }
    }

    private fun gasto(monto: String, fecha: String, categoria: String = "ALIMENTACION", concepto: String? = null) =
        mapOf("tipo" to "GASTO", "monto" to monto, "fecha" to fecha, "categoria" to categoria, "concepto" to concepto)

    private fun ingreso(monto: String, fecha: String) = mapOf("tipo" to "INGRESO", "monto" to monto, "fecha" to fecha, "categoria" to "SALARIO")

    private fun deudaNueva(s: Servicios, nombre: String = "Tarjeta", saldo: String = "5000.00"): Long =
        s.deudaService.crear(1, DatosDeuda(nombre, TipoDeuda.TARJETA_CREDITO, BigDecimal(saldo), BigDecimal("300.00"), null, true)).id

    private val SALDOS = mapOf(
        "fechaSaldo" to "2026-10-31", "procedencia" to "DECLARADO_USUARIO", "activosTotales" to "10000", "activosLiquidos" to "5000",
        "inversiones" to "2000", "reservaEmergencia" to "3000", "saldoDeudas" to "1000", "pasivosRegistrados" to "0", "cuotasPrevistas" to "100",
    )

    private fun insertarMovimiento(
        bd: SQLiteDatabase, usuario: Any = "1", tipo: String = "GASTO", categoria: String? = "ALIMENTACION", deuda: Any? = null,
        monto: String = "10.00", fecha: String = "2026-10-05", concepto: String? = null, creado: String = T0,
    ) = bd.execSQL(
        "INSERT INTO movimiento (usuario_id, tipo, categoria, deuda_id, monto, fecha, concepto, creado_en, actualizado_en) VALUES (?,?,?,?,?,?,?,?,?)",
        arrayOf(usuario, tipo, categoria, deuda, monto, fecha, concepto, creado, T0),
    )

    fun suite(): Suite = Suite("Movimientos y periodos").apply {

        // ---------------------------------------------------------------------------------------------- migración
        caso("la migración 1 -> 2 conserva los datos de patrimonio y agrega las tablas nuevas") { e ->
            // Base de la versión 1 exacta: solo la migración inicial.
            e.contexto.deleteDatabase("m1.db")
            val s1 = e.abrir("m1.db", 1)
            s1.activoService.crear(1, DatosActivo("Caja", TipoActivo.LIQUIDO, BigDecimal("123.45")))
            val deudaId = deudaNueva(s1, "Vieja", "99.90")
            igual("1", escalar(s1.almacen.bd, "PRAGMA user_version"), "versión inicial")
            afirmar(escalar(s1.almacen.bd, "SELECT name FROM sqlite_master WHERE name='movimiento'") == null) { "movimiento no debía existir en la versión 1" }
            s1.almacen.close()
            val s2 = e.abrir("m1.db")
            igual(Migraciones.VERSION_ACTUAL.toString(), escalar(s2.almacen.bd, "PRAGMA user_version"), "versión tras migrar")
            igual("123.45", escalar(s2.almacen.bd, "SELECT valor FROM activo"), "el activo sigue ahí")
            igual("99.90", escalar(s2.almacen.bd, "SELECT saldo_actual FROM deuda WHERE id = $deudaId"), "la deuda sigue ahí")
            igual("0", escalar(s2.almacen.bd, "SELECT count(*) FROM movimiento"), "movimientos vacíos")
            // Y la deuda existente ya puede recibir un pago.
            esperar(llamar(s2, "POST", "/api/v1/movimientos", mapOf("tipo" to "PAGO_DEUDA", "monto" to "50", "fecha" to "2026-11-01", "deudaId" to deudaId)), 201, contexto = "pago a la deuda migrada")
        }

        // ---------------------------------------------------------------------------------------------- restricciones
        caso("la base rechaza movimientos con combinaciones o valores inválidos") { e ->
            val s = e.nueva("r1.db")
            val bd = s.almacen.bd
            val deuda = deudaNueva(s)
            insertarMovimiento(bd) // base válida
            insertarMovimiento(bd, tipo = "PAGO_DEUDA", categoria = null, deuda = deuda)
            lanza<SQLiteConstraintException>("gasto sin categoría") { insertarMovimiento(bd, categoria = null) }
            lanza<SQLiteConstraintException>("gasto con categoría de ingreso") { insertarMovimiento(bd, categoria = "SALARIO") }
            lanza<SQLiteConstraintException>("ingreso con categoría de gasto") { insertarMovimiento(bd, tipo = "INGRESO", categoria = "VIVIENDA") }
            lanza<SQLiteConstraintException>("gasto con deuda") { insertarMovimiento(bd, deuda = deuda) }
            lanza<SQLiteConstraintException>("pago sin deuda") { insertarMovimiento(bd, tipo = "PAGO_DEUDA", categoria = null, deuda = null) }
            lanza<SQLiteConstraintException>("pago con categoría") { insertarMovimiento(bd, tipo = "PAGO_DEUDA", categoria = "VIVIENDA", deuda = deuda) }
            lanza<SQLiteConstraintException>("tipo desconocido") { insertarMovimiento(bd, tipo = "OTRO") }
            listOf("0", "0.00", "-1.00", "1e3", "abc", "", " 1.00").forEach { malo ->
                lanza<SQLiteConstraintException>("monto '$malo'") { insertarMovimiento(bd, monto = malo) }
            }
            listOf("2026-10", "2026-1-05", "05/10/2026", "").forEach { mala ->
                lanza<SQLiteConstraintException>("fecha '$mala'") { insertarMovimiento(bd, fecha = mala) }
            }
            lanza<SQLiteConstraintException>("concepto vacío") { insertarMovimiento(bd, concepto = "   ") }
            lanza<SQLiteConstraintException>("concepto de 201 caracteres") { insertarMovimiento(bd, concepto = "x".repeat(201)) }
            lanza<SQLiteConstraintException>("instante mal formado") { insertarMovimiento(bd, creado = "2026-11-03") }
            lanza<SQLiteConstraintException>("propietario inexistente") { insertarMovimiento(bd, usuario = "99") }
            // Clave foránea compuesta: una deuda de otro usuario no se puede asociar.
            bd.execSQL("INSERT INTO usuario (id, email, nombre, creado_en) VALUES (2, 'otro@x', 'Otro', '2026-01-01')")
            lanza<SQLiteConstraintException>("pago del usuario 2 a la deuda del usuario 1") {
                insertarMovimiento(bd, usuario = "2", tipo = "PAGO_DEUDA", categoria = null, deuda = deuda)
            }
            insertarMovimiento(bd, monto = "999999999999.99") // el límite válido sí entra
            igual(3L, contar(s, "movimiento"), "solo las filas válidas")
        }

        caso("la base rechaza cabeceras y saldos inválidos") { e ->
            val s = e.nueva("r2.db")
            val bd = s.almacen.bd
            fun cab(periodo: String = "2026-10-01", estado: String = "ABIERTO", cerrado: String? = null) =
                bd.execSQL("INSERT INTO registro_mensual (usuario_id, periodo, estado, cerrado_en, creado_en, actualizado_en) VALUES (1,?,?,?,?,?)", arrayOf(periodo, estado, cerrado, T0, T0))
            cab()
            lanza<SQLiteConstraintException>("mes repetido para el mismo usuario") { cab() }
            lanza<SQLiteConstraintException>("periodo que no es día 1") { cab(periodo = "2026-09-15") }
            lanza<SQLiteConstraintException>("estado desconocido") { cab(periodo = "2026-08-01", estado = "PAUSADO") }
            lanza<SQLiteConstraintException>("cerrado sin fecha de cierre") { cab(periodo = "2026-08-01", estado = "CERRADO") }
            lanza<SQLiteConstraintException>("abierto con fecha de cierre") { cab(periodo = "2026-08-01", cerrado = T0) }
            cab(periodo = "2026-07-01", estado = "CERRADO", cerrado = T0)
            fun saldo(importe: String = "1.00", procedencia: String = "DECLARADO_USUARIO", fecha: String = "2026-10-31", registro: Int = 1) = bd.execSQL(
                "INSERT INTO saldo_periodo (registro_id, fecha_saldo, capturado_en, procedencia, requiere_reconfirmacion, activos_totales, activos_liquidos, " +
                    "inversiones, reserva_emergencia, saldo_deudas, pasivos_registrados, cuotas_previstas) VALUES (?,?,?,?,0,?,?,?,?,?,?,?)",
                arrayOf<Any?>(registro, fecha, T0, procedencia, importe, importe, importe, importe, importe, importe, importe),
            )
            lanza<SQLiteConstraintException>("saldo negativo") { saldo(importe = "-1.00") }
            lanza<SQLiteConstraintException>("procedencia desconocida") { saldo(procedencia = "INVENTADO") }
            lanza<SQLiteConstraintException>("fecha mal formada") { saldo(fecha = "31/10/2026") }
            lanza<SQLiteConstraintException>("saldo de una cabecera inexistente") { saldo(registro = 99) }
            saldo()
            bd.execSQL("DELETE FROM registro_mensual WHERE id = 1")
            igual("0", escalar(bd, "SELECT count(*) FROM saldo_periodo"), "borrar la cabecera arrastra sus saldos")
        }

        // ---------------------------------------------------------------------------------------------- movimientos por el puente
        caso("alta, consulta, edición y baja de movimientos con el contrato del backend") { e ->
            val s = e.nueva("h1.db")
            val creado = llamar(s, "POST", "/api/v1/movimientos", gasto("120.50", "2026-10-05", "VIVIENDA", "Renta parcial"))
            esperar(creado, 201, contexto = "alta")
            val id = id(creado)
            igual("120.50", creado.mapa["monto"], "monto con dos decimales")
            igual("VIVIENDA", creado.mapa["categoria"], "categoría")
            igual(null, creado.mapa["deudaId"], "sin deuda")
            val leido = llamar(s, "GET", "/api/v1/movimientos/$id")
            esperar(leido, 200, contexto = "consulta")
            igual(creado.texto, leido.texto, "lo creado y lo consultado coinciden")
            // Reemplazo completo: cambia la categoría, el monto y el concepto.
            val editado = llamar(s, "PUT", "/api/v1/movimientos/$id", gasto("99", "2026-10-06", "SALUD", null))
            esperar(editado, 200, contexto = "edición")
            igual("99.00", editado.mapa["monto"], "monto editado")
            igual("SALUD", editado.mapa["categoria"], "categoría editada")
            igual(null, editado.mapa["concepto"], "concepto retirado")
            igual(creado.mapa["creadoEn"], editado.mapa["creadoEn"], "creadoEn no cambia")
            esperar(llamar(s, "DELETE", "/api/v1/movimientos/$id"), 204, contexto = "baja")
            esperar(llamar(s, "GET", "/api/v1/movimientos/$id"), 404, "RECURSO_NO_ENCONTRADO", "tras eliminar")
            esperar(llamar(s, "DELETE", "/api/v1/movimientos/$id"), 404, "RECURSO_NO_ENCONTRADO", "eliminar dos veces")
            esperar(llamar(s, "PUT", "/api/v1/movimientos/999", gasto("1", "2026-10-06")), 404, "RECURSO_NO_ENCONTRADO", "editar inexistente")
        }

        caso("el listado se ordena por fecha e id descendentes, pagina y filtra, y el resumen cubre todo el conjunto") { e ->
            val s = e.nueva("h2.db")
            val deuda = deudaNueva(s)
            // 6 movimientos de octubre (varios en la misma fecha para comprobar el desempate por id) y 1 de septiembre.
            listOf(
                gasto("0.10", "2026-10-02"), gasto("0.20", "2026-10-02", "TRANSPORTE"), ingreso("1000.00", "2026-10-01"),
                gasto("250.30", "2026-10-15", "ENTRETENIMIENTO"), mapOf("tipo" to "PAGO_DEUDA", "monto" to "100.00", "fecha" to "2026-10-10", "deudaId" to deuda),
                gasto("5.00", "2026-10-31"), gasto("77.77", "2026-09-30"),
            ).forEach { esperar(llamar(s, "POST", "/api/v1/movimientos", it), 201, contexto = "alta") }
            val octubre = llamar(s, "GET", "/api/v1/movimientos?mes=2026-10&tamano=100")
            esperar(octubre, 200, contexto = "octubre")
            val fechas = octubre.mapa["elementos"].let { it as List<*> }.map { (it as Map<*, *>)["fecha"] as String }
            igual(listOf("2026-10-31", "2026-10-15", "2026-10-10", "2026-10-02", "2026-10-02", "2026-10-01"), fechas, "orden por fecha")
            val ids = (octubre.mapa["elementos"] as List<*>).map { ((it as Map<*, *>)["id"] as BigDecimal).toLong() }
            afirmar(ids[3] > ids[4]) { "a igual fecha, el id mayor va primero: ${ids[3]} y ${ids[4]}" }
            val r = octubre.mapa["resumenFiltrado"] as Map<*, *>
            igual("1000.00", r["ingresosNetos"], "ingresos del mes")
            igual("255.60", r["gastosConsumo"], "gastos del mes (0.10 + 0.20 + 250.30 + 5.00, sin error de coma flotante)")
            igual("100.00", r["pagosDeudaReales"], "pagos del mes")
            igual(BigDecimal(6), r["cantidad"], "cantidad del mes")
            // Paginación: el resumen es de TODO el conjunto, no de la página.
            val pag = llamar(s, "GET", "/api/v1/movimientos?mes=2026-10&tamano=4&pagina=1")
            igual(2, (pag.mapa["elementos"] as List<*>).size, "segunda página con 2 elementos")
            igual(BigDecimal(6), pag.mapa["total"], "total")
            igual(BigDecimal(2), pag.mapa["totalPaginas"], "páginas")
            igual("255.60", (pag.mapa["resumenFiltrado"] as Map<*, *>)["gastosConsumo"], "el resumen no depende de la página")
            // Filtros por tipo y categoría.
            val soloGastos = llamar(s, "GET", "/api/v1/movimientos?tipo=GASTO&categoria=TRANSPORTE")
            igual(1, (soloGastos.mapa["elementos"] as List<*>).size, "filtro por tipo y categoría")
            val todo = llamar(s, "GET", "/api/v1/movimientos")
            igual(BigDecimal(7), todo.mapa["total"], "sin filtro hay 7")
        }

        caso("los parámetros y cuerpos inválidos devuelven los mismos errores que el backend") { e ->
            val s = e.nueva("h3.db")
            esperar(llamar(s, "GET", "/api/v1/movimientos?mes=2026-13"), 400, "PARAMETRO_INVALIDO", "mes imposible")
            esperar(llamar(s, "GET", "/api/v1/movimientos?mes=26-10"), 400, "PARAMETRO_INVALIDO", "mes mal escrito")
            esperar(llamar(s, "GET", "/api/v1/movimientos?tipo=RARO"), 400, "PARAMETRO_INVALIDO", "tipo desconocido")
            esperar(llamar(s, "GET", "/api/v1/movimientos?categoria=RARA"), 400, "PARAMETRO_INVALIDO", "categoría desconocida")
            esperar(llamar(s, "GET", "/api/v1/movimientos?tamano=101"), 400, "PARAMETRO_INVALIDO", "tamaño excesivo")
            esperar(llamar(s, "GET", "/api/v1/movimientos?tamano=0"), 400, "PARAMETRO_INVALIDO", "tamaño cero")
            esperar(llamar(s, "GET", "/api/v1/movimientos?pagina=-1"), 400, "PARAMETRO_INVALIDO", "página negativa")
            esperar(llamar(s, "GET", "/api/v1/movimientos/abc"), 400, "PARAMETRO_INVALIDO", "id no numérico")
            esperar(llamar(s, "GET", "/api/v1/periodos/2026-1"), 400, "PARAMETRO_INVALIDO", "mes de periodo mal escrito")
            // Cuerpos.
            esperar(llamar(s, "POST", "/api/v1/movimientos", null), 400, "CUERPO_INVALIDO", "sin cuerpo")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-05") + ("usuarioId" to 2)), 400, "CUERPO_INVALIDO", "propiedad usuarioId")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-05") + ("tipo" to "RARO")), 400, "CUERPO_INVALIDO", "tipo desconocido en el cuerpo")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-02-30")), 400, "CUERPO_INVALIDO", "fecha inexistente")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-05") + ("deudaId" to "no")), 400, "CUERPO_INVALIDO", "deudaId no numérico")
            val sinMonto = llamar(s, "POST", "/api/v1/movimientos", mapOf("tipo" to "GASTO", "fecha" to "2026-10-05", "categoria" to "SALUD"))
            esperar(sinMonto, 400, "VALIDACION_FALLIDA", "sin monto")
            igual("monto", ((sinMonto.mapa["detalles"] as List<*>)[0] as Map<*, *>)["campo"], "campo señalado")
            val cero = llamar(s, "POST", "/api/v1/movimientos", gasto("0", "2026-10-05"))
            esperar(cero, 400, "VALIDACION_FALLIDA", "monto cero")
            igual("debe ser mayor que cero", ((cero.mapa["detalles"] as List<*>)[0] as Map<*, *>)["mensaje"], "mensaje del backend")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1.234", "2026-10-05")), 400, "VALIDACION_FALLIDA", "tres decimales")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-05", concepto = "x".repeat(201))), 400, "VALIDACION_FALLIDA", "concepto largo")
            // Reglas de negocio (422).
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-05", "SALARIO")), 422, "MOVIMIENTO_INVALIDO", "categoría de otro tipo")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-05", concepto = "   ")), 422, "CONCEPTO_INVALIDO", "concepto en blanco")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-11-04")), 422, "FECHA_FUTURA", "fecha futura")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "1999-12-31")), 422, "FECHA_INVALIDA", "fecha anterior a 2000")
            esperar(llamar(s, "POST", "/api/v1/movimientos", mapOf("tipo" to "PAGO_DEUDA", "monto" to "1", "fecha" to "2026-10-05", "deudaId" to 12345)), 404, "RECURSO_NO_ENCONTRADO", "deuda inexistente")
            esperar(llamar(s, "POST", "/api/v1/movimientos", mapOf("tipo" to "PAGO_DEUDA", "monto" to "1", "fecha" to "2026-10-05")), 422, "MOVIMIENTO_INVALIDO", "pago sin deuda")
            esperar(llamar(s, "GET", "/api/v1/movimientos?tamano=100"), 200, contexto = "el listado sigue funcionando")
            igual(0L, contar(s, "movimiento"), "ninguna solicitud inválida guardó nada")
            igual(0L, contar(s, "registro_mensual"), "ni dejó cabeceras")
        }

        caso("un pago de deuda no cambia el saldo de la deuda") { e ->
            val s = e.nueva("h4.db")
            val deuda = deudaNueva(s, saldo = "5000.00")
            esperar(llamar(s, "POST", "/api/v1/movimientos", mapOf("tipo" to "PAGO_DEUDA", "monto" to "1200.00", "fecha" to "2026-10-05", "deudaId" to deuda)), 201, contexto = "pago")
            igual("5000.00", escalar(s.almacen.bd, "SELECT saldo_actual FROM deuda WHERE id = $deuda"), "el saldo solo cambia con una actualización explícita")
        }

        // ---------------------------------------------------------------------------------------------- periodos
        caso("cerrar y reabrir un periodo: bloquea y desbloquea sus movimientos, y no cierra meses sin terminar") { e ->
            val s = e.nueva("p1.db")
            val mov = id(llamar(s, "POST", "/api/v1/movimientos", gasto("10", "2026-10-05")))
            val otroMes = id(llamar(s, "POST", "/api/v1/movimientos", gasto("20", "2026-09-05")))
            val abierto = llamar(s, "GET", "/api/v1/periodos/2026-10")
            igual("ABIERTO", abierto.mapa["estado"], "sin cerrar")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-11/cerrar"), 409, "PERIODO_NO_TERMINADO", "mes en curso")
            esperar(llamar(s, "POST", "/api/v1/periodos/2027-01/cerrar"), 409, "PERIODO_NO_TERMINADO", "mes futuro")
            val cerrado = llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar")
            esperar(cerrado, 200, contexto = "cierre")
            igual("CERRADO", cerrado.mapa["estado"], "estado tras cerrar")
            afirmar(cerrado.mapa["cerradoEn"] != null) { "cerradoEn debe tener valor" }
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 409, "PERIODO_YA_CERRADO", "cerrar dos veces")
            // Un mes cerrado bloquea alta, edición y baja de sus movimientos.
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-06")), 409, "PERIODO_CERRADO", "alta en mes cerrado")
            esperar(llamar(s, "PUT", "/api/v1/movimientos/$mov", gasto("11", "2026-10-05")), 409, "PERIODO_CERRADO", "edición en mes cerrado")
            esperar(llamar(s, "DELETE", "/api/v1/movimientos/$mov"), 409, "PERIODO_CERRADO", "baja en mes cerrado")
            // Mover un movimiento de un mes abierto a uno cerrado tampoco se permite, y no cambia nada.
            esperar(llamar(s, "PUT", "/api/v1/movimientos/$otroMes", gasto("20", "2026-10-06")), 409, "PERIODO_CERRADO", "mover a mes cerrado")
            igual("2026-09-05", llamar(s, "GET", "/api/v1/movimientos/$otroMes").mapa["fecha"], "el movimiento no se movió")
            // Los demás meses siguen abiertos.
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-09-06")), 201, contexto = "alta en otro mes")
            // Reabrir.
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-09/reabrir"), 409, "PERIODO_NO_CERRADO", "reabrir un mes abierto")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-08/reabrir"), 409, "PERIODO_NO_CERRADO", "reabrir un mes sin cabecera")
            val reabierto = llamar(s, "POST", "/api/v1/periodos/2026-10/reabrir")
            esperar(reabierto, 200, contexto = "reapertura")
            igual("ABIERTO", reabierto.mapa["estado"], "estado tras reabrir")
            igual(null, reabierto.mapa["cerradoEn"], "sin fecha de cierre")
            esperar(llamar(s, "PUT", "/api/v1/movimientos/$mov", gasto("11", "2026-10-05")), 200, contexto = "edición tras reabrir")
        }

        caso("los saldos se declaran por periodo, se validan, se reemplazan y piden reconfirmar al reabrir") { e ->
            val s = e.nueva("p2.db")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-11/saldos", SALDOS + ("fechaSaldo" to "2026-11-03")), 409, "PERIODO_NO_TERMINADO", "mes en curso")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("fechaSaldo" to "2026-09-30")), 422, "FECHA_SALDO_INVALIDA", "fecha anterior al mes")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("fechaSaldo" to "2026-11-04")), 422, "FECHA_SALDO_INVALIDA", "fecha futura")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("reservaEmergencia" to "6000")), 422, "SALDOS_INVALIDOS", contexto = "reserva mayor que los líquidos")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("activosTotales" to "-1")), 400, "VALIDACION_FALLIDA", "importe negativo")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS - "cuotasPrevistas"), 400, "VALIDACION_FALLIDA", "falta un campo")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("usuarioId" to 1)), 400, "CUERPO_INVALIDO", "propiedad desconocida")
            igual(0L, contar(s, "saldo_periodo"), "los rechazos no guardaron nada")
            val primera = llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("gastoEsencialEstimado" to "8000.5"))
            esperar(primera, 200, contexto = "declarar")
            igual("DECLARADO_USUARIO", primera.mapa["procedencia"], "procedencia")
            igual("8000.50", primera.mapa["gastoEsencialEstimado"], "estimado")
            igual(false, primera.mapa["requiereReconfirmacion"], "no requiere reconfirmar")
            igual("9000.00", (primera.mapa["posicion"] as Map<*, *>)["patrimonio"], "patrimonio = 10000 - (1000 + 0)")
            // Idempotente: declarar de nuevo reemplaza, no duplica.
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("procedencia" to "CONFIRMADO_USUARIO")), 200, contexto = "reconfirmar")
            igual(1L, contar(s, "saldo_periodo"), "un solo juego de saldos por periodo")
            val consulta = llamar(s, "GET", "/api/v1/periodos/2026-10")
            igual("CONFIRMADO_USUARIO", (consulta.mapa["saldos"] as Map<*, *>)["procedencia"], "se reemplazó")
            igual(null, (consulta.mapa["saldos"] as Map<*, *>)["gastoEsencialEstimado"], "el estimado se reemplazó también")
            // Suficiencia: sin cerrar, falta el cierre.
            val suf = consulta.mapa["suficiencia"] as Map<*, *>
            igual(false, suf["suficiente"], "periodo abierto: no suficiente")
            igual(listOf("PERIODO_NO_CERRADO"), (suf["motivos"] as List<*>).map { (it as Map<*, *>)["codigo"] }, "motivo")
            // Cerrado y con saldos del último día: suficiente.
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            igual(true, (llamar(s, "GET", "/api/v1/periodos/2026-10").mapa["suficiencia"] as Map<*, *>)["suficiente"], "cerrado y con saldos del cierre")
            // Reabrir los conserva pero pide reconfirmar.
            val reabierto = llamar(s, "POST", "/api/v1/periodos/2026-10/reabrir")
            igual(true, (reabierto.mapa["saldos"] as Map<*, *>)["requiereReconfirmacion"], "pide reconfirmar tras reabrir")
            igual("5000.00", ((reabierto.mapa["saldos"] as Map<*, *>)["posicion"] as Map<*, *>)["activosLiquidos"], "los saldos se conservan")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS), 200, contexto = "reconfirmar de nuevo")
            igual(false, (llamar(s, "GET", "/api/v1/periodos/2026-10").mapa["saldos"] as Map<*, *>)["requiereReconfirmacion"], "se limpia al reconfirmar")
            // Fecha del saldo distinta del último día del mes: se acepta, pero no es del cierre.
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS + ("fechaSaldo" to "2026-10-15")), 200, contexto = "saldo a mitad de mes")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cerrar de nuevo")
            val motivos = ((llamar(s, "GET", "/api/v1/periodos/2026-10").mapa["suficiencia"] as Map<*, *>)["motivos"] as List<*>).map { (it as Map<*, *>)["codigo"] }
            igual(listOf("SALDOS_NO_SON_DEL_CIERRE_DEL_MES"), motivos, "motivo por fecha del saldo")
        }

        caso("el resumen del periodo se calcula desde los movimientos, con sumas exactas y sin dividir entre cero") { e ->
            val s = e.nueva("p3.db")
            val deuda = deudaNueva(s)
            val vacio = llamar(s, "GET", "/api/v1/periodos/2026-10/resumen")
            esperar(vacio, 200, contexto = "resumen vacío")
            igual("0.00", vacio.mapa["excedente"], "excedente vacío")
            val sinIngreso = vacio.mapa["tasaExcedente"] as Map<*, *>
            igual(null, sinIngreso["valor"], "sin ingresos la tasa NO es 0")
            afirmar(sinIngreso["motivo"] != null) { "debe explicar por qué no se calcula" }
            listOf(
                ingreso("1000.00", "2026-10-01"), gasto("0.10", "2026-10-02"), gasto("0.20", "2026-10-03", "TRANSPORTE"), gasto("250.20", "2026-10-04", "VIVIENDA"),
                mapOf("tipo" to "PAGO_DEUDA", "monto" to "100.00", "fecha" to "2026-10-10", "deudaId" to deuda),
                gasto("500", "2026-09-30"), // otro mes: no entra
            ).forEach { esperar(llamar(s, "POST", "/api/v1/movimientos", it), 201, contexto = "alta") }
            val r = llamar(s, "GET", "/api/v1/periodos/2026-10/resumen")
            igual("1000.00", r.mapa["ingresosNetos"], "ingresos")
            igual("250.50", r.mapa["gastosConsumo"], "gastos de consumo")
            igual("100.00", r.mapa["pagosDeudaReales"], "pagos de deuda")
            igual("350.50", r.mapa["egresosTotales"], "egresos = consumo + pagos")
            igual("649.50", r.mapa["excedente"], "excedente = ingresos - egresos")
            igual(BigDecimal(5), r.mapa["cantidadMovimientos"], "cantidad")
            igual("64.95", (r.mapa["tasaExcedente"] as Map<*, *>)["valor"], "tasa de excedente = 649.50 / 1000 × 100, con 2 decimales")
            igual(true, r.mapa["parcial"], "un mes abierto es parcial")
            val categorias = (r.mapa["porCategoria"] as List<*>).map { (it as Map<*, *>)["categoria"] }
            igual(listOf("VIVIENDA", "ALIMENTACION", "TRANSPORTE", "SALARIO"), categorias, "categorías con movimientos, en el orden del catálogo (el pago de deuda no tiene categoría)")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            igual(false, llamar(s, "GET", "/api/v1/periodos/2026-10/resumen").mapa["parcial"], "cerrado ya no es parcial")
        }

        caso("los saldos sugeridos son los actuales y no se guardan") { e ->
            val s = e.nueva("p4.db")
            s.activoService.crear(1, DatosActivo("Caja", TipoActivo.LIQUIDO, BigDecimal("700.00")))
            val r = llamar(s, "GET", "/api/v1/periodos/2026-10/saldos/sugeridos")
            esperar(r, 200, contexto = "sugeridos")
            igual("ACTUAL", r.mapa["origen"], "origen")
            igual("2026-11-03", r.mapa["fechaConsulta"], "fecha de consulta")
            igual("700.00", (r.mapa["posicion"] as Map<*, *>)["activosLiquidos"], "líquidos actuales")
            igual(0L, contar(s, "saldo_periodo"), "no se guardó nada")
            igual(0L, contar(s, "registro_mensual"), "ni se creó cabecera")
        }

        // ---------------------------------------------------------------------------------------------- transacciones
        caso("si una operación falla después de crear la cabecera del mes, la cabecera también se revierte") { e ->
            val s = e.nueva("t1.db")
            lanza<IllegalStateException>("fallo después de crear la cabecera") {
                s.transacciones.escritura("prueba") {
                    s.periodos.obtenerOCrearBloqueado(1, YearMonth.of(2026, 10), java.time.Instant.parse("2026-11-03T19:00:00Z"))
                    igual(1L, contar(s, "registro_mensual"), "la cabecera existe dentro de la transacción")
                    throw IllegalStateException("fallo simulado")
                }
            }
            igual(0L, contar(s, "registro_mensual"), "la cabecera se revirtió")
            // Y una operación de negocio rechazada tampoco deja cabeceras: mover a un mes cerrado.
            val mov = id(llamar(s, "POST", "/api/v1/movimientos", gasto("1", "2026-10-05")))
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            val antes = contar(s, "registro_mensual")
            esperar(llamar(s, "PUT", "/api/v1/movimientos/$mov", gasto("1", "2026-10-06")), 409, "PERIODO_CERRADO", "edición rechazada")
            igual(antes, contar(s, "registro_mensual"), "el rechazo no cambió las cabeceras")
        }

        caso("crear la cabecera dentro de una lectura falla y no deja nada (no se ignora en silencio)") { e ->
            val s = e.nueva("t2.db")
            lanza<SQLiteException>("crear cabecera dentro de una lectura") {
                s.transacciones.lectura("prueba") {
                    s.periodos.obtenerOCrearBloqueado(1, YearMonth.of(2026, 10), java.time.Instant.parse("2026-11-03T19:00:00Z"))
                }
            }
            igual(0L, contar(s, "registro_mensual"), "no se creó nada")
        }

        caso("alta y baja son atómicas con el cierre: una baja rechazada no deja el movimiento a medias") { e ->
            val s = e.nueva("t3.db")
            val mov = id(llamar(s, "POST", "/api/v1/movimientos", gasto("10", "2026-10-05")))
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            esperar(llamar(s, "DELETE", "/api/v1/movimientos/$mov"), 409, "PERIODO_CERRADO", "baja rechazada")
            igual(1L, contar(s, "movimiento"), "el movimiento sigue")
        }

        // ---------------------------------------------------------------------------------------------- aislamiento
        caso("un usuario no ve ni modifica movimientos, periodos ni saldos de otro") { e ->
            val s = e.nueva("i1.db")
            s.almacen.bd.execSQL("INSERT INTO usuario (id, email, nombre, creado_en) VALUES (2, 'otro@x', 'Otro', '2026-01-01')")
            val deuda = deudaNueva(s)
            val m1 = s.movimientoService.crear(1, DatosMovimiento(TipoMovimiento.GASTO, BigDecimal("10.00"), LocalDate.of(2026, 10, 5), CategoriaMovimiento.SALUD))
            s.periodoService.cerrar(1, YearMonth.of(2026, 10))
            // El usuario 2 no ve el movimiento del 1, ni siquiera por identificador.
            lanza<RecursoNoEncontradoException>("obtener ajeno") { s.movimientoService.obtener(2, m1.id) }
            lanza<RecursoNoEncontradoException>("editar ajeno") {
                s.movimientoService.actualizar(2, m1.id, DatosMovimiento(TipoMovimiento.GASTO, BigDecimal("1.00"), LocalDate.of(2026, 10, 5), CategoriaMovimiento.SALUD))
            }
            lanza<RecursoNoEncontradoException>("eliminar ajeno") { s.movimientoService.eliminar(2, m1.id) }
            lanza<RecursoNoEncontradoException>("pago a una deuda ajena") {
                s.movimientoService.crear(2, DatosMovimiento(TipoMovimiento.PAGO_DEUDA, BigDecimal("1.00"), LocalDate.of(2026, 10, 5), null, deuda))
            }
            igual(0L, s.movimientoService.listar(2, com.finsana.finanzas.domain.FiltroMovimientos()).total, "el listado del usuario 2 está vacío")
            igual(1L, s.movimientoService.listar(1, com.finsana.finanzas.domain.FiltroMovimientos()).total, "el del usuario 1 conserva el suyo")
            // El mes cerrado del 1 no cierra nada del 2: cada uno tiene sus cabeceras.
            igual(com.finsana.finanzas.domain.EstadoPeriodo.ABIERTO, s.periodoService.estado(2, YearMonth.of(2026, 10)), "el mes del usuario 2 sigue abierto")
            s.movimientoService.crear(2, DatosMovimiento(TipoMovimiento.GASTO, BigDecimal("5.00"), LocalDate.of(2026, 10, 6), CategoriaMovimiento.SALUD))
            igual(2L, contar(s, "registro_mensual"), "una cabecera por usuario y mes")
            // Los saldos se buscan por usuario y mes, a través de la cabecera.
            s.periodoService.declararSaldos(
                1, YearMonth.of(2026, 10),
                com.finsana.finanzas.domain.DeclaracionSaldos(
                    LocalDate.of(2026, 10, 31), com.finsana.finanzas.domain.ProcedenciaSaldos.DECLARADO_USUARIO,
                    com.finsana.finanzas.domain.PosicionPatrimonial(BigDecimal(100), BigDecimal(50), BigDecimal(10), BigDecimal(5), BigDecimal(1), BigDecimal.ZERO, BigDecimal.ZERO),
                ),
            )
            afirmar(s.periodoService.saldos(1, YearMonth.of(2026, 10)) != null) { "el usuario 1 ve sus saldos" }
            afirmar(s.periodoService.saldos(2, YearMonth.of(2026, 10)) == null) { "el usuario 2 no ve los saldos del 1" }
        }

        // ---------------------------------------------------------------------------------------------- persistencia
        caso("movimientos, cierres y saldos sobreviven a cerrar y reabrir la base") { e ->
            val s = e.nueva("z1.db")
            esperar(llamar(s, "POST", "/api/v1/movimientos", gasto("33.33", "2026-10-05", "SALUD", "Dentista")), 201, contexto = "alta")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", SALDOS), 200, contexto = "saldos")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            s.almacen.close()
            val r = e.abrir("z1.db")
            val periodo = llamar(r, "GET", "/api/v1/periodos/2026-10")
            igual("CERRADO", periodo.mapa["estado"], "sigue cerrado")
            igual(true, (periodo.mapa["suficiencia"] as Map<*, *>)["suficiente"], "suficiente tras reiniciar")
            igual("5000.00", ((periodo.mapa["saldos"] as Map<*, *>)["posicion"] as Map<*, *>)["activosLiquidos"], "saldos conservados")
            val lista = llamar(r, "GET", "/api/v1/movimientos?mes=2026-10")
            igual("33.33", ((lista.mapa["elementos"] as List<*>)[0] as Map<*, *>)["monto"], "movimiento conservado")
            igual("Dentista", ((lista.mapa["elementos"] as List<*>)[0] as Map<*, *>)["concepto"], "concepto conservado")
            esperar(llamar(r, "POST", "/api/v1/movimientos", gasto("1", "2026-10-06")), 409, "PERIODO_CERRADO", "el cierre sigue bloqueando")
        }
    }
}
