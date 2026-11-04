package com.finsana.finanzas.api

import com.finsana.difuso.domain.RangosDifusos
import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.CategoriaRecomendacion
import com.finsana.finanzas.domain.CodigoRecomendacion
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.NivelRiesgo
import com.finsana.finanzas.domain.NivelSalud
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.Recomendacion
import com.finsana.finanzas.domain.TipoRecomendacion
import com.finsana.shared.api.Importe
import com.finsana.shared.domain.UsuarioActual
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

// -------------------------------------------------------------------------------------------- respuesta

data class PuntajeResponse<N : Enum<N>>(
    /** El que se muestra (2 decimales, HALF_UP) y sobre el que se calcula el nivel. */
    @get:Importe val puntaje: BigDecimal,
    /** Precisión original del motor (6 decimales). */
    @get:Importe val puntajeOriginal: BigDecimal,
    val nivel: N,
)

data class ResultadoResponse(val salud: PuntajeResponse<NivelSalud>, val riesgo: PuntajeResponse<NivelRiesgo>)

data class SaldosUsadosResponse(val fechaSaldo: LocalDate, val capturadoEn: Instant, val procedencia: ProcedenciaSaldos)

data class FlujoResponse(
    @get:Importe val ingresosNetos: BigDecimal,
    @get:Importe val gastosConsumo: BigDecimal,
    /** Pagos efectivamente realizados en el periodo. NO son las cuotas previstas. */
    @get:Importe val pagosDeudaReales: BigDecimal,
    @get:Importe val egresosTotales: BigDecimal,
    @get:Importe val excedente: BigDecimal,
)

data class ReferenciaGastoResponse(
    val metodo: MetodoGastoReferencia,
    val mesesUtilizados: List<YearMonth>,
    @get:Importe val gastoEsencialMensual: BigDecimal,
    @get:Importe val cuotasPrevistas: BigDecimal,
    @get:Importe val gastoReferenciaMensual: BigDecimal,
)

data class DatosAnalisisResponse(
    val periodoCerradoEn: Instant,
    val saldos: SaldosUsadosResponse,
    val flujo: FlujoResponse,
    val patrimonio: PosicionResponse,
    val referenciaGasto: ReferenciaGastoResponse,
)

/** Una entrada del FCL: valor original, valor recortado que recibió el motor y si hubo recorte. */
data class IndicadorEntradaResponse(
    /** Nombre interno de la variable en el FCL (se conserva). */
    val variableFcl: String,
    @get:Importe val valorOriginal: BigDecimal,
    @get:Importe val valorEvaluado: BigDecimal,
    val recortado: Boolean,
)

/** Indicador complementario: no alimenta el FCL; puede no ser calculable (valor nulo con su motivo). */
data class IndicadorComplementarioResponse(
    @get:Importe val valor: BigDecimal?,
    val motivo: String?,
    val mensaje: String?,
)

data class IndicadoresResponse(
    val tasaExcedente: IndicadorEntradaResponse,
    val cargaDeuda: IndicadorEntradaResponse,
    val coberturaEmergencia: IndicadorEntradaResponse,
    val deudaActivos: IndicadorComplementarioResponse,
)

/** Explicación POR INDICADORES, derivada de los valores guardados. No es una traza del motor. */
data class ExplicacionIndicadorResponse(
    val variableFcl: String,
    val significado: String,
    @get:Importe val valorOriginal: BigDecimal,
    @get:Importe val valorEvaluado: BigDecimal,
    @get:Importe val universoMinimo: BigDecimal,
    @get:Importe val universoMaximo: BigDecimal,
    val recortado: Boolean,
    val nota: String,
)

data class ReglaActivadaResponse(
    val bloque: String,
    val numero: Int,
    /** Intensidad de activación de la regla, entre 0 y 1. No es una probabilidad. */
    @get:Importe val grado: BigDecimal,
)

/** Traza REAL de inferencia leída de jFuzzyLogic (reglas con grado de soporte > 0). */
data class TrazaInferenciaResponse(val origen: String, val descripcion: String, val reglas: List<ReglaActivadaResponse>)

data class ExplicacionResponse(
    val porIndicadores: List<ExplicacionIndicadorResponse>,
    /** `null` si no se pudo recuperar; nunca se sustituye por una explicación inventada. */
    val trazaInferencia: TrazaInferenciaResponse?,
    val limitaciones: List<String>,
)

data class RecomendacionResponse(
    val codigo: CodigoRecomendacion,
    val prioridad: Int,
    val tipo: TipoRecomendacion,
    val categoria: CategoriaRecomendacion,
    val titulo: String,
    val explicacion: String,
    val evidencia: Map<String, String>,
)

data class AnalisisResponse(
    val id: Long,
    val periodo: YearMonth,
    val creadoEn: Instant,
    /** Identifica la evaluación completa: fórmulas, referencia de gasto, FCL, niveles y recomendaciones. */
    val versionModelo: String,
    /** SHA-256 del archivo FCL: control adicional, no identifica por sí sola toda la evaluación. */
    val huellaModelo: String,
    val resultado: ResultadoResponse,
    val hayAlertas: Boolean,
    val datos: DatosAnalisisResponse,
    val indicadores: IndicadoresResponse,
    val explicacion: ExplicacionResponse,
    val recomendaciones: List<RecomendacionResponse>,
)

