package com.finsana.app.apariencia

import android.content.Context
import android.net.Uri
import android.util.Log
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat

/*
 * Preferencia de APARIENCIA de la interfaz (alcance C): «sistema», «claro» u «oscuro».
 *
 * La WebView tiene el almacenamiento del navegador apagado a propósito (`domStorageEnabled = false`), así que la interfaz no puede recordar su tema sola.
 * Este canal es MÍNIMO y aparte del de datos (`finsanaNativo`): no pasa por el router ni por la lista de rutas, no toca SQLite ni la sesión.
 *
 *   JS → nativo: "leer" | "sistema" | "claro" | "oscuro"      (texto; cualquier otra cosa se ignora y se responde lo guardado)
 *   nativo → JS: la palabra guardada, siempre una de las tres
 *
 * Lo ÚNICO que se guarda es esa palabra, en SharedPreferences privadas de la app. Nunca datos financieros, identificadores, tokens ni contenido del WebView.
 */
object ValoresDeApariencia {
    const val SISTEMA = "sistema"
    const val CLARO = "claro"
    const val OSCURO = "oscuro"
    val TODOS = setOf(SISTEMA, CLARO, OSCURO)
    const val LEER = "leer"
}

/** Dónde se guarda la palabra (SharedPreferences en la app; un doble en las pruebas). */
interface AlmacenDePalabra {
    fun leer(): String?
    fun guardar(valor: String)
}

class PreferenciaDeApariencia(private val almacen: AlmacenDePalabra) {
    /** La palabra guardada; si falta o es cualquier otra cosa, «sistema». */
    fun actual(): String = runCatching { almacen.leer() }.getOrNull()?.takeIf { it in ValoresDeApariencia.TODOS } ?: ValoresDeApariencia.SISTEMA

    /** Atiende un mensaje y devuelve la palabra vigente. Solo las tres palabras exactas cambian algo. */
    fun procesar(mensaje: String): String {
        if (mensaje in ValoresDeApariencia.TODOS) runCatching { almacen.guardar(mensaje) }
        return actual()
    }
}

/** Las SharedPreferences privadas de la app, con UNA sola clave. */
class AlmacenEnPreferencias(contexto: Context) : AlmacenDePalabra {
    private val preferencias = contexto.applicationContext.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
    override fun leer(): String? = preferencias.getString(CLAVE, null)
    override fun guardar(valor: String) {
        preferencias.edit().putString(CLAVE, valor).apply()
    }

    companion object {
        const val ARCHIVO = "apariencia"
        const val CLAVE = "tema"
    }
}

/** El script que deja la palabra vigente en la página ANTES de pintar (sin parpadeo). El valor es siempre una de las tres palabras. */
object ScriptDeApariencia {
    fun script(valor: String): String {
        val seguro = if (valor in ValoresDeApariencia.TODOS) valor else ValoresDeApariencia.SISTEMA
        return "Object.defineProperty(window,'finsanaTemaInicial',{value:'$seguro',writable:false,configurable:false,enumerable:true});"
    }
}

/**
 * El listener del canal. Solo el origen local y el marco principal; solo texto. Corre en el hilo de interfaz (leer y escribir una palabra es inmediato).
 */
class PuenteDeApariencia(
    private val preferencia: PreferenciaDeApariencia,
    private val origenPermitido: String,
) : WebViewCompat.WebMessageListener {
    override fun onPostMessage(view: WebView, message: WebMessageCompat, sourceOrigin: Uri, isMainFrame: Boolean, replyProxy: JavaScriptReplyProxy) {
        if (!isMainFrame || sourceOrigin.toString() != origenPermitido) return
        val texto = if (message.type == WebMessageCompat.TYPE_STRING) message.data else null
        val respuesta = if (texto == null) preferencia.actual() else preferencia.procesar(texto)
        try {
            replyProxy.postMessage(respuesta)
        } catch (e: Exception) {
            Log.w("FinSanaApp", "No se pudo entregar la apariencia: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        /** Nombre del objeto JavaScript del canal (`window.finsanaApariencia`). */
        const val OBJETO_JS = "finsanaApariencia"
    }
}
