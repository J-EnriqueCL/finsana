package com.finsana.shared.api

/**
 * Formato único de error de la API. `codigo` es estable (los clientes pueden depender de él); `mensaje` está
 * pensado para mostrarse al usuario. Nunca incluye trazas ni nombres de clases internas.
 */
data class ErrorResponse(
    val codigo: String,
    val mensaje: String,
    val detalles: List<DetalleError> = emptyList(),
)

data class DetalleError(val campo: String, val mensaje: String)
