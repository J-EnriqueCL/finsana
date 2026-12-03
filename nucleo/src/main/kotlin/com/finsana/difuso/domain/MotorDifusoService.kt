package com.finsana.difuso.domain

/**
 * Puerto del motor de inferencia difusa. El resto del sistema depende solo de esta interfaz; la
 * librería concreta (jFuzzyLogic) vive en la capa de infraestructura.
 */
interface MotorDifusoService {

    /**
     * SHA-256 (hexadecimal en minúsculas) del archivo del modelo difuso cargado. Identifica el archivo, pero
     * NO basta por sí sola para identificar toda una evaluación (fórmulas, umbrales y recomendaciones aparte).
     */
    val huellaModelo: String

    /**
     * Evalúa el modelo difuso. Las entradas fuera de rango se recortan antes de evaluar.
     *
     * Si ninguna regla de algún bloque de salida se activa, NO se devuelve el valor por defecto del FCL como si
     * fuera un resultado: se lanza [MotorDifusoException].
     *
     * @throws MotorDifusoException si el motor falla, devuelve un valor no finito o no activa ninguna regla.
     */
    fun evaluar(entrada: EntradaDifusa): ResultadoDifuso
}
