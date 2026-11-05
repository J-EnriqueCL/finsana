package com.finsana.finanzas.api

import com.finsana.finanzas.domain.Calculo
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.ConsultaPeriodo
import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.ResumenPeriodo
import com.finsana.finanzas.domain.ResumenPeriodoService
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.SuficienciaPeriodo
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.shared.api.Importe
import com.finsana.shared.domain.UsuarioActual
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotNull
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Importes de una posición patrimonial. `reservaEmergencia` está dentro de `activosLiquidos` y de `activosTotales`. */
data class PosicionResponse(
    @get:Importe val activosTotales: BigDecimal,
    @get:Importe val activosLiquidos: BigDecimal,
    @get:Importe val inversiones: BigDecimal,
    @get:Importe val reservaEmergencia: BigDecimal,
    @get:Importe val saldoDeudas: BigDecimal,
    @get:Importe val pasivosRegistrados: BigDecimal,
    @get:Importe val pasivosTotales: BigDecimal,
    @get:Importe val patrimonio: BigDecimal,
    @get:Importe val cuotasPrevistas: BigDecimal,
)

data class SaldoPeriodoResponse(
    val fechaSaldo: LocalDate,
    val capturadoEn: Instant,
    val procedencia: ProcedenciaSaldos,
    val requiereReconfirmacion: Boolean,
    @get:Importe val gastoEsencialEstimado: BigDecimal?,
    val posicion: PosicionResponse,
)

data class MotivoResponse(val codigo: String, val mensaje: String)

data class SuficienciaResponse(val suficiente: Boolean, val motivos: List<MotivoResponse>)

data class PeriodoResponse(
    val mes: YearMonth,
    val estado: EstadoPeriodo,
    val cerradoEn: Instant?,
    val saldos: SaldoPeriodoResponse?,
    val suficiencia: SuficienciaResponse,
)

/** Saldos ACTUALES ofrecidos como ayuda de captura. No se guardan ni son históricos de ningún periodo. */
data class SaldosSugeridosResponse(
    val mes: YearMonth,
    val origen: String,
    val fechaConsulta: LocalDate,
    val actualizadoMasAntiguo: Instant?,
    val posicion: PosicionResponse,
)

data class IndicadorResponse(
    @get:Importe val valor: BigDecimal?,
    val motivo: String?,
    val mensaje: String?,
)

data class CategoriaTotalResponse(
    val categoria: CategoriaMovimiento,
    val tipo: TipoMovimiento,
    val esencial: Boolean,
    @get:Importe val total: BigDecimal,
)

/** Resumen del periodo COMPLETO (sin filtros), calculado al consultar desde los movimientos. */
data class ResumenPeriodoResponse(
    val mes: YearMonth,
    val estado: EstadoPeriodo,
    val parcial: Boolean,
    @get:Importe val ingresosNetos: BigDecimal,
    @get:Importe val gastosConsumo: BigDecimal,
    @get:Importe val pagosDeudaReales: BigDecimal,
    @get:Importe val egresosTotales: BigDecimal,
    @get:Importe val excedente: BigDecimal,
    val tasaExcedente: IndicadorResponse,
    val porCategoria: List<CategoriaTotalResponse>,
    val cantidadMovimientos: Long,
)

/** Saldos que el usuario declara o confirma para un periodo. No hay campo de propietario. */
data class SaldosRequest(
    @field:NotNull(message = "es obligatoria")
    val fechaSaldo: LocalDate?,
    @field:NotNull(message = "es obligatoria")
    val procedencia: ProcedenciaSaldos?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val activosTotales: BigDecimal?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val activosLiquidos: BigDecimal?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val inversiones: BigDecimal?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val reservaEmergencia: BigDecimal?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val saldoDeudas: BigDecimal?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val pasivosRegistrados: BigDecimal?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val cuotasPrevistas: BigDecimal?,
    @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val gastoEsencialEstimado: BigDecimal? = null,
) {
    fun aDeclaracion() = DeclaracionSaldos(
        fechaSaldo = fechaSaldo!!,
        procedencia = procedencia!!,
        posicion = PosicionPatrimonial(
            activosTotales = activosTotales!!,
            activosLiquidos = activosLiquidos!!,
            inversiones = inversiones!!,
            reservaEmergencia = reservaEmergencia!!,
            saldoDeudas = saldoDeudas!!,
            pasivosRegistrados = pasivosRegistrados!!,
            cuotasPrevistas = cuotasPrevistas!!,
        ),
        gastoEsencialEstimado = gastoEsencialEstimado,
    )
}

