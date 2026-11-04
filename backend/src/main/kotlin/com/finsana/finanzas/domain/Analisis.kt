package com.finsana.finanzas.domain

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.ReglaActivada
import java.math.BigDecimal
import java.time.Instant
import java.time.YearMonth

enum class TipoRecomendacion { ALERTA, ACCION, INFORMATIVA }

enum class CategoriaRecomendacion {
    FLUJO_DE_CAJA, REDUCIR_DEUDA, FONDO_EMERGENCIA, MEJORAR_EXCEDENTE, REVISAR_OBJETIVOS, MANTENER_PLAN,
    CALIDAD_DE_DATOS, PATRIMONIO,
}

/** Códigos estables de las recomendaciones. Cada uno corresponde a una regla de negocio EXPLÍCITA (no del FCL). */
enum class CodigoRecomendacion {
    EXCEDENTE_NEGATIVO, CARGA_DEUDA_ELEVADA, COBERTURA_INSUFICIENTE, EXCEDENTE_BAJO, PATRIMONIO_NEGATIVO,
    REFERENCIA_ESTIMADA, REVISAR_OBJETIVOS, MANTENER_PLAN,
}

/**
 * Recomendación educativa y general, determinista y trazable.
 *
 * @property evidencia los datos y condiciones concretos que la justifican (valores como cadenas decimales).
 */
data class Recomendacion(
    val codigo: CodigoRecomendacion,
    val prioridad: Int,
    val tipo: TipoRecomendacion,
    val categoria: CategoriaRecomendacion,
    val titulo: String,
    val explicacion: String,
    val evidencia: Map<String, String>,
)

/** De dónde salieron los saldos del análisis. */
data class OrigenSaldos(val fechaSaldo: java.time.LocalDate, val capturadoEn: Instant, val procedencia: ProcedenciaSaldos)

/** Gasto de referencia tal como se usó, con sus componentes, método y meses. */
data class ReferenciaUsada(
    val metodo: MetodoGastoReferencia,
    val mesesUtilizados: List<YearMonth>,
    val gastoEsencialMensual: BigDecimal,
    val cuotasPrevistas: BigDecimal,
    val gastoReferenciaMensual: BigDecimal,
)

/** Indicadores originales (sin recortar). Los tres primeros alimentan el FCL; `deudaActivos` es complementario. */
data class IndicadoresGuardados(
    val tasaExcedente: BigDecimal,
    val cargaDeuda: BigDecimal,
    val coberturaEmergencia: BigDecimal,
    val deudaActivos: BigDecimal?,
    val deudaActivosMotivo: MotivoNoCalculo?,
)

data class PuntajeGuardado<N : Enum<N>>(
    /** El que se muestra (2 decimales, HALF_UP) y sobre el que se calcula el nivel. */
    val puntaje: BigDecimal,
    /** Precisión original del motor (6 decimales). */
    val puntajeOriginal: BigDecimal,
    val nivel: N,
)

/** Todo lo que se persiste de un análisis, antes de tener identificador. */
data class NuevoAnalisis(
    val periodo: YearMonth,
    val creadoEn: Instant,
    val versionModelo: String,
    val huellaModelo: String,
    val periodoCerradoEn: Instant,
    val saldos: OrigenSaldos,
    val flujo: FlujoPeriodo,
    val posicion: PosicionPatrimonial,
    val referencia: ReferenciaUsada,
    val indicadores: IndicadoresGuardados,
    /** Lo que realmente recibió el FCL (recortado al universo de cada entrada). */
    val entradasEvaluadas: EntradaDifusa,
    val salud: PuntajeGuardado<NivelSalud>,
    val riesgo: PuntajeGuardado<NivelRiesgo>,
    /** Traza real de reglas activadas; `null` si no pudo recuperarse (nunca se inventa). */
    val traza: List<ReglaActivada>?,
    val recomendaciones: List<Recomendacion>,
)

/** Un análisis persistido. Es una fotografía inmutable: no existe operación para modificarlo. */
data class AnalisisFinanciero(val id: Long, val usuarioId: Long, val contenido: NuevoAnalisis)

/** Datos con los que se generan las recomendaciones. */
data class EntradasRecomendacion(
    val flujo: FlujoPeriodo,
    val posicion: PosicionPatrimonial,
    val referencia: ReferenciaUsada,
    val indicadores: IndicadoresGuardados,
    val nivelSalud: NivelSalud,
    val nivelRiesgo: NivelRiesgo,
)

/** Puerto de generación de recomendaciones. Reglas de negocio explícitas; no es un motor difuso. */
interface GeneradorRecomendaciones {
    fun generar(entradas: EntradasRecomendacion): List<Recomendacion>
}

interface AnalisisRepositorio {
    /** Persiste el análisis y TODAS sus recomendaciones; debe ejecutarse dentro de la transacción del llamador. */
    fun guardar(usuarioId: Long, analisis: NuevoAnalisis): AnalisisFinanciero

    /** `null` si no existe o es de otro usuario. */
    fun buscar(usuarioId: Long, id: Long): AnalisisFinanciero?

    /** Orden estable: `creadoEn` descendente y luego `id` descendente. `pagina` empieza en 0. */
    fun listar(usuarioId: Long, mes: YearMonth, pagina: Int, tamano: Int): Pagina<AnalisisFinanciero>
}
