package com.finsana.app

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsets
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.finsana.app.transporte.ClienteWeb
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.app.transporte.ManejadorWww
import com.finsana.app.transporte.PuenteWeb

/**
 * Pantalla única: una WebView que carga el frontend React desde `assets/www`, en el origen https local
 * `https://appassets.androidplatform.net`, y habla con los servicios locales solo por el puente de mensajes.
 *
 * Configuración de seguridad de la vista: sin acceso a archivos ni a contenido de otras apps, sin `file://`, sin ventanas
 * múltiples, sin navegación externa (ver [ClienteWeb]) y sin permiso de internet en el manifest.
 */
class MainActivity : Activity() {

    private var vista: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raiz = FrameLayout(this)
        val margen = (0 * resources.displayMetrics.density).toInt()
        raiz.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(margen + b.left, margen + b.top, margen + b.right, margen + b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(raiz)

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            raiz.addView(
                TextView(this).apply {
                    text = "Esta versión de Android System WebView no admite la mensajería segura que necesita FinSana. " +
                        "Actualiza «Android System WebView» desde Play Store."
                    setPadding(48, 48, 48, 48)
                },
            )
            return
        }

        val depurable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (depurable) WebView.setWebContentsDebuggingEnabled(true)

        val webView = WebView(this)
        configurar(webView.settings)
        if (depurable) {
            webView.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    Log.i(PuenteWeb.ETIQUETA, "consola[${m.messageLevel()}] ${m.message()} (${m.sourceId()?.substringAfterLast('/')}:${m.lineNumber()})")
                    return true
                }
            }
        }

        val cargador = WebViewAssetLoader.Builder()
            .setDomain(DOMINIO)
            .addPathHandler("/", ManejadorWww(assets))
            .build()
        webView.webViewClient = ClienteWeb(cargador, DOMINIO) { runOnUiThread { recreate() } }

        // El listener se registra ANTES de cargar la página, solo para el origen local.
        WebViewCompat.addWebMessageListener(
            webView, PuenteWeb.OBJETO_JS, setOf(ORIGEN),
            PuenteWeb(Composicion.procesador, EjecutorDatos.hilo, Handler(Looper.getMainLooper()), ORIGEN),
        )

        raiz.addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        vista = webView
        registrarRetroceso()
        webView.loadUrl("$ORIGEN/index.html")
    }

    private fun configurar(s: WebSettings) {
        s.javaScriptEnabled = true // necesario para React
        s.domStorageEnabled = false // el frontend no guarda nada en el navegador
        s.allowFileAccess = false
        s.allowContentAccess = false
        @Suppress("DEPRECATION")
        s.allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        s.allowUniversalAccessFromFileURLs = false
        s.setSupportMultipleWindows(false)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.cacheMode = WebSettings.LOAD_NO_CACHE
        s.setGeolocationEnabled(false)
    }

    private fun registrarRetroceso() {
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { retroceder() }
        }
    }

    private fun retroceder() {
        val v = vista
        if (v != null && v.canGoBack()) v.goBack() else finish()
    }

    @Deprecated("Solo para Android anterior a 13; en 13+ se usa OnBackInvokedCallback")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33) super.onBackPressed() else retroceder()
    }

    override fun onDestroy() {
        vista?.let { (it.parent as? FrameLayout)?.removeView(it); it.destroy() }
        vista = null
        super.onDestroy()
    }

    companion object {
        const val DOMINIO = "appassets.androidplatform.net"
        const val ORIGEN = "https://$DOMINIO"
    }
}
