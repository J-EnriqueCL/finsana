package com.finsana.finanzas.api

import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FuenteReferencia
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.ReferenciaGasto
import com.finsana.finanzas.domain.RequisitosAnalisis
import com.finsana.finanzas.domain.RequisitosAnalisisService
import com.finsana.finanzas.domain.RevisionGastoBasico
import com.finsana.finanzas.domain.SuficienciaPeriodo
import com.finsana.shared.api.Importe
import com.finsana.shared.domain.UsuarioActual
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Movimientos del mes que ya existen (totales calculados desde ellos). Su existencia no prueba que el mes esté completo. */
data class MovimientosRequisitosResponse(
    val cantidad: Long,
    @get:Importe val ingresosNetos: BigDecimal,
    @get:Importe val gastosConsumo: BigDecimal,
    @get:Importe val pagosDeudaReales: BigDecimal,
    @get:Importe val egresosTotales: BigDecimal,
    @get:Importe val excedente: BigDecimal,
)

data class MesHistorialResponse(val mes: YearMonth, val estado: EstadoPeriodo?)

data class HistorialRequisitosResponse(
    val meses: List<MesHistorialResponse>,
    val todosCerrados: Boolean,
    @get:Importe val promedioEsencial: BigDecimal?,
)

data class GastoBasicoCategoriaResponse(
    val categoria: CategoriaMovimiento,
    val revision: RevisionGastoBasico,
    @get:Importe val total: BigDecimal,
    val cantidad: Long,
)

data class GastosBasicosDelMesResponse(@get:Importe val total: BigDecimal, val porCategoria: List<GastoBasicoCategoriaResponse>)

/**
 * La referencia que usaría el análisis. `fuente` siempre está; el resto es `null` mientras no haya saldos declarados
 * (sin saldos no hay cuotas previstas) o si no hay de dónde sacar el gasto esencial (`motivo`).
 */
data class ReferenciaRequisitosResponse(
    val fuente: FuenteReferencia,
    val disponible: Boolean,
    val metodo: MetodoGastoReferencia?,
    val mesesUtilizados: List<YearMonth>,
    @get:Importe val gastoEsencialMensual: BigDecimal?,
    @get:Importe val cuotasPrevistas: BigDecimal?,
    @get:Importe val gastoReferenciaMensual: BigDecimal?,
    val motivo: String?,
    val mensaje: String?,
)

data class RequisitosAnalisisResponse(
    val mes: YearMonth,
    val mesTerminado: Boolean,
    val estado: EstadoPeriodo,
    val cerradoEn: Instant?,
    val fechaSaldoEsperada: LocalDate,
    val movimientos: MovimientosRequisitosResponse,
    val saldos: SaldoPeriodoResponse?,
    val suficiencia: SuficienciaResponse,
    val historial: HistorialRequisitosResponse,
    val gastosBasicosDelMes: GastosBasicosDelMesResponse,
    val referencia: ReferenciaRequisitosResponse,
    val puedeAnalizar: Boolean,
    val motivos: List<MotivoResponse>,
    val listoParaCerrar: Boolean,
)

internal fun RequisitosAnalisis.aRespuesta() = RequisitosAnalisisResponse(
    mes = mes,
    mesTerminado = mesTerminado,
    estado = estado,
    cerradoEn = cerradoEn,
    fechaSaldoEsperada = fechaSaldoEsperada,
    movimientos = MovimientosRequisitosResponse(
        cantidadMovimientos, flujo.ingresosNetos, flujo.gastosConsumo, flujo.pagosDeudaReales, flujo.egresosTotales, flujo.excedente,
    ),
    saldos = saldo?.aRespuesta(),
    suficiencia = when (val s = suficiencia) {
        is SuficienciaPeriodo.Suficiente -> SuficienciaResponse(true, emptyList())
        is SuficienciaPeriodo.Insuficiente -> SuficienciaResponse(false, s.motivos.map { MotivoResponse(it.name, it.mensaje) })
    },
    historial = HistorialRequisitosResponse(
        historial.meses.map { MesHistorialResponse(it.mes, it.estado) }, historial.todosCerrados, historial.promedioEsencial,
    ),
    gastosBasicosDelMes = GastosBasicosDelMesResponse(
        gastosBasicosDelMes.total,
        gastosBasicosDelMes.porCategoria.map { GastoBasicoCategoriaResponse(it.categoria, it.revision, it.total, it.cantidad) },
    ),
    referencia = when (val r = referencia) {
        is ReferenciaGasto.Disponible -> ReferenciaRequisitosResponse(
            fuenteReferencia, true, r.metodo, r.mesesUtilizados, r.gastoEsencialMensual, r.cuotasPrevistas, r.gastoReferenciaMensual, null, null,
        )
        is ReferenciaGasto.NoDisponible -> ReferenciaRequisitosResponse(
            fuenteReferencia, false, null, emptyList(), null, null, null, r.motivo.name, r.motivo.mensaje,
        )
        null -> ReferenciaRequisitosResponse(fuenteReferencia, false, null, emptyList(), null, null, null, null, null)
    },
    puedeAnalizar = puedeAnalizar,
    motivos = motivos.map { MotivoResponse(it.codigo, it.mensaje) },
    listoParaCerrar = listoParaCerrar,
)

/**
 * Qué falta para analizar un mes. Solo lectura: consultar no guarda, no cierra, no reabre ni genera análisis. El propietario sale
 * de `UsuarioActual`, como en el resto de la API.
 */
@RestController
@RequestMapping("/api/v1/periodos")
class RequisitosAnalisisController(private val servicio: RequisitosAnalisisService, private val usuarioActual: UsuarioActual) {

    @GetMapping("/{mes}/requisitos-analisis")
    fun consultar(@PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth): RequisitosAnalisisResponse =
        servicio.consultar(usuarioActual.id(), mes).aRespuesta()
}