/** Fila de la lista de análisis de un periodo. El detalle completo está en `GET /analisis/{id}`. */
data class AnalisisResumenResponse(
    val id: Long,
    val periodo: YearMonth,
    val creadoEn: Instant,
    val versionModelo: String,
    val resultado: ResultadoResponse,
    val hayAlertas: Boolean,
)

data class PaginaAnalisisResponse(
    val elementos: List<AnalisisResumenResponse>,
    val pagina: Int,
    val tamano: Int,
    val total: Long,
    val totalPaginas: Int,
)

// -------------------------------------------------------------------------------------------- mapeos

private val LIMITACIONES = listOf(
    "Es un puntaje educativo calculado con reglas difusas y supuestos de modelado no calibrados con datos reales; no es " +
        "una predicción financiera ni asesoría personalizada.",
    "El riesgo financiero NO es una probabilidad de incumplimiento ni de impago, y el nivel no es una calificación crediticia.",
    "El grado de activación de una regla es la intensidad con la que se activó, no una probabilidad ni un porcentaje de certeza. " +
        "Reglas con distinta evidencia pueden producir el mismo puntaje.",
    "Los puntajes se muestran en una escala de 0 a 100, pero por construcción del modelo no alcanzan los extremos; " +
        "cuando domina una sola regla, el puntaje coincide con el centro de su conjunto de salida.",
    "Los niveles se asignan con cortes fijos del proyecto (decisiones iniciales, no una escala validada) sobre el puntaje mostrado.",
    "Un puntaje bueno no elimina las alertas específicas: las alertas se evalúan sobre los indicadores originales.",
    "Solo considera movimientos del periodo, los saldos y cuotas previstas que declaraste y tu reserva de emergencia marcada. " +
        "No conoce vencimientos ni el estado de tus pagos, ni evalúa tus inversiones.",
)

private val SIGNIFICADO = mapOf(
    "tasa_ahorro" to "Tasa de excedente: excedente / ingresos netos x 100 (flujo de caja del periodo, no ahorro contable ni saldo bancario).",
    "deuda_ingreso" to "Carga comprometida de deuda: cuotas previstas / ingresos netos x 100 (no los pagos reales del mes).",
    "meses_emergencia" to "Cobertura de emergencia: reserva de emergencia / gasto de referencia mensual, en meses.",
)

private fun BigDecimal.cadena(): BigDecimal = if (scale() < 2) setScale(2) else this

private fun entrada(variable: String, original: BigDecimal, evaluado: Double) = IndicadorEntradaResponse(
    variableFcl = variable,
    valorOriginal = original,
    valorEvaluado = BigDecimal.valueOf(evaluado).setScale(2, RoundingMode.HALF_UP),
    recortado = original.compareTo(BigDecimal.valueOf(evaluado).setScale(2, RoundingMode.HALF_UP)) != 0,
)

private fun explicacion(
    variable: String,
    i: IndicadorEntradaResponse,
    universo: ClosedFloatingPointRange<Double>,
) = ExplicacionIndicadorResponse(
    variableFcl = variable,
    significado = SIGNIFICADO.getValue(variable),
    valorOriginal = i.valorOriginal,
    valorEvaluado = i.valorEvaluado,
    universoMinimo = BigDecimal.valueOf(universo.start).setScale(2),
    universoMaximo = BigDecimal.valueOf(universo.endInclusive).setScale(2),
    recortado = i.recortado,
    nota = if (i.recortado) {
        "El valor original queda fuera del universo [${universo.start.toInt()}, ${universo.endInclusive.toInt()}] del modelo; " +
            "el motor lo evaluó como el valor límite. El original se conserva."
    } else {
        "El valor está dentro del universo del modelo y se evaluó sin recorte."
    },
)

private fun Recomendacion.aRespuesta() = RecomendacionResponse(codigo, prioridad, tipo, categoria, titulo, explicacion, evidencia)

