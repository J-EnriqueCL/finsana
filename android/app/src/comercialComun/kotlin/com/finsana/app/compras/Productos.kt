package com.finsana.app.compras

/**
 * Identificadores de los productos en Google Play Console (los mismos que el servicio de derechos lee de `PLAY_PRODUCT_COMPRA_INICIAL` y
 * `PLAY_PRODUCT_SUSCRIPCION`). No son secretos. PROVISIONALES: se confirman al crear los productos (docs/suscripcion.md §7).
 */
object Productos {
    const val COMPRA_INICIAL = "compra_inicial_12m"
    const val SUSCRIPCION = "suscripcion_anual"
}
