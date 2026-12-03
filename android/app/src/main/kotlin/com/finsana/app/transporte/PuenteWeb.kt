package com.finsana.app.transporte

import android.net.Uri
import android.os.Handler
import android.util.Log
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * Puente entre la interfaz (React) y los servicios locales: recibe mensajes de texto por `WebViewCompat.addWebMessageListener`
 * y responde por el mismo canal.
 *
 * Seguridad:
 * - Se registra solo para [origenPermitido] (el origen https local de los assets); además cada mensaje se vuelve a comprobar:
 *   mismo origen y marco principal. Un iframe, aunque fuera del mismo origen, no obtiene respuestas con datos.
 * - Solo se aceptan mensajes de TEXTO; el contenido se valida en [ValidadorSolicitud] antes de llegar al router.
 * - No se expone ningún objeto Java ni se ejecuta JavaScript construido con datos: la respuesta es un mensaje, no código.
 *
 * Concurrencia: todo trabajo con datos se entrega al [ejecutor] de datos (un único hilo, compartido con el respaldo y la
 * restauración); este listener corre en el hilo de interfaz y no toca datos. Cada mensaje recibe SIEMPRE una respuesta.
 */
class PuenteWeb(
    private val procesador: ProcesadorPuente,
    private val ejecutor: Executor,
    private val principal: Handler,
    private val origenPermitido: String,
) : WebViewCompat.WebMessageListener {

    override fun onPostMessage(view: WebView, message: WebMessageCompat, sourceOrigin: Uri, isMainFrame: Boolean, replyProxy: JavaScriptReplyProxy) {
        val texto = if (message.type == WebMessageCompat.TYPE_STRING) message.data else null
        if (!isMainFrame || sourceOrigin.toString() != origenPermitido) {
            responder(replyProxy, procesador.rechazar(null, 403, "ORIGEN_NO_PERMITIDO", "Origen no autorizado"))
            return
        }
        if (texto == null) {
            responder(replyProxy, procesador.rechazar(null, 400, "SOLICITUD_INVALIDA", "El mensaje debe ser texto"))
            return
        }
        try {
            ejecutor.execute {
                val respuesta = procesador.procesar(texto)
                principal.post { responder(replyProxy, respuesta) }
            }
        } catch (e: RejectedExecutionException) {
            responder(replyProxy, procesador.rechazarMensaje(texto, 503, "APLICACION_OCUPADA", "La aplicación no puede atender la solicitud ahora"))
        }
    }

    private fun responder(replyProxy: JavaScriptReplyProxy, respuesta: String) {
        try {
            replyProxy.postMessage(respuesta)
        } catch (e: Exception) {
            // La página ya no existe (se cerró o se recargó): no hay a quién responder.
            Log.w(ETIQUETA, "No se pudo entregar una respuesta al puente: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        const val ETIQUETA = "FinSanaApp"

        /** Nombre del objeto JavaScript que expone el puente a la página (`window.finsanaNativo`). */
        const val OBJETO_JS = "finsanaNativo"
    }
}
