package com.finsana.difuso.domain

/**
 * Universos de discurso de las entradas del FCL. Deben coincidir con `fuzzy/finsana.fcl`.
 *
 * El FCL conserva sus nombres originales; este es el significado real de cada entrada:
 * `tasa_ahorro` = tasa de excedente, `deuda_ingreso` = carga comprometida de deuda y
 * `meses_emergencia` = cobertura de emergencia.
 */
object RangosDifusos {
    val TASA_EXCEDENTE: ClosedFloatingPointRange<Double> = 0.0..50.0
    val CARGA_DEUDA: ClosedFloatingPointRange<Double> = 0.0..100.0
    val COBERTURA_EMERGENCIA: ClosedFloatingPointRange<Double> = 0.0..12.0
    val SALIDA: ClosedFloatingPointRange<Double> = 0.0..100.0
}

/**
 * Entradas del motor difuso. Valores finitos; pueden estar fuera de rango (se recortan en [recortada]).
 *
 * @property tasaExcedente excedente / ingresos netos × 100 (no es ahorro contable ni saldo bancario).
 * @property cargaDeuda cuotas previstas / ingresos netos × 100.
 * @property coberturaEmergencia meses de gasto de referencia que cubre la reserva de emergencia.
 */
data class EntradaDifusa(
    val tasaExcedente: Double,
    val cargaDeuda: Double,
    val coberturaEmergencia: Double,
) {
    init {
        require(tasaExcedente.isFinite() && cargaDeuda.isFinite() && coberturaEmergencia.isFinite()) {
            "Las entradas del motor difuso deben ser números finitos: $this"
        }
    }

    /** Copia con cada valor recortado al universo de discurso de su variable. */
    fun recortada(): EntradaDifusa = EntradaDifusa(
        tasaExcedente = tasaExcedente.coerceIn(RangosDifusos.TASA_EXCEDENTE),
        cargaDeuda = cargaDeuda.coerceIn(RangosDifusos.CARGA_DEUDA),
        coberturaEmergencia = coberturaEmergencia.coerceIn(RangosDifusos.COBERTURA_EMERGENCIA),
    )
}

/**
 * Una regla del FCL que se activó en una inferencia (traza REAL leída de jFuzzyLogic).
 *
 * @property bloque nombre del `RULEBLOCK` del FCL (`salud` o `riesgo`).
 * @property numero número de la regla en el FCL.
 * @property grado grado de soporte: INTENSIDAD de activación de la regla (mínimo de las pertenencias de sus
 *   antecedentes), entre 0 y 1. No es una probabilidad ni un porcentaje de certeza.
 */
data class ReglaActivada(val bloque: String, val numero: Int, val grado: Double)

/**
 * Resultado de una inferencia.
 *
 * @property entradaOriginal valores reales recibidos, sin recortar.
 * @property entradaEvaluada valores realmente enviados al FCL (recortados). Se distinguen de los reales
 *   para que el historial del análisis conserve ambos.
 * @property reglasActivadas reglas con grado > 0, en orden de bloque y número. Reglas con distinta evidencia
 *   pueden producir el mismo puntaje.
 */
data class ResultadoDifuso(
    val saludFinanciera: Double,
    val riesgoFinanciero: Double,
    val entradaOriginal: EntradaDifusa,
    val entradaEvaluada: EntradaDifusa,
    val reglasActivadas: List<ReglaActivada>,
)

/** El motor no pudo cargar el modelo o produjo un resultado inválido. */
class MotorDifusoException(mensaje: String, causa: Throwable? = null) : RuntimeException(mensaje, causa)
