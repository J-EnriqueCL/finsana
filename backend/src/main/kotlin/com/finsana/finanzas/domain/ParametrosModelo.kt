package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * PARÁMETROS DEL MODELO DE ANÁLISIS. Centralizados aquí a propósito.
 *
 * Son decisiones iniciales y **parámetros académicos del proyecto**, no una escala validada ni límites oficiales o
 * universales. En particular, el 36 % se calcula sobre el **ingreso neto** y no equivale a las razones DTI
 * (deuda sobre ingreso) que se calculan sobre ingreso bruto. No forman parte del FCL.
 *
 * Cambiar cualquier valor, o el texto de una recomendación, exige subir el componente correspondiente de
 * [VersionModelo] y actualizar la huella fijada en las pruebas.
 */
object ParametrosModelo {

    // ---- Niveles (reglas de negocio sobre el puntaje redondeado a 2 decimales; no son parte del FCL)
    /** Límites inferiores de BAJA, MEDIA, BUENA y EXCELENTE. Por debajo del primero: CRITICA. */
    val CORTES_SALUD: List<BigDecimal> = listOf(20, 40, 60, 80).map { BigDecimal(it) }

    /** Límites inferiores de MEDIO y ALTO. Por debajo del primero: BAJO. */
    val CORTES_RIESGO: List<BigDecimal> = listOf(35, 65).map { BigDecimal(it) }

    // ---- Recomendaciones
    /** Carga comprometida de deuda (cuotas previstas / ingreso neto) a partir de la cual se sugiere revisar deudas. */
    val UMBRAL_CARGA_DEUDA_PCT: BigDecimal = BigDecimal(36)

    /** Cobertura (meses) por debajo de la cual se sugiere fortalecer la reserva de emergencia. */
    val COBERTURA_MINIMA_MESES: BigDecimal = BigDecimal(3)

    /** Cobertura (meses) a partir de la cual se considera sólida para sugerir revisar objetivos. */
    val COBERTURA_SOLIDA_MESES: BigDecimal = BigDecimal(6)

    /** Tasa de excedente (%) por debajo de la cual el margen se considera bajo. */
    val EXCEDENTE_BAJO_PCT: BigDecimal = BigDecimal(10)

    /** Tasa de excedente (%) a partir de la cual el margen se considera amplio para sugerir revisar objetivos. */
    val EXCEDENTE_AMPLIO_PCT: BigDecimal = BigDecimal(20)

    // ---- Redondeo del puntaje
    const val ESCALA_PUNTAJE = 2
    const val ESCALA_PUNTAJE_ORIGINAL = 6

    /**
     * Regla de redondeo explícita y única: el puntaje mostrado es el del motor redondeado a [ESCALA_PUNTAJE]
     * decimales con HALF_UP sobre su representación decimal más corta (`BigDecimal.valueOf`). El nivel se
     * calcula SIEMPRE sobre ese valor ya redondeado, de modo que coincide con lo que ve el usuario. El puntaje
     * original se conserva aparte con [ESCALA_PUNTAJE_ORIGINAL] decimales.
     */
    fun puntajeMostrado(bruto: Double): BigDecimal = BigDecimal.valueOf(bruto).setScale(ESCALA_PUNTAJE, RoundingMode.HALF_UP)

    fun puntajeOriginal(bruto: Double): BigDecimal = BigDecimal.valueOf(bruto).setScale(ESCALA_PUNTAJE_ORIGINAL, RoundingMode.HALF_UP)
}

enum class NivelSalud { CRITICA, BAJA, MEDIA, BUENA, EXCELENTE }

enum class NivelRiesgo { BAJO, MEDIO, ALTO }

/** Clasificación de puntajes en niveles. Cada límite inferior pertenece al nivel superior (20 es BAJA, no CRITICA). */
object Niveles {

    /** @param puntaje el puntaje ya redondeado a 2 decimales (el que se muestra). */
    fun salud(puntaje: BigDecimal): NivelSalud =
        NivelSalud.entries[ParametrosModelo.CORTES_SALUD.count { puntaje >= it }]

    /** @param puntaje el puntaje ya redondeado a 2 decimales (el que se muestra). */
    fun riesgo(puntaje: BigDecimal): NivelRiesgo =
        NivelRiesgo.entries[ParametrosModelo.CORTES_RIESGO.count { puntaje >= it }]
}

/**
 * Versión COMPLETA de una evaluación: identifica cada componente que puede cambiar el resultado. La huella
 * SHA-256 del FCL se guarda aparte, como control adicional, pero no basta para identificar toda la evaluación.
 */
object VersionModelo {
    const val FORMULAS_Y_ENTRADAS = "1" // fórmulas de indicadores y definición de las tres entradas
    const val REFERENCIA_GASTO = "1" // promedio de 3 meses cerrados o estimado del usuario
    const val FCL = "1" // finsana.fcl (reglas y funciones de pertenencia)
    const val NIVELES = "1" // cortes de ParametrosModelo
    const val RECOMENDACIONES = "1" // reglas, umbrales y textos del catálogo de recomendaciones

    val completa: String =
        "formulas=$FORMULAS_Y_ENTRADAS;referencia=$REFERENCIA_GASTO;fcl=$FCL;niveles=$NIVELES;recomendaciones=$RECOMENDACIONES"
}
