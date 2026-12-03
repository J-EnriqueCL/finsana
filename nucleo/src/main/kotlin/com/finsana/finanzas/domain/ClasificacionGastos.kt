package com.finsana.finanzas.domain

/**
 * Cómo se presenta cada gasto básico al revisarlo: ¿se sugiere como básico o conviene que la persona lo revise?
 *
 * Es SOLO una ayuda de pantalla para revisar la sugerencia de la necesidad mensual. **No cambia** qué categorías cuentan como
 * esenciales en el cálculo ([CategoriaMovimiento.esencial]), ni el promedio de los tres meses cerrados, ni ninguna fórmula.
 */
enum class RevisionGastoBasico {
    /** Gasto que casi siempre es básico: vivienda, servicios (luz, agua, internet, teléfono), salud y educación. */
    BASICO_SUGERIDO,

    /** Categoría ambigua: alimentación mezcla supermercado y restaurantes; transporte puede ser trabajo u ocio. La persona decide. */
    POR_REVISAR,
}

object ClasificacionGastos {

    private val AMBIGUAS = setOf(CategoriaMovimiento.ALIMENTACION, CategoriaMovimiento.TRANSPORTE)

    /** `null` si la categoría no es esencial en el modelo (ingresos, entretenimiento, otros gastos): nunca se sugiere como básica. */
    fun revision(categoria: CategoriaMovimiento): RevisionGastoBasico? = when {
        !categoria.esencial -> null
        categoria in AMBIGUAS -> RevisionGastoBasico.POR_REVISAR
        else -> RevisionGastoBasico.BASICO_SUGERIDO
    }
}