internal fun PosicionPatrimonial.aRespuesta() = PosicionResponse(
    activosTotales, activosLiquidos, inversiones, reservaEmergencia, saldoDeudas, pasivosRegistrados,
    pasivosTotales, patrimonio, cuotasPrevistas,
)

internal fun SaldoPeriodo.aRespuesta() = SaldoPeriodoResponse(
    fechaSaldo, capturadoEn, procedencia, requiereReconfirmacion, gastoEsencialEstimado, posicion.aRespuesta(),
)

internal fun ConsultaPeriodo.aRespuesta() = PeriodoResponse(
    mes = mes,
    estado = estado,
    cerradoEn = cerradoEn,
    saldos = saldo?.aRespuesta(),
    suficiencia = when (val s = suficiencia) {
        is SuficienciaPeriodo.Suficiente ->
            SuficienciaResponse(true, emptyList())
        is SuficienciaPeriodo.Insuficiente ->
            SuficienciaResponse(false, s.motivos.map {
                MotivoResponse(it.name, it.mensaje)
            })
    },
)

internal fun Calculo.aRespuesta() = when (this) {
    is Calculo.Valor -> IndicadorResponse(valor, null, null)
    is Calculo.NoCalculable -> IndicadorResponse(null, motivo.name, motivo.mensaje)
}

internal fun ResumenPeriodo.aRespuesta(tasaExcedente: Calculo) = ResumenPeriodoResponse(
    mes = mes,
    estado = estado,
    parcial = parcial,
    ingresosNetos = flujo.ingresosNetos,
    gastosConsumo = flujo.gastosConsumo,
    pagosDeudaReales = flujo.pagosDeudaReales,
    egresosTotales = flujo.egresosTotales,
    excedente = flujo.excedente,
    tasaExcedente = tasaExcedente.aRespuesta(),
    porCategoria = porCategoria.entries
        .sortedBy { it.key.ordinal }
        .map { CategoriaTotalResponse(it.key, it.key.tipo, it.key.esencial, it.value) },
    cantidadMovimientos = cantidadMovimientos,
)

@RestController
@RequestMapping("/api/v1/periodos")
class PeriodoController(
    private val periodos: PeriodoService,
    private val resumenes: ResumenPeriodoService,
    private val indicadores: IndicadorFinancieroService,
    private val usuarioActual: UsuarioActual,
    private val reloj: Clock,
) {

    @GetMapping("/{mes}")
    fun consultar(@PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth): PeriodoResponse =
        periodos.consultar(usuarioActual.id(), mes).aRespuesta()

    /** Resumen del mes completo. El resumen de una búsqueda filtrada va en `GET /movimientos`. */
    @GetMapping("/{mes}/resumen")
    fun resumen(@PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth): ResumenPeriodoResponse {
        val resumen = resumenes.resumen(usuarioActual.id(), mes)
        return resumen.aRespuesta(indicadores.tasaExcedente(resumen.flujo))
    }

    @PostMapping("/{mes}/cerrar")
    fun cerrar(@PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth): PeriodoResponse {
        val usuario = usuarioActual.id()
        periodos.cerrar(usuario, mes)
        return periodos.consultar(usuario, mes).aRespuesta()
    }

    @PostMapping("/{mes}/reabrir")
    fun reabrir(@PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth): PeriodoResponse {
        val usuario = usuarioActual.id()
        periodos.reabrir(usuario, mes)
        return periodos.consultar(usuario, mes).aRespuesta()
    }

    /** Ayuda de captura: saldos de HOY, sin guardar nada. */
    @GetMapping("/{mes}/saldos/sugeridos")
    fun sugeridos(@PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth): SaldosSugeridosResponse {
        val actual = periodos.ofrecerSaldosActuales(usuarioActual.id())
        return SaldosSugeridosResponse(mes, "ACTUAL", LocalDate.now(reloj), actual.actualizadoMasAntiguo, actual.posicion.aRespuesta())
    }

    /** Declara o reconfirma los saldos del periodo (idempotente). */
    @PutMapping("/{mes}/saldos")
    fun declarar(
        @PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth,
        @Valid @RequestBody solicitud: SaldosRequest,
    ): SaldoPeriodoResponse = periodos.declararSaldos(usuarioActual.id(), mes, solicitud.aDeclaracion()).aRespuesta()
}
