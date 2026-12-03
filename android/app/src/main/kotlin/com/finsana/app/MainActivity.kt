package com.finsana.app

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsets
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.finsana.app.apariencia.AlmacenEnPreferencias
import com.finsana.app.apariencia.PreferenciaDeApariencia
import com.finsana.app.apariencia.PuenteDeApariencia
import com.finsana.app.apariencia.ScriptDeApariencia
import com.finsana.app.transporte.ClienteWeb
import com.finsana.app.transporte.DialogosWeb
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.app.transporte.ManejadorWww
import com.finsana.app.respaldo.SelectorArchivos
import com.finsana.app.transporte.PuenteWeb
import android.content.ActivityNotFoundException
import android.content.Intent

/**
 * Pantalla única: una WebView que carga el frontend React desde `assets/www`, en el origen https local
 * `https://appassets.androidplatform.net`, y habla con los servicios locales solo por el puente de mensajes.
 *
 * Configuración de seguridad de la vista: sin acceso a archivos ni a contenido de otras apps, sin `file://`, sin ventanas
 * múltiples, sin navegación externa (ver [ClienteWeb]) y sin permiso de internet en el manifest.
 */
class MainActivity : Activity(), SelectorArchivos {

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
        // Diálogos de JavaScript (confirmar eliminaciones y cierres) como diálogos nativos; además, consola en depuración.
        webView.webChromeClient = DialogosWeb(this, ORIGEN, depurable)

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

        registrarApariencia(webView)

        raiz.addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        vista = webView
        registrarRetroceso()
        Composicion.servicios.respaldo.selector = this
        webView.loadUrl("$ORIGEN/index.html")
    }

    /**
     * Alcance C: canal MÍNIMO y aparte del de datos que recuerda solo la apariencia (una palabra en SharedPreferences). El almacenamiento del navegador
     * sigue apagado. SIEMPRE antes de `loadUrl`.
     */
    private fun registrarApariencia(webView: WebView) {
        val preferencia = PreferenciaDeApariencia(AlmacenEnPreferencias(this))
        WebViewCompat.addWebMessageListener(webView, PuenteDeApariencia.OBJETO_JS, setOf(ORIGEN), PuenteDeApariencia(preferencia, ORIGEN))
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            WebViewCompat.addDocumentStartJavaScript(webView, ScriptDeApariencia.script(preferencia.actual()), setOf(ORIGEN))
        } catch (e: UnsupportedOperationException) {
            // sin soporte en tiempo de ejecución: la interfaz pide la palabra por el canal al arrancar
        }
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
        if (Composicion.servicios.respaldo.selector === this) Composicion.servicios.respaldo.selector = null
        vista?.let { (it.parent as? FrameLayout)?.removeView(it); it.destroy() }
        vista = null
        super.onDestroy()
    }


    // ---------------------------------------------------------------------------------- selectores de archivo (respaldo)

    /** Selector «guardar» del sistema (sin permisos de almacenamiento). El resultado vuelve a [onActivityResult]. */
    override fun guardar(nombreSugerido: String) {
        runOnUiThread {
            try {
                val intento = Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE, nombreSugerido)
                @Suppress("DEPRECATION")
                startActivityForResult(intento, SOLICITUD_GUARDAR)
            } catch (e: ActivityNotFoundException) {
                Composicion.servicios.respaldo.alGuardar(null)
            }
        }
    }

    override fun abrir() {
        runOnUiThread {
            try {
                val intento = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                @Suppress("DEPRECATION")
                startActivityForResult(intento, SOLICITUD_ABRIR)
            } catch (e: ActivityNotFoundException) {
                Composicion.servicios.respaldo.alAbrir(null)
            }
        }
    }

    @Deprecated("Se usa la API clásica de resultados: la actividad no depende de AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = if (resultCode == RESULT_OK) data?.data else null
        when (requestCode) {
            SOLICITUD_GUARDAR -> Composicion.servicios.respaldo.alGuardar(uri)
            SOLICITUD_ABRIR -> Composicion.servicios.respaldo.alAbrir(uri)
        }
    }

    companion object {
        const val DOMINIO = "appassets.androidplatform.net"
        const val ORIGEN = "https://$DOMINIO"
        private const val SOLICITUD_GUARDAR = 4101
        private const val SOLICITUD_ABRIR = 4102
    }
}
