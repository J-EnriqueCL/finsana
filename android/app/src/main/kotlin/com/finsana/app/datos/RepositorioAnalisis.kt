package com.finsana.app.datos

import android.content.ContentValues
import android.database.Cursor
import com.finsana.app.json.Json
import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.ReglaActivada
import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisRepositorio
import com.finsana.finanzas.domain.CategoriaRecomendacion
import com.finsana.finanzas.domain.CodigoRecomendacion
import com.finsana.finanzas.domain.FlujoPeriodo
import com.finsana.finanzas.domain.IndicadoresGuardados
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.MotivoNoCalculo
import com.finsana.finanzas.domain.NivelRiesgo
import com.finsana.finanzas.domain.NivelSalud
import com.finsana.finanzas.domain.NuevoAnalisis
import com.finsana.finanzas.domain.OrigenSaldos
import com.finsana.finanzas.domain.Pagina
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.PuntajeGuardado
import com.finsana.finanzas.domain.Recomendacion
import com.finsana.finanzas.domain.ReferenciaUsada
import com.finsana.finanzas.domain.TipoRecomendacion
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.YearMonth

/**
 * Análisis financieros: fotografía inmutable. Mismas reglas que el resto de repositorios SQLite (propietario siempre, importes como
 * texto) más:
 * - `guardar` inserta el análisis y TODAS sus recomendaciones; debe correr dentro de la transacción del llamador, así un fallo en una
 *   recomendación revierte también el análisis.
 * - Las recomendaciones se leen con acceso indirecto: nunca por `analisis_id` a secas, sino unidas al análisis del propietario.
 * - La base impide por disparador cualquier UPDATE; aquí tampoco existe una operación de edición.
 */
class AnalisisRepositorioSqlite(private val almacen: Almacen) : AnalisisRepositorio {

    private val columnas = "id, usuario_id, periodo, creado_en, version_modelo, huella_modelo, periodo_cerrado_en, fecha_saldo, saldo_capturado_en, " +
        "saldo_procedencia, ingresos_netos, gastos_consumo, pagos_deuda_reales, excedente, activos_totales, activos_liquidos, inversiones, " +
        "reserva_emergencia, saldo_deudas, pasivos_registrados, cuotas_previstas, gasto_esencial_mensual, gasto_referencia_mensual, " +
        "metodo_gasto_referencia, meses_historial, tasa_excedente, carga_deuda, cobertura_emergencia, deuda_activos, deuda_activos_motivo, " +
        "tasa_excedente_evaluada, carga_deuda_evaluada, cobertura_emergencia_evaluada, salud_puntaje, salud_puntaje_original, salud_nivel, " +
        "riesgo_puntaje, riesgo_puntaje_original, riesgo_nivel, traza_inferencia"

    private fun Cursor.d(i: Int): BigDecimal = Formatos.leerDecimal(getString(i))

    private fun Cursor.t(i: Int): String = getString(i)

    private fun Cursor.tn(i: Int): String? = if (isNull(i)) null else getString(i)

