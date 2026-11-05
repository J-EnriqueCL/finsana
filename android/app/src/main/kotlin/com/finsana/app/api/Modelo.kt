package com.finsana.app.api

import com.finsana.app.json.Json

/** Detalle de un error de validación (`campo` + `mensaje`), como en `ErrorResponse` del backend. */
class DetalleError(val campo: String, val mensaje: String)

/**
 * Una petición ya validada que llega por el puente. `ruta` es relativa a `/api/v1` (por ejemplo `/periodos/2026-10/cerrar`),
 * sin consulta; los parámetros de consulta ya están decodificados en [consulta]. [cuerpo] es siempre un objeto JSON, o `null`
 * si la petición no lleva cuerpo.
 */
class Solicitud(
    val id: String,
    val metodo: String,
    val ruta: String,
    val consulta: Map<String, String>,
    val cuerpo: Map<String, Any?>?,
)

/** Respuesta lista para serializar. [cuerpo] `null` = sin cuerpo (204). */
class Respuesta(val estado: Int, val cuerpo: Any? = null) {

    fun textoCuerpo(): String? = cuerpo?.let { Json.escribir(it) }

    companion object {
        fun ok(cuerpo: Any?) = Respuesta(200, cuerpo)
        fun creado(cuerpo: Any?) = Respuesta(201, cuerpo)
        fun sinContenido() = Respuesta(204)

        /** Mismo formato que el backend: `{codigo, mensaje, detalles:[{campo, mensaje}]}`. */
        fun error(estado: Int, codigo: String, mensaje: String, detalles: List<DetalleError> = emptyList()) = Respuesta(
            estado,
            mapOf(
                "codigo" to codigo,
                "mensaje" to mensaje,
                "detalles" to detalles.map { mapOf("campo" to it.campo, "mensaje" to it.mensaje) },
            ),
        )
    }
}
