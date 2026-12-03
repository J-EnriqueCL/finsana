package com.finsana.app.transporte

import android.app.Activity
import android.app.AlertDialog
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView

/**
 * Diálogos de JavaScript como diálogos NATIVOS. Sin un `WebChromeClient`, una WebView ignora `window.confirm`/`alert` y `confirm`
 * devuelve `false`: «Eliminar» y «Cerrar periodo» nunca llegarían a ejecutarse. Solo se atienden páginas del origen local;
 * cualquier otra recibe una cancelación. `prompt` no se usa en la interfaz y se cancela.
 */
class DialogosWeb(
    private val actividad: Activity,
    private val origenPermitido: String,
    private val depurable: Boolean,
) : WebChromeClient() {

    private fun esLocal(url: String?) = url != null && (url == origenPermitido || url.startsWith("$origenPermitido/"))

    override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
        if (!esLocal(url) || actividad.isFinishing || actividad.isDestroyed) {
            result.cancel()
            return true
        }
        AlertDialog.Builder(actividad)
            .setMessage(message ?: "")
            .setPositiveButton("Aceptar") { _, _ -> result.confirm() }
            .setNegativeButton("Cancelar") { _, _ -> result.cancel() }
            .setOnCancelListener { result.cancel() }
            .show()
        return true
    }

    override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
        if (!esLocal(url) || actividad.isFinishing || actividad.isDestroyed) {
            result.cancel()
            return true
        }
        AlertDialog.Builder(actividad)
            .setMessage(message ?: "")
            .setPositiveButton("Aceptar") { _, _ -> result.confirm() }
            .setOnCancelListener { result.cancel() }
            .show()
        return true
    }

    override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
        result.cancel()
        return true
    }

    override fun onConsoleMessage(m: ConsoleMessage): Boolean {
        if (depurable) Log.i(PuenteWeb.ETIQUETA, "consola[${m.messageLevel()}] ${m.message()} (${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()})")
        return true
    }
}