    override fun guardar(usuarioId: Long, analisis: NuevoAnalisis): AnalisisFinanciero {
        val f = analisis.flujo
        val p = analisis.posicion
        val r = analisis.referencia
        val ind = analisis.indicadores
        val v = ContentValues().apply {
            put("usuario_id", usuarioId)
            put("periodo", Formatos.mes(analisis.periodo))
            put("creado_en", Formatos.instante(analisis.creadoEn))
            put("version_modelo", analisis.versionModelo)
            put("huella_modelo", analisis.huellaModelo)
            put("periodo_cerrado_en", Formatos.instante(analisis.periodoCerradoEn))
            put("fecha_saldo", Formatos.fecha(analisis.saldos.fechaSaldo))
            put("saldo_capturado_en", Formatos.instante(analisis.saldos.capturadoEn))
            put("saldo_procedencia", analisis.saldos.procedencia.name)
            put("ingresos_netos", dos(f.ingresosNetos))
            put("gastos_consumo", dos(f.gastosConsumo))
            put("pagos_deuda_reales", dos(f.pagosDeudaReales))
            put("egresos_totales", dos(f.egresosTotales))
            put("excedente", dos(f.excedente))
            put("activos_totales", dos(p.activosTotales))
            put("activos_liquidos", dos(p.activosLiquidos))
            put("inversiones", dos(p.inversiones))
            put("reserva_emergencia", dos(p.reservaEmergencia))
            put("saldo_deudas", dos(p.saldoDeudas))
            put("pasivos_registrados", dos(p.pasivosRegistrados))
            put("pasivos_totales", dos(p.pasivosTotales))
            put("patrimonio", dos(p.patrimonio))
            put("cuotas_previstas", dos(p.cuotasPrevistas))
            put("gasto_esencial_mensual", dos(r.gastoEsencialMensual))
            put("gasto_referencia_mensual", dos(r.gastoReferenciaMensual))
            put("metodo_gasto_referencia", r.metodo.name)
            put("meses_historial", r.mesesUtilizados.takeIf { it.isNotEmpty() }?.joinToString(",") { it.toString() })
            put("tasa_excedente", dos(ind.tasaExcedente))
            put("carga_deuda", dos(ind.cargaDeuda))
            put("cobertura_emergencia", dos(ind.coberturaEmergencia))
            put("deuda_activos", ind.deudaActivos?.let { dos(it) })
            put("deuda_activos_motivo", ind.deudaActivosMotivo?.name)
            put("tasa_excedente_evaluada", dos(evaluada(analisis.entradasEvaluadas.tasaExcedente)))
            put("carga_deuda_evaluada", dos(evaluada(analisis.entradasEvaluadas.cargaDeuda)))
            put("cobertura_emergencia_evaluada", dos(evaluada(analisis.entradasEvaluadas.coberturaEmergencia)))
            put("salud_puntaje", dos(analisis.salud.puntaje))
            put("salud_puntaje_original", Formatos.decimalFijo(analisis.salud.puntajeOriginal.setScale(6, RoundingMode.HALF_UP), 6))
            put("salud_nivel", analisis.salud.nivel.name)
            put("riesgo_puntaje", dos(analisis.riesgo.puntaje))
            put("riesgo_puntaje_original", Formatos.decimalFijo(analisis.riesgo.puntajeOriginal.setScale(6, RoundingMode.HALF_UP), 6))
            put("riesgo_nivel", analisis.riesgo.nivel.name)
            put(
                "traza_inferencia",
                analisis.traza?.let { reglas ->
                    Json.escribir(reglas.map { mapOf("bloque" to it.bloque, "numero" to it.numero, "grado" to BigDecimal.valueOf(it.grado)) })
                },
            )
        }
        val id = almacen.bd.insertOrThrow("analisis_financiero", null, v)
        // TODAS las recomendaciones, dentro de la transacción del llamador.
        analisis.recomendaciones.forEach { rec ->
            val rv = ContentValues().apply {
                put("analisis_id", id)
                put("codigo", rec.codigo.name)
                put("tipo", rec.tipo.name)
                put("categoria", rec.categoria.name)
                put("prioridad", rec.prioridad)
                put("titulo", rec.titulo)
                put("explicacion", rec.explicacion)
                put("evidencia", Json.escribir(rec.evidencia.toSortedMap()))
                put("creado_en", Formatos.instante(analisis.creadoEn))
            }
            almacen.bd.insertOrThrow("recomendacion", null, rv)
        }
        return checkNotNull(buscar(usuarioId, id)) { "El análisis recién guardado no se encuentra" }
    }

    override fun buscar(usuarioId: Long, id: Long): AnalisisFinanciero? {
        val filas = almacen.consultar("SELECT $columnas FROM analisis_financiero WHERE id = ? AND usuario_id = ?", id.toString(), usuarioId.toString(), mapa = ::fila)
        return ensamblar(usuarioId, filas).firstOrNull()
    }

    override fun listar(usuarioId: Long, mes: YearMonth, pagina: Int, tamano: Int): Pagina<AnalisisFinanciero> {
        require(pagina >= 0 && tamano >= 1) { "Paginación no válida" }
        val total = almacen.consultar(
            "SELECT COUNT(*) FROM analisis_financiero WHERE usuario_id = ? AND periodo = ?", usuarioId.toString(), Formatos.mes(mes),
        ) { it.getLong(0) }.single()
        // Orden fijo y estable: creado_en e id descendentes. LIMIT/OFFSET son enteros ya validados, no parámetros de texto.
        val filas = almacen.consultar(
            "SELECT $columnas FROM analisis_financiero WHERE usuario_id = ? AND periodo = ? ORDER BY creado_en DESC, id DESC LIMIT $tamano OFFSET ${pagina.toLong() * tamano}",
            usuarioId.toString(), Formatos.mes(mes), mapa = ::fila,
        )
        return Pagina(ensamblar(usuarioId, filas), total, pagina, tamano)
    }

