package com.finsana.app.transporte

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.MapeoErrores
import com.finsana.app.api.Respuesta
import com.finsana.app.json.Json

/**
 * Convierte un mensaje del puente en la respuesta que se devuelve a la interfaz. NUNCA lanza excepciones: toda entrada
 * (válida, inválida o que haga fallar al router) termina en un sobre de respuesta, de modo que ninguna promesa de la
 * interfaz queda pendiente.
 *
 * Sobre de respuesta: `{"id": "<id de la solicitud>", "estado": <código HTTP>, "cuerpo": null | "<texto JSON>"}`. El cuerpo viaja
 * como TEXTO dentro de una cadena JSON correctamente escapada: ningún dato del usuario se interpola como código JavaScript
 * (el puente usa mensajería, no evaluateJavascript).
 *
 * No conoce Android ni el dominio: transporte puro. Debe ejecutarse en el hilo de datos.
 */
class ProcesadorPuente(private val api: ApiLocal) {

    fun procesar(mensaje: String): String = try {
        when (val v = ValidadorSolicitud.validar(mensaje)) {
            is Validacion.Invalida -> sobre(v.id, v.respuesta)
            is Validacion.Valida -> sobre(v.solicitud.id, api.manejar(v.solicitud))
        }
    } catch (t: Throwable) {
        sobre(null, MapeoErrores.aRespuesta(t))
    }

    /** Respuesta de error generada por la capa nativa antes de procesar (origen no permitido, tipo de mensaje inesperado...). */
    fun rechazar(id: String?, estado: Int, codigo: String, mensaje: String): String = sobre(id, Respuesta.error(estado, codigo, mensaje))

    /** Como [rechazar], pero recuperando el id del mensaje si es posible (para que la interfaz reciba su respuesta). */
    fun rechazarMensaje(mensaje: String, estado: Int, codigo: String, texto: String): String {
        val id = when (val v = ValidadorSolicitud.validar(mensaje)) {
            is Validacion.Valida -> v.solicitud.id
            is Validacion.Invalida -> v.id
        }
        return rechazar(id, estado, codigo, texto)
    }

    private fun sobre(id: String?, r: Respuesta): String = try {
        Json.escribir(mapOf("id" to (id ?: ""), "estado" to r.estado, "cuerpo" to r.textoCuerpo()))
    } catch (t: Throwable) {
        // Un cuerpo que no se pueda serializar es un error de programación: se responde 500 genérico, nunca silencio.
        Json.escribir(mapOf("id" to (id ?: ""), "estado" to 500, "cuerpo" to Json.escribir(mapOf("codigo" to "ERROR_INTERNO", "mensaje" to "Ocurrió un error inesperado. Intenta de nuevo más tarde", "detalles" to emptyList<Any>()))))
    }
}
