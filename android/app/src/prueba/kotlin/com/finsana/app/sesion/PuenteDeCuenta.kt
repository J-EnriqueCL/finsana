package com.finsana.app.sesion

import android.net.Uri
import android.util.Log
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import com.finsana.app.transporte.ProcesadorPuente

/**
 * ETAPA 3, SOLO variante `prueba`: copia del puente de la app personal (`PuenteWeb`, que no se toca) con dos diferencias: los mensajes se reparten
 * por un [DespachadorDePuente] a los servicios de la cuenta ACTUAL y toda respuesta se entrega solo si la sesión sigue vigente.
 *
 * Mantiene las mismas comprobaciones: origen local exacto, marco principal y mensajes de TEXTO; el contenido lo valida el `ValidadorSolicitud`
 * dentro del procesador. Cada mensaje recibe siempre una respuesta, salvo la tardía de una sesión que ya no es vigente (se descarta).
 */
class PuenteDeCuenta(
    private val despachador: DespachadorDePuente,
    private val sinCuenta: ProcesadorPuente,
    private val origenPermitido: String,
) : WebViewCompat.WebMessageListener {

    override fun onPostMessage(view: WebView, message: WebMessageCompat, sourceOrigin: Uri, isMainFrame: Boolean, replyProxy: JavaScriptReplyProxy) {
        val texto = if (message.type == WebMessageCompat.TYPE_STRING) message.data else null
        if (!isMainFrame || sourceOrigin.toString() != origenPermitido) {
            responder(replyProxy, sinCuenta.rechazar(null, 403, "ORIGEN_NO_PERMITIDO", "Origen no autorizado"))
            return
        }
        if (texto == null) {
            responder(replyProxy, sinCuenta.rechazar(null, 400, "SOLICITUD_INVALIDA", "El mensaje debe ser texto"))
            return
        }
        despachador.despachar(texto) { respuesta -> responder(replyProxy, respuesta) }
    }

    private fun responder(replyProxy: JavaScriptReplyProxy, respuesta: String) {
        try {
            replyProxy.postMessage(respuesta)
        } catch (e: Exception) {
            Log.w(ETIQUETA, "No se pudo entregar una respuesta al puente: ${e.javaClass.simpleName}") // la página ya no existe
        }
    }

    companion object {
        const val ETIQUETA = "FinSanaPrueba"
    }
}
