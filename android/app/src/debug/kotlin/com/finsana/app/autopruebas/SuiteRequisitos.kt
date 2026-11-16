package com.finsana.app.autopruebas

import android.database.sqlite.SQLiteDatabase
import com.finsana.app.Servicios
import java.math.BigDecimal

/**
 * Consulta de requisitos del análisis y recorrido «analizar un mes» sobre SQLite REAL (reloj fijo: hoy es 2026-11-03, así que
 * octubre de 2026 ya terminó). La vista previa debe coincidir con el análisis real con los mismos datos y no tener efectos.
 */
object SuiteRequisitos {

    private fun escalar(bd: SQLiteDatabase, sql: String): String? =
        bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun contar(s: Servicios, tabla: String): Long = escalar(s.almacen.bd, "SELECT count(*) FROM $tabla")!!.toLong()

    private fun esperar(r: Resp, estado: Int, codigo: String? = null, contexto: String) {
        afirmar(r.estado == estado && (codigo == null || r.codigo == codigo)) { "$contexto: esperado $estado ${codigo ?: ""}, obtenido ${r.estado} ${r.texto}" }
    }

    private fun mov(s: Servicios, tipo: String, monto: String, fecha: String, categoria: String? = null, deuda: Long? = null): Long {
        val cuerpo = mutableMapOf<String, Any?>("tipo" to tipo, "monto" to monto, "fecha" to fecha)
        if (categoria != null) cuerpo["categoria"] = categoria
        if (deuda != null) cuerpo["deudaId"] = deuda
        val r = llamar(s, "POST", "/api/v1/movimientos", cuerpo)
        esperar(r, 201, contexto = "alta de $tipo")
        return (r.mapa["id"] as BigDecimal).toLong()
    }

    private fun saldos(
        cuotas: String = "600", estimado: String? = null, reserva: String = "3000", liquidos: String = "5000", inversiones: String = "2000", totales: String = "10000",
    ): Map<String, Any?> = mutableMapOf<String, Any?>(
        "fechaSaldo" to "2026-10-31", "procedencia" to "DECLARADO_USUARIO", "activosTotales" to totales, "activosLiquidos" to liquidos,
        "inversiones" to inversiones, "reservaEmergencia" to reserva, "saldoDeudas" to "1000", "pasivosRegistrados" to "0", "cuotasPrevistas" to cuotas,
    ).also { if (estimado != null) it["gastoEsencialEstimado"] = estimado }

    private fun declarar(s: Servicios, cuerpo: Map<String, Any?>, mes: String = "2026-10") =
        esperar(llamar(s, "PUT", "/api/v1/periodos/$mes/saldos", cuerpo), 200, contexto = "saldos de $mes")

    private fun cerrar(s: Servicios, mes: String) = esperar(llamar(s, "POST", "/api/v1/periodos/$mes/cerrar"), 200, contexto = "cierre de $mes")

    private fun req(s: Servicios, mes: String = "2026-10"): Resp = llamar(s, "GET", "/api/v1/periodos/$mes/requisitos-analisis").also { esperar(it, 200, contexto = "requisitos de $mes") }

    private fun codigos(r: Resp): List<Any?> = (r.mapa["motivos"] as List<*>).map { (it as Map<*, *>)["codigo"] }

    private fun referencia(r: Resp) = r.mapa["referencia"] as Map<*, *>

    /** Ingresos 10000 y gasto básico de vivienda en octubre; opcionalmente los tres meses anteriores cerrados con vivienda 1000. */
    private fun octubre(s: Servicios, historial: Boolean) {
        if (historial) {
            for (m in listOf("2026-07", "2026-08", "2026-09")) {
                mov(s, "INGRESO", "5000", "$m-05", "SALARIO")
                mov(s, "GASTO", "1000", "$m-06", "VIVIENDA")
                cerrar(s, m)
            }
        }
        mov(s, "INGRESO", "10000", "2026-10-01", "SALARIO")
        mov(s, "GASTO", "4000", "2026-10-03", "VIVIENDA")
    }