    // ------------------------------------------------------------------------------------------ lectura

    /** Fila ya leída por completo (el cursor se cierra al terminar la consulta); las recomendaciones se unen después. */
    private class FilaAnalisis(val id: Long, val usuarioId: Long, val base: NuevoAnalisis)

    private fun fila(c: Cursor): FilaAnalisis {
        val meses = c.tn(24)?.split(",")?.map { YearMonth.parse(it) }.orEmpty()
        val cuotas = c.d(20)
        val base = NuevoAnalisis(
            periodo = Formatos.leerMes(c.t(2)),
            creadoEn = Formatos.leerInstante(c.t(3)),
            versionModelo = c.t(4),
            huellaModelo = c.t(5),
            periodoCerradoEn = Formatos.leerInstante(c.t(6)),
            saldos = OrigenSaldos(Formatos.leerFecha(c.t(7)), Formatos.leerInstante(c.t(8)), ProcedenciaSaldos.valueOf(c.t(9))),
            flujo = FlujoPeriodo(c.d(10), c.d(11), c.d(12)),
            posicion = PosicionPatrimonial(c.d(14), c.d(15), c.d(16), c.d(17), c.d(18), c.d(19), cuotas),
            referencia = ReferenciaUsada(MetodoGastoReferencia.valueOf(c.t(23)), meses, c.d(21), cuotas, c.d(22)),
            indicadores = IndicadoresGuardados(c.d(25), c.d(26), c.d(27), c.tn(28)?.let { Formatos.leerDecimal(it) }, c.tn(29)?.let { MotivoNoCalculo.valueOf(it) }),
            entradasEvaluadas = EntradaDifusa(c.d(30).toDouble(), c.d(31).toDouble(), c.d(32).toDouble()),
            salud = PuntajeGuardado(c.d(33), c.d(34), NivelSalud.valueOf(c.t(35))),
            riesgo = PuntajeGuardado(c.d(36), c.d(37), NivelRiesgo.valueOf(c.t(38))),
            traza = c.tn(39)?.let { leerTraza(it) },
            recomendaciones = emptyList(),
        )
        return FilaAnalisis(c.getLong(0), c.getLong(1), base)
    }

    private fun leerTraza(texto: String): List<ReglaActivada> = (Json.leer(texto) as List<*>).map {
        val m = it as Map<*, *>
        ReglaActivada(m["bloque"] as String, (m["numero"] as BigDecimal).toInt(), (m["grado"] as BigDecimal).toDouble())
    }

    /** Recomendaciones de los análisis del propietario (acceso indirecto), ordenadas por prioridad. */
    private fun ensamblar(usuarioId: Long, filas: List<FilaAnalisis>): List<AnalisisFinanciero> {
        if (filas.isEmpty()) return emptyList()
        val lugares = filas.joinToString(",") { "?" }
        val recs = almacen.consultar(
            "SELECT r.analisis_id, r.codigo, r.prioridad, r.tipo, r.categoria, r.titulo, r.explicacion, r.evidencia " +
                "FROM recomendacion r JOIN analisis_financiero a ON a.id = r.analisis_id " +
                "WHERE a.usuario_id = ? AND a.id IN ($lugares) ORDER BY r.analisis_id, r.prioridad",
            usuarioId.toString(), *filas.map { it.id.toString() }.toTypedArray(),
        ) { c ->
            c.getLong(0) to Recomendacion(
                codigo = CodigoRecomendacion.valueOf(c.t(1)),
                prioridad = c.getInt(2),
                tipo = TipoRecomendacion.valueOf(c.t(3)),
                categoria = CategoriaRecomendacion.valueOf(c.t(4)),
                titulo = c.t(5),
                explicacion = c.t(6),
                evidencia = (Json.leer(c.t(7)) as Map<*, *>).entries.associate { (k, v) -> k as String to v as String }.toSortedMap(),
            )
        }.groupBy({ it.first }, { it.second })
        return filas.map { AnalisisFinanciero(it.id, it.usuarioId, it.base.copy(recomendaciones = recs[it.id].orEmpty())) }
    }

    private fun dos(v: BigDecimal): String = Formatos.decimal(v.setScale(2, RoundingMode.HALF_UP))

    private fun evaluada(d: Double): BigDecimal = BigDecimal.valueOf(d).setScale(2, RoundingMode.HALF_UP)
}