internal fun AnalisisFinanciero.aRespuesta(): AnalisisResponse {
    val c = contenido
    val tasa = entrada("tasa_ahorro", c.indicadores.tasaExcedente, c.entradasEvaluadas.tasaExcedente)
    val carga = entrada("deuda_ingreso", c.indicadores.cargaDeuda, c.entradasEvaluadas.cargaDeuda)
    val cobertura = entrada("meses_emergencia", c.indicadores.coberturaEmergencia, c.entradasEvaluadas.coberturaEmergencia)
    return AnalisisResponse(
        id = id,
        periodo = c.periodo,
        creadoEn = c.creadoEn,
        versionModelo = c.versionModelo,
        huellaModelo = c.huellaModelo,
        resultado = c.resultado(),
        hayAlertas = c.recomendaciones.any { it.tipo == TipoRecomendacion.ALERTA },
        datos = DatosAnalisisResponse(
            periodoCerradoEn = c.periodoCerradoEn,
            saldos = SaldosUsadosResponse(c.saldos.fechaSaldo, c.saldos.capturadoEn, c.saldos.procedencia),
            flujo = FlujoResponse(c.flujo.ingresosNetos, c.flujo.gastosConsumo, c.flujo.pagosDeudaReales, c.flujo.egresosTotales, c.flujo.excedente),
            patrimonio = c.posicion.aRespuesta(),
            referenciaGasto = ReferenciaGastoResponse(
                c.referencia.metodo, c.referencia.mesesUtilizados, c.referencia.gastoEsencialMensual,
                c.referencia.cuotasPrevistas, c.referencia.gastoReferenciaMensual,
            ),
        ),
        indicadores = IndicadoresResponse(
            tasaExcedente = tasa,
            cargaDeuda = carga,
            coberturaEmergencia = cobertura,
            deudaActivos = IndicadorComplementarioResponse(
                valor = c.indicadores.deudaActivos,
                motivo = c.indicadores.deudaActivosMotivo?.name,
                mensaje = c.indicadores.deudaActivosMotivo?.mensaje,
            ),
        ),
        explicacion = ExplicacionResponse(
            porIndicadores = listOf(
                explicacion("tasa_ahorro", tasa, RangosDifusos.TASA_EXCEDENTE),
                explicacion("deuda_ingreso", carga, RangosDifusos.CARGA_DEUDA),
                explicacion("meses_emergencia", cobertura, RangosDifusos.COBERTURA_EMERGENCIA),
            ),
            trazaInferencia = c.traza?.let { reglas ->
                TrazaInferenciaResponse(
                    origen = "jFuzzyLogic",
                    descripcion = "Reglas del archivo finsana.fcl con grado de soporte mayor que cero en esta evaluación " +
                        "(bloque 'salud' o 'riesgo' y número de regla). El grado es intensidad de activación, no probabilidad.",
                    reglas = reglas.map { ReglaActivadaResponse(it.bloque, it.numero, BigDecimal.valueOf(it.grado).setScale(6, RoundingMode.HALF_UP)) },
                )
            },
            limitaciones = LIMITACIONES,
        ),
        recomendaciones = c.recomendaciones.map { it.aRespuesta() },
    )
}

private fun com.finsana.finanzas.domain.NuevoAnalisis.resultado() = ResultadoResponse(
    salud = PuntajeResponse(salud.puntaje, salud.puntajeOriginal, salud.nivel),
    riesgo = PuntajeResponse(riesgo.puntaje, riesgo.puntajeOriginal, riesgo.nivel),
)

internal fun AnalisisFinanciero.aResumen() = AnalisisResumenResponse(
    id = id,
    periodo = contenido.periodo,
    creadoEn = contenido.creadoEn,
    versionModelo = contenido.versionModelo,
    resultado = contenido.resultado(),
    hayAlertas = contenido.recomendaciones.any { it.tipo == TipoRecomendacion.ALERTA },
)

// -------------------------------------------------------------------------------------------- controladores

/**
 * Análisis de un periodo. `POST` no recibe cuerpo: el propietario sale de `UsuarioActual` y el periodo, de la ruta.
 * No existe ninguna operación para modificar o borrar un análisis; un nuevo cálculo crea otro con su propio id.
 */
@RestController
@RequestMapping("/api/v1/periodos/{mes}/analisis")
class AnalisisPeriodoController(private val servicio: AnalisisService, private val usuarioActual: UsuarioActual) {

    @PostMapping
    fun calcular(@PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth): ResponseEntity<AnalisisResponse> {
        val analisis = servicio.calcular(usuarioActual.id(), mes)
        val ubicacion = ServletUriComponentsBuilder.fromCurrentContextPath().path("/api/v1/analisis/{id}").buildAndExpand(analisis.id).toUri()
        return ResponseEntity.created(ubicacion).body(analisis.aRespuesta())
    }

    /** Orden fijo y estable: `creadoEn` descendente y luego `id` descendente. */
    @GetMapping
    fun listar(
        @PathVariable("mes") @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth,
        @RequestParam("pagina", defaultValue = "0") @Min(value = 0, message = "debe ser 0 o mayor") pagina: Int,
        @RequestParam("tamano", defaultValue = "20")
        @Min(value = 1, message = "debe ser al menos 1")
        @Max(value = 100, message = "no puede exceder 100")
        tamano: Int,
    ): PaginaAnalisisResponse {
        val resultado = servicio.listar(usuarioActual.id(), mes, pagina, tamano)
        return PaginaAnalisisResponse(
            elementos = resultado.elementos.map { it.aResumen() },
            pagina = pagina,
            tamano = tamano,
            total = resultado.total,
            totalPaginas = ((resultado.total + tamano - 1) / tamano).toInt(),
        )
    }
}

@RestController
@RequestMapping("/api/v1/analisis")
class AnalisisController(private val servicio: AnalisisService, private val usuarioActual: UsuarioActual) {

    @GetMapping("/{id}")
    fun obtener(@PathVariable("id") id: Long): AnalisisResponse = servicio.obtener(usuarioActual.id(), id).aRespuesta()
}
