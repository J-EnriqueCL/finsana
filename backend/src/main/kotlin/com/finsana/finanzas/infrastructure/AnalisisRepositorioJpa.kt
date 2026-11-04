package com.finsana.finanzas.infrastructure

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.ReglaActivada
import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisRepositorio
import com.finsana.finanzas.domain.FlujoPeriodo
import com.finsana.finanzas.domain.IndicadoresGuardados
import com.finsana.finanzas.domain.NuevoAnalisis
import com.finsana.finanzas.domain.OrigenSaldos
import com.finsana.finanzas.domain.Pagina
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PuntajeGuardado
import com.finsana.finanzas.domain.Recomendacion
import com.finsana.finanzas.domain.ReferenciaUsada
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

interface AnalisisJpaRepository : JpaRepository<AnalisisEntity, Long> {
    fun findByIdAndUsuarioId(id: Long, usuarioId: Long): AnalisisEntity?

    fun findByUsuarioIdAndPeriodo(usuarioId: Long, periodo: LocalDate, pageable: Pageable): Page<AnalisisEntity>
}

interface RecomendacionJpaRepository : JpaRepository<RecomendacionEntity, Long> {

    /** Acceso indirecto: el propietario se resuelve a través del análisis. Nunca se consulta por `analisis_id` a secas. */
    @Query(
        "select r from RecomendacionEntity r, AnalisisEntity a " +
            "where r.analisisId = a.id and a.usuarioId = :usuarioId and a.id in :analisisIds " +
            "order by r.analisisId, r.prioridad",
    )
    fun deAnalisisDelUsuario(
        @Param("usuarioId") usuarioId: Long,
        @Param("analisisIds") analisisIds: Collection<Long>,
    ): List<RecomendacionEntity>
}

