package com.finsana.app.transporte

import android.net.Uri
import android.util.Log
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream

/**
 * Cliente de la WebView: solo existe el origen local `https://[dominio]`. Todo lo demás se bloquea:
 * - navegación a cualquier otra URL (no se abre en el navegador ni en la propia vista);
 * - cualquier recurso de otro origen (imágenes, scripts, iframes, fuentes...) recibe una respuesta 403 vacía.
 * Las respuestas locales llevan una política de seguridad de contenido estricta (sin scripts ni conexiones externas).
 */
class ClienteWeb(
    private val cargador: WebViewAssetLoader,
    private val dominio: String,
    private val alFallarElRenderizador: () -> Unit,
) : WebViewClient() {

    private fun esLocal(url: Uri) = url.scheme == "https" && url.host == dominio && url.port == -1

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = !esLocal(request.url)

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (!esLocal(request.url)) return respuestaVacia(403, "Bloqueado")
        val local = cargador.shouldInterceptRequest(request.url) ?: return respuestaVacia(404, "No encontrado")
        val cabeceras = HashMap<String, String>(local.responseHeaders ?: emptyMap())
        cabeceras["Content-Security-Policy"] = POLITICA
        cabeceras["X-Content-Type-Options"] = "nosniff"
        cabeceras["Referrer-Policy"] = "no-referrer"
        local.responseHeaders = cabeceras
        return local
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        Log.w("FinSanaApp", "El proceso de renderizado de la WebView terminó (falló=${detail.didCrash()}); se recrea la pantalla")
        alFallarElRenderizador()
        return true
    }

    private fun respuestaVacia(estado: Int, motivo: String) =
        WebResourceResponse("text/plain", "utf-8", estado, motivo, emptyMap(), ByteArrayInputStream(ByteArray(0)))

    companion object {
        // El frontend usa estilos en línea (gráficas), de ahí 'unsafe-inline' solo en style-src; los scripts solo del origen.
        const val POLITICA = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; " +
            "font-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
    }
}