    fun suite(): Suite = Suite("Requisitos del análisis").apply {

        caso("con tres meses cerrados la vista previa usa el promedio, coincide con el análisis real y no tiene efectos") { e ->
            val s = e.nueva("q1.db")
            octubre(s, historial = true)
            declarar(s, saldos(estimado = "9999")) // el estimado se ignora
            cerrar(s, "2026-10")
            val antes = listOf("registro_mensual", "saldo_periodo", "analisis_financiero", "movimiento").map { contar(s, it) }
            val previa = req(s)
            igual(antes, listOf("registro_mensual", "saldo_periodo", "analisis_financiero", "movimiento").map { contar(s, it) }, "consultar no cambia ninguna tabla")
            igual(true, previa.mapa["puedeAnalizar"], "se puede analizar")
            val ref = referencia(previa)
            igual("PROMEDIO_TRES_MESES_CERRADOS", ref["fuente"], "fuente: el promedio histórico gana al estimado")
            igual("1000.00", ref["gastoEsencialMensual"], "promedio de julio a septiembre")
            igual("1600.00", ref["gastoReferenciaMensual"], "1000 de promedio + 600 de cuotas")
            igual(listOf("2026-07", "2026-08", "2026-09"), ((previa.mapa["historial"] as Map<*, *>)["meses"] as List<*>).map { (it as Map<*, *>)["mes"] }, "meses utilizados")
            // Diferencia entre el promedio histórico y la sugerencia del propio mes.
            igual("4000.00", (previa.mapa["gastosBasicosDelMes"] as Map<*, *>)["total"], "los gastos básicos de octubre son 4000")
            val real = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(real, 201, contexto = "análisis real")
            igual(ref["gastoReferenciaMensual"], ((real.mapa["datos"] as Map<*, *>)["referenciaGasto"] as Map<*, *>)["gastoReferenciaMensual"], "la vista previa y el análisis usan la misma referencia")
        }

        caso("sin tres meses cerrados y sin estimado falta el estimado: es ausencia, no cero, y el análisis real da el mismo motivo") { e ->
            val s = e.nueva("q2.db")
            octubre(s, historial = false)
            declarar(s, saldos(estimado = null))
            cerrar(s, "2026-10")
            val previa = req(s)
            igual(false, previa.mapa["puedeAnalizar"], "no se puede analizar")
            igual("FALTA_ESTIMADO", referencia(previa)["fuente"], "fuente")
            igual(listOf<Any?>("SIN_REFERENCIA_DE_GASTO"), codigos(previa), "motivo")
            val real = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
            esperar(real, 422, "DATOS_INSUFICIENTES", "análisis real")
            igual(codigos(previa), (real.mapa["detalles"] as List<*>).map { (it as Map<*, *>)["campo"] }, "mismos motivos que la vista previa")
            igual(0L, contar(s, "analisis_financiero"), "no se guardó ningún análisis")
        }

        caso("cero confirmado: con cuotas en cero sigue bloqueado; con cuotas positivas la referencia es solo deuda; corregir en un mes cerrado no exige reabrir") { e ->
            val s = e.nueva("q3.db")
            octubre(s, historial = false)
            declarar(s, saldos(estimado = "0.00", cuotas = "0"))
            cerrar(s, "2026-10")
            var previa = req(s)
            igual("ESTIMADO_USUARIO", referencia(previa)["fuente"], "hay un estimado declarado: es un cero, no una ausencia")
            igual("0.00", referencia(previa)["gastoReferenciaMensual"], "referencia en cero")
            igual(listOf<Any?>("GASTO_REFERENCIA_CERO"), codigos(previa), "motivo")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/analisis"), 422, "DATOS_INSUFICIENTES", "un cero no permite calcular la cobertura")
            // Cuotas positivas: la referencia queda formada solo por deuda (se puede analizar; la pantalla advierte antes de continuar).
            declarar(s, saldos(estimado = "0.00", cuotas = "700"))
            previa = req(s)
            igual(true, previa.mapa["puedeAnalizar"], "con cuotas positivas se puede")
            igual("0.00", referencia(previa)["gastoEsencialMensual"], "el gasto esencial sigue en cero")
            igual("700.00", referencia(previa)["gastoReferenciaMensual"], "referencia formada solo por las cuotas")
            // Corrección sobre el mes cerrado: valores inválidos se rechazan por las restricciones y no pisan lo guardado.
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", saldos(estimado = "-5")), 400, "VALIDACION_FALLIDA", "estimado negativo")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", saldos(estimado = "abc")), 400, "CUERPO_INVALIDO", "estimado ilegible")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", saldos(estimado = "1.234")), 400, "VALIDACION_FALLIDA", "tres decimales")
            igual("0.00", (req(s).mapa["saldos"] as Map<*, *>)["gastoEsencialEstimado"], "lo rechazado no cambió el estimado guardado")
            igual("CERRADO", req(s).mapa["estado"], "el mes sigue cerrado: no se reabrió nada")
            declarar(s, saldos(estimado = "1500", cuotas = "0"))
            previa = req(s)
            igual("1500.00", referencia(previa)["gastoReferenciaMensual"], "corregido sin reabrir")
            igual(true, previa.mapa["puedeAnalizar"], "ahora se puede analizar")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/analisis"), 201, contexto = "análisis tras la corrección")
        }

        caso("cierre correcto seguido de fallo al analizar: el mes queda cerrado, no hay análisis y el reintento no duplica") { e ->
            val s = e.nueva("q4.db")
            octubre(s, historial = false)
            declarar(s, saldos(estimado = null))
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 200, contexto = "cierre")
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/analisis"), 422, "DATOS_INSUFICIENTES", "el análisis falla")
            igual("CERRADO", llamar(s, "GET", "/api/v1/periodos/2026-10").mapa["estado"], "el mes quedó cerrado")
            igual(0L, contar(s, "analisis_financiero"), "no hay análisis")
            esperar(llamar(s, "POST", "/api/v1/movimientos", mapOf("tipo" to "GASTO", "monto" to "1", "fecha" to "2026-10-20", "categoria" to "SALUD")), 409, "PERIODO_CERRADO", "los movimientos siguen bloqueados")
            // Reintento: primero se completa lo que faltaba (el estimado) y luego se analiza; el cierre no se repite.
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/cerrar"), 409, "PERIODO_YA_CERRADO", "cerrar otra vez no se repite")
            declarar(s, saldos(estimado = "1200"))
            esperar(llamar(s, "POST", "/api/v1/periodos/2026-10/analisis"), 201, contexto = "reintento del análisis")
            igual(1L, contar(s, "analisis_financiero"), "exactamente un análisis tras fallo y reintento")
        }

        caso("un recibo bimestral y los pagos de deuda: el movimiento original no cambia y la deuda no se cuenta como gasto básico") { e ->
            val s = e.nueva("q5.db")
            val deuda = s.deudaService.crear(1, com.finsana.finanzas.domain.DatosDeuda("Tarjeta", com.finsana.finanzas.domain.TipoDeuda.TARJETA_CREDITO, BigDecimal("1000"), BigDecimal("600"), null, true)).id
            mov(s, "INGRESO", "10000", "2026-10-01", "SALARIO")
            val recibo = mov(s, "GASTO", "1200", "2026-10-10", "SERVICIOS") // recibo de dos meses de luz
            mov(s, "GASTO", "300", "2026-10-11", "ENTRETENIMIENTO")
            mov(s, "PAGO_DEUDA", "600", "2026-10-15", deuda = deuda)
            val previa = req(s)
            igual("1200.00", (previa.mapa["gastosBasicosDelMes"] as Map<*, *>)["total"], "solo el recibo es básico: no entran el entretenimiento ni el pago de deuda")
            igual("1500.00", (previa.mapa["movimientos"] as Map<*, *>)["gastosConsumo"], "el flujo no cambia")
            igual("600.00", (previa.mapa["movimientos"] as Map<*, *>)["pagosDeudaReales"], "el pago de deuda va aparte")
            igual("2100.00", (previa.mapa["movimientos"] as Map<*, *>)["egresosTotales"], "egresos = consumo + pagos, sin duplicar")
            val original = llamar(s, "GET", "/api/v1/movimientos/$recibo")
            igual("1200.00", original.mapa["monto"], "el movimiento original queda intacto")
            igual("SERVICIOS", original.mapa["categoria"], "y su categoría también")
        }

        caso("mes sin movimientos, mes abierto y datos parciales: se explica qué falta y no se afirma nada de más") { e ->
            val s = e.nueva("q6.db")
            val vacio = req(s, "2026-09")
            igual(BigDecimal.ZERO, vacio.mapa["movimientos"].let { (it as Map<*, *>)["cantidad"] }, "sin movimientos")
            igual("0.00", (vacio.mapa["gastosBasicosDelMes"] as Map<*, *>)["total"], "sin gastos básicos")
            igual(false, vacio.mapa["puedeAnalizar"], "no se puede analizar")
            afirmar("PERIODO_NO_CERRADO" in codigos(vacio) && "SALDOS_NO_DECLARADOS" in codigos(vacio)) { "motivos: ${vacio.texto}" }
            mov(s, "GASTO", "100", "2026-11-02", "SALUD")
            val enCurso = req(s, "2026-11")
            igual(false, enCurso.mapa["mesTerminado"], "el mes en curso no ha terminado")
            igual("ABIERTO", enCurso.mapa["estado"], "y sigue abierto")
            igual(0L, contar(s, "saldo_periodo"), "consultar no guardó saldos")
        }

        caso("la composición de activos acepta reserva dentro de líquidos y otros bienes, y rechaza una reserva mayor") { e ->
            val s = e.nueva("q7.db")
            octubre(s, historial = false)
            // líquidos 5000 (la reserva de 3000 está DENTRO), inversiones 2000, otros bienes 1000 -> totales 8000 (no 11000).
            declarar(s, saldos(estimado = "1000", reserva = "3000", liquidos = "5000", inversiones = "2000", totales = "8000"))
            val pos = (req(s).mapa["saldos"] as Map<*, *>)["posicion"] as Map<*, *>
            igual("8000.00", pos["activosTotales"], "totales = líquidos + inversiones + otros, sin sumar la reserva otra vez")
            igual("7000.00", pos["patrimonio"], "patrimonio = 8000 - 1000 de deudas")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", saldos(reserva = "6000", liquidos = "5000", totales = "8000")), 422, "SALDOS_INVALIDOS", "reserva mayor que los líquidos")
            esperar(llamar(s, "PUT", "/api/v1/periodos/2026-10/saldos", saldos(liquidos = "5000", inversiones = "2000", totales = "6000")), 422, "SALDOS_INVALIDOS", "totales menores que líquidos + inversiones")
        }

        caso("antes de cerrar avisa de lo que fallaría después (ingresos o referencia en cero) y dice cuándo está listo para cerrar") { e ->
            val s = e.nueva("q9.db")
            mov(s, "GASTO", "1000", "2026-10-03", "VIVIENDA") // sin ingresos
            declarar(s, saldos(estimado = "1000"))
            var previa = req(s)
            igual(listOf<Any?>("PERIODO_NO_CERRADO", "INGRESOS_NETOS_CERO"), codigos(previa), "avisa del ingreso ANTES de cerrar")
            igual(false, previa.mapa["listoParaCerrar"], "cerrar no resolvería nada")
            mov(s, "INGRESO", "5000", "2026-10-01", "SALARIO")
            previa = req(s)
            igual(listOf<Any?>("PERIODO_NO_CERRADO"), codigos(previa), "solo falta cerrar")
            igual(true, previa.mapa["listoParaCerrar"], "listo para cerrar")
            igual(0L, contar(s, "analisis_financiero"), "consultar no genera análisis")
            cerrar(s, "2026-10")
            previa = req(s)
            igual(false, previa.mapa["listoParaCerrar"], "ya cerrado")
            igual(true, previa.mapa["puedeAnalizar"], "y ahora se puede analizar")
        }

        caso("los requisitos se conservan al cerrar y reabrir la base") { e ->
            val s = e.nueva("q8.db")
            octubre(s, historial = true)
            declarar(s, saldos(estimado = "1100"))
            cerrar(s, "2026-10")
            val antes = req(s).texto
            s.almacen.close()
            val r = e.abrir("q8.db")
            igual(antes, req(r).texto, "la vista previa es idéntica tras reiniciar")
        }
    }
}