@Repository
class AnalisisRepositorioJpa(
    private val analisis: AnalisisJpaRepository,
    private val recomendaciones: RecomendacionJpaRepository,
) : AnalisisRepositorio {

    override fun guardar(usuarioId: Long, analisis: NuevoAnalisis): AnalisisFinanciero {
        val entidad = analisis.aEntidad(usuarioId)
        val guardada = this.analisis.saveAndFlush(entidad)
        // Se insertan TODAS las recomendaciones dentro de la transacción del llamador: si una falla, se revierte también el análisis.
        val recs = analisis.recomendaciones.map { it.aEntidad(guardada.id!!, analisis.creadoEn) }
        recomendaciones.saveAllAndFlush(recs)
        return AnalisisFinanciero(guardada.id!!, usuarioId, analisis)
    }

    override fun buscar(usuarioId: Long, id: Long): AnalisisFinanciero? {
        val entidad = analisis.findByIdAndUsuarioId(id, usuarioId) ?: return null
        return ensamblar(usuarioId, listOf(entidad)).single()
    }

    override fun listar(usuarioId: Long, mes: YearMonth, pagina: Int, tamano: Int): Pagina<AnalisisFinanciero> {
        // Orden fijo y estable: creadoEn e id descendentes.
        val orden = Sort.by(Sort.Order.desc("creadoEn"), Sort.Order.desc("id"))
        val resultado = analisis.findByUsuarioIdAndPeriodo(usuarioId, mes.atDay(1), PageRequest.of(pagina, tamano, orden))
        return Pagina(ensamblar(usuarioId, resultado.content), resultado.totalElements, pagina, tamano)
    }

    private fun ensamblar(usuarioId: Long, entidades: List<AnalisisEntity>): List<AnalisisFinanciero> {
        if (entidades.isEmpty()) return emptyList()
        val recs = recomendaciones.deAnalisisDelUsuario(usuarioId, entidades.map { it.id!! }).groupBy { it.analisisId }
        return entidades.map { AnalisisFinanciero(it.id!!, it.usuarioId, it.aDominio(recs[it.id!!].orEmpty().map { r -> r.aDominio() })) }
    }

    // ------------------------------------------------------------------------------------------ mapeos

    private fun NuevoAnalisis.aEntidad(usuarioId: Long): AnalisisEntity = AnalisisEntity().also { e ->
        e.usuarioId = usuarioId
        e.periodo = periodo.atDay(1)
        e.creadoEn = creadoEn
        e.versionModelo = versionModelo
        e.huellaModelo = huellaModelo
        e.periodoCerradoEn = periodoCerradoEn
        e.fechaSaldo = saldos.fechaSaldo
        e.saldoCapturadoEn = saldos.capturadoEn
        e.saldoProcedencia = saldos.procedencia
        e.ingresosNetos = flujo.ingresosNetos.dosDecimales()
        e.gastosConsumo = flujo.gastosConsumo.dosDecimales()
        e.pagosDeudaReales = flujo.pagosDeudaReales.dosDecimales()
        e.egresosTotales = flujo.egresosTotales.dosDecimales()
        e.excedente = flujo.excedente.dosDecimales()
        e.activosTotales = posicion.activosTotales.dosDecimales()
        e.activosLiquidos = posicion.activosLiquidos.dosDecimales()
        e.inversiones = posicion.inversiones.dosDecimales()
        e.reservaEmergencia = posicion.reservaEmergencia.dosDecimales()
        e.saldoDeudas = posicion.saldoDeudas.dosDecimales()
        e.pasivosRegistrados = posicion.pasivosRegistrados.dosDecimales()
        e.pasivosTotales = posicion.pasivosTotales.dosDecimales()
        e.patrimonio = posicion.patrimonio.dosDecimales()
        e.cuotasPrevistas = posicion.cuotasPrevistas.dosDecimales()
        e.gastoEsencialMensual = referencia.gastoEsencialMensual.dosDecimales()
        e.gastoReferenciaMensual = referencia.gastoReferenciaMensual.dosDecimales()
        e.metodoGastoReferencia = referencia.metodo
        e.mesesHistorial = referencia.mesesUtilizados.takeIf { it.isNotEmpty() }?.joinToString(",")
        e.tasaExcedente = indicadores.tasaExcedente.dosDecimales()
        e.cargaDeuda = indicadores.cargaDeuda.dosDecimales()
        e.coberturaEmergencia = indicadores.coberturaEmergencia.dosDecimales()
        e.deudaActivos = indicadores.deudaActivos?.dosDecimales()
        e.deudaActivosMotivo = indicadores.deudaActivosMotivo
        e.tasaExcedenteEvaluada = BigDecimal.valueOf(entradasEvaluadas.tasaExcedente).dosDecimales()
        e.cargaDeudaEvaluada = BigDecimal.valueOf(entradasEvaluadas.cargaDeuda).dosDecimales()
        e.coberturaEmergenciaEvaluada = BigDecimal.valueOf(entradasEvaluadas.coberturaEmergencia).dosDecimales()
        e.saludPuntaje = salud.puntaje
        e.saludPuntajeOriginal = salud.puntajeOriginal
        e.saludNivel = salud.nivel
        e.riesgoPuntaje = riesgo.puntaje
        e.riesgoPuntajeOriginal = riesgo.puntajeOriginal
        e.riesgoNivel = riesgo.nivel
        e.trazaInferencia = traza?.map { mapOf("bloque" to it.bloque, "numero" to it.numero, "grado" to it.grado) }
    }

    private fun AnalisisEntity.aDominio(recs: List<Recomendacion>): NuevoAnalisis {
        val flujo = FlujoPeriodo(ingresosNetos, gastosConsumo, pagosDeudaReales)
        val meses = mesesHistorial?.split(",")?.map { YearMonth.parse(it) }.orEmpty()
        return NuevoAnalisis(
            periodo = YearMonth.from(periodo),
            creadoEn = creadoEn,
            versionModelo = versionModelo,
            huellaModelo = huellaModelo,
            periodoCerradoEn = periodoCerradoEn,
            saldos = OrigenSaldos(fechaSaldo, saldoCapturadoEn, saldoProcedencia),
            flujo = flujo,
            posicion = PosicionPatrimonial(activosTotales, activosLiquidos, inversiones, reservaEmergencia, saldoDeudas, pasivosRegistrados, cuotasPrevistas),
            referencia = ReferenciaUsada(metodoGastoReferencia, meses, gastoEsencialMensual, cuotasPrevistas, gastoReferenciaMensual),
            indicadores = IndicadoresGuardados(tasaExcedente, cargaDeuda, coberturaEmergencia, deudaActivos, deudaActivosMotivo),
            entradasEvaluadas = EntradaDifusa(
                tasaExcedenteEvaluada.toDouble(), cargaDeudaEvaluada.toDouble(), coberturaEmergenciaEvaluada.toDouble(),
            ),
            salud = PuntajeGuardado(saludPuntaje, saludPuntajeOriginal, saludNivel),
            riesgo = PuntajeGuardado(riesgoPuntaje, riesgoPuntajeOriginal, riesgoNivel),
            traza = trazaInferencia?.map {
                ReglaActivada(it["bloque"] as String, (it["numero"] as Number).toInt(), (it["grado"] as Number).toDouble())
            },
            recomendaciones = recs,
        )
    }

    private fun Recomendacion.aEntidad(analisisId: Long, creadoEn: java.time.Instant) = RecomendacionEntity().also { e ->
        e.analisisId = analisisId
        e.codigo = codigo
        e.tipo = tipo
        e.categoria = categoria
        e.prioridad = prioridad.toShort()
        e.titulo = titulo
        e.explicacion = explicacion
        e.creadoEn = creadoEn
        e.evidencia = evidencia
    }

    private fun RecomendacionEntity.aDominio() =
        Recomendacion(codigo, prioridad.toInt(), tipo, categoria, titulo, explicacion, evidencia.toSortedMap())

    private fun BigDecimal.dosDecimales(): BigDecimal = setScale(2, java.math.RoundingMode.HALF_UP)
}
