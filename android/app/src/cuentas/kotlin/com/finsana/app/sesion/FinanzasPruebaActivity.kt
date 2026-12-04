package com.finsana.app.sesion

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import android.content.ActivityNotFoundException
import android.content.Intent
import com.finsana.app.ConfiguracionAcceso
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.cuentas.PantallaDeArchivos
import com.finsana.app.MainActivity
import com.finsana.app.apariencia.AlmacenEnPreferencias
import com.finsana.app.apariencia.coloresDe
import com.finsana.app.apariencia.pintarBarrasDelSistema
import com.finsana.app.apariencia.PreferenciaDeApariencia
import com.finsana.app.apariencia.PuenteDeApariencia
import com.finsana.app.apariencia.ScriptDeApariencia
import com.finsana.app.transporte.ClienteWeb
import com.finsana.app.transporte.DialogosWeb
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.app.transporte.ManejadorWww

/**
 * ETAPA 3, SOLO variante `prueba`: la pantalla de datos de una cuenta autenticada. Aloja un WebView NUEVO para esta sesión (nunca se reutiliza uno de
 * otra), con la misma configuración de seguridad que la de la app personal (`MainActivity`, que no se toca), y una cabecera NATIVA. Con el diseño nuevo
 * (`prueba`) es «FinSana» y «Cuenta», cuya hoja tiene el correo, el identificador técnico y «Cerrar sesión»; sin él, la barra de siempre.
 *
 * Está marcada FLAG_SECURE (sin capturas ni vista previa en recientes). No usa `Composicion.servicios` (la `finsana.db` heredada): sus datos llegan
 * solo por el puente de la cuenta ([PuenteDeCuenta]). Al cerrar la cuenta se cubre de inmediato con una vista neutra, se limpia y destruye el WebView
 * y la pantalla termina.
 */
class FinanzasPruebaActivity : Activity(), PantallaDeArchivos {

    override val actividad: Activity get() = this

    private var complementos: ComplementosDeCuenta? = null

    private var vista: WebView? = null
    private lateinit var cubierta: TextView
    private var botonSalir: Button? = null
    private var cabecera: CabeceraDeCuenta? = null

    /** Al cambiar la apariencia desde la interfaz, la cabecera nativa se repinta. Se guarda la referencia: las preferencias no la retienen. */
    private var alCambiarApariencia: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var generacion = 0L
    private var limpio = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null) // nunca se restaura nada guardado
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        SesionPrueba.iniciar(applicationContext)
        SesionPrueba.intentarRestaurar() // si el sistema recrea esta pantalla tras matar el proceso, la sesión guardada (solo comercial) se reabre
        val controlador = SesionPrueba.controlador
        if (controlador.estado != EstadoSesion.ACTIVA) {
            // Sin una sesión activa no hay nada que mostrar: no se crea ningún WebView.
            finish()
            return
        }
        generacion = controlador.generacion
        SesionPrueba.registrarDatos(this)

        val cuenta = checkNotNull(controlador.cuenta)
        val columna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val variante = ConfiguracionAcceso.variante()
        if (variante.disenoNuevo) {
            // Rediseño (V2): una sola cabecera; el correo, el identificador técnico y «Cerrar sesión» están en la hoja «Cuenta».
            val c = CabeceraDeCuenta(
                this,
                correo = { SesionPrueba.correoActual ?: "Sesión activa" },
                lineaTecnica = variante.textos.barraTecnica?.invoke(cuenta.huella.take(8)),
                alCerrarSesion = { SesionPrueba.controlador.cerrarSesion() },
            )
            columna.addView(c.vista, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            cabecera = c
            // Rediseño (fase 4): con el teclado abierto la interfaz se encoge y la entrada del chat queda sobre él, en vez de taparse.
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        } else {
            val barra = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(6), dp(12), dp(6))
            }
            val textos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            textos.addView(TextView(this).apply { text = SesionPrueba.correoActual ?: "Sesión activa"; textSize = 14f; maxLines = 1 })
            // Barra técnica: solo si la variante la muestra (`prueba` sí; la comercial no). Es la huella de la base, NO el UID ni un dato financiero.
            ConfiguracionAcceso.variante().textos.barraTecnica?.let { barraTecnica ->
                textos.addView(
                    TextView(this).apply {
                        text = barraTecnica(cuenta.huella.take(8))
                        textSize = 11f
                    },
                )
            }
            val salir = Button(this).apply {
                text = "Cerrar sesión"
                setOnClickListener { SesionPrueba.controlador.cerrarSesion() }
            }
            barra.addView(textos, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            barra.addView(salir, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            botonSalir = salir
            columna.addView(barra, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        val contenido = FrameLayout(this)
        columna.addView(contenido, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        cubierta = TextView(this).apply {
            text = "Cerrando sesión…"
            textSize = 18f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            setTextColor(Color.DKGRAY)
            visibility = android.view.View.GONE
        }

        val raiz = FrameLayout(this)
        raiz.addView(columna, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        raiz.addView(cubierta, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        raiz.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val teclado = if (cabecera != null) WindowInsets.Type.ime() else 0
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or teclado)
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(raiz)
        pintar()
        if (cabecera != null) {
            val escucha = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread { pintar() } }
            getSharedPreferences(AlmacenEnPreferencias.ARCHIVO, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(escucha)
            alCambiarApariencia = escucha
        }

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            contenido.addView(
                TextView(this).apply {
                    text = "Esta versión de Android System WebView no admite la mensajería segura que necesita FinSana. Actualiza «Android System WebView» desde Play Store."
                    setPadding(48, 48, 48, 48)
                    if (cabecera != null) setTextColor(coloresDe(this@FinanzasPruebaActivity).texto) // el tema puede no coincidir con la apariencia elegida
                },
            )
            registrarRetroceso()
            return
        }

        val depurable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (depurable) WebView.setWebContentsDebuggingEnabled(true)

        val webView = WebView(this)
        configurar(webView.settings)
        webView.webChromeClient = DialogosWeb(this, MainActivity.ORIGEN, depurable)
        val cargador = WebViewAssetLoader.Builder().setDomain(MainActivity.DOMINIO).addPathHandler("/", ManejadorWww(assets)).build()
        webView.webViewClient = ClienteWeb(cargador, MainActivity.DOMINIO) { runOnUiThread { alFallarElRenderizador() } }

        val generacionDeEstaPantalla = generacion
        val despachador = DespachadorDePuente(
            proveedor = { SesionPrueba.procesadorDeLaCuenta() },
            sinCuenta = SesionPrueba.sinCuenta,
            ejecutor = EjecutorDatos.hilo,
            principal = SesionPrueba.principal,
            vigente = { SesionPrueba.vigente(generacionDeEstaPantalla) },
        )
        // El listener se registra ANTES de cargar la página, solo para el origen local.
        WebViewCompat.addWebMessageListener(webView, "finsanaNativo", setOf(MainActivity.ORIGEN), PuenteDeCuenta(despachador, SesionPrueba.sinCuenta, MainActivity.ORIGEN))

        registrarApariencia(webView)
        inyectarCapacidades(webView, generacionDeEstaPantalla)
        // Alcance B: si la variante tiene complementos de archivos (respaldo, exportación), esta pantalla abre sus selectores.
        complementos = SesionPrueba.complementosDe(generacionDeEstaPantalla)?.also { it.enlazar(this) }

        contenido.addView(webView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        vista = webView
        registrarRetroceso()
        webView.loadUrl("${MainActivity.ORIGEN}/index.html")
    }

    /**
     * B2: declara `window.finsanaCapacidades` al inicio de cada documento, solo para el origen local, y SIEMPRE antes de `loadUrl`. Solo si el WebView
     * lo soporta (`DOCUMENT_START_SCRIPT`; sin comprobarlo lanzaría `UnsupportedOperationException`) y la apertura de esta pantalla sigue vigente. Si no,
     * no se inyecta nada: la capacidad queda ausente y rige el comportamiento por defecto (no es un error).
     */
    private fun inyectarCapacidades(webView: WebView, generacionDePantalla: Long) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val pospuesta = SesionPrueba.pospuestaDe(generacionDePantalla) ?: return
        try {
            WebViewCompat.addDocumentStartJavaScript(webView, CapacidadesWeb.script(pospuesta, SesionPrueba.capacidadesExtra()), setOf(MainActivity.ORIGEN))
        } catch (e: UnsupportedOperationException) {
            // soporte retirado en tiempo de ejecución: sin capacidad
        }
    }

    /** Alcance C: el mismo canal mínimo de apariencia que `MainActivity` (una palabra en SharedPreferences; el almacenamiento del navegador sigue apagado). */
    private fun registrarApariencia(webView: WebView) {
        val preferencia = PreferenciaDeApariencia(AlmacenEnPreferencias(this))
        WebViewCompat.addWebMessageListener(webView, PuenteDeApariencia.OBJETO_JS, setOf(MainActivity.ORIGEN), PuenteDeApariencia(preferencia, MainActivity.ORIGEN))
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            WebViewCompat.addDocumentStartJavaScript(webView, ScriptDeApariencia.script(preferencia.actual()), setOf(MainActivity.ORIGEN))
        } catch (e: UnsupportedOperationException) {
            // sin soporte en tiempo de ejecución: la interfaz pide la palabra por el canal al arrancar
        }
    }

    /** Colores de la cabecera, de las barras del sistema y de la cubierta según la apariencia vigente (solo el diseño nuevo). */
    private fun pintar() {
        val c = cabecera ?: return
        val k = coloresDe(this)
        c.pintar()
        pintarBarrasDelSistema(k)
        cubierta.setBackgroundColor(k.fondo)
        cubierta.setTextColor(k.suave)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        pintar()
    }

    /** Misma configuración de seguridad que `MainActivity`. */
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

    private fun alFallarElRenderizador() {
        if (SesionPrueba.vigente(generacion)) recreate() else finish()
    }

    private fun registrarRetroceso() {
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { retroceder() }
        }
    }

    /** «Atrás» recorre el historial de la página y, en la raíz, manda la app a segundo plano: NO cierra la sesión (eso es un control explícito). */
    private fun retroceder() {
        val v = vista
        if (v != null && v.canGoBack()) v.goBack() else moveTaskToBack(true)
    }

    @Deprecated("Solo para Android anterior a 13; en 13+ se usa OnBackInvokedCallback")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33) super.onBackPressed() else retroceder()
    }

    // ------------------------------------------------------------------------------------------------ cierre (lo pide el controlador)

    /** Cubre de inmediato el WebView con una vista neutra y bloquea el botón. Solo el hilo principal. */
    fun cubrir() {
        cubierta.visibility = android.view.View.VISIBLE
        botonSalir?.isEnabled = false
        cabecera?.retirar()
        vista?.visibility = android.view.View.INVISIBLE
    }

    fun avisarCerrando() {
        cubierta.text = "Cerrando sesión… la cuenta ya está bloqueada y se cerrará en cuanto termine la operación en curso."
    }

    /** Limpia y destruye el WebView y termina la pantalla. */
    fun retirar() {
        limpiarWebView()
        finish()
    }

    /**
     * Limpieza del WebView de esta sesión: se detiene, se vacía (`about:blank`), se borra su historial, caché y datos de formularios, se quita del
     * árbol y se destruye; después se borran las cookies y el almacenamiento web del proceso (no deberían tener nada: el DOM storage está apagado y el
     * frontend no usa cookies). Es idempotente. Nunca se reutiliza un WebView.
     */
    private fun limpiarWebView() {
        if (limpio) return
        limpio = true
        vista?.let { v ->
            v.stopLoading()
            v.loadUrl("about:blank")
            v.clearHistory()
            v.clearCache(true)
            v.clearFormData()
            (v.parent as? android.view.ViewGroup)?.removeView(v)
            v.destroy()
        }
        vista = null
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }

    // ------------------------------------------------------------------------------------------------ selectores de archivo (complementos)

    override fun solicitarGuardar(codigo: Int, nombreSugerido: String) {
        runOnUiThread {
            try {
                val intento = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE, nombreSugerido)
                @Suppress("DEPRECATION")
                startActivityForResult(intento, codigo)
            } catch (e: ActivityNotFoundException) {
                complementos?.alResultado(codigo, null)
            }
        }
    }

    override fun solicitarAbrir(codigo: Int) {
        runOnUiThread {
            try {
                val intento = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                @Suppress("DEPRECATION")
                startActivityForResult(intento, codigo)
            } catch (e: ActivityNotFoundException) {
                complementos?.alResultado(codigo, null)
            }
        }
    }

    @Deprecated("Se usa la API clásica de resultados: la actividad no depende de AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        complementos?.alResultado(requestCode, if (resultCode == RESULT_OK) data?.data else null)
    }

    override fun onDestroy() {
        alCambiarApariencia?.let { getSharedPreferences(AlmacenEnPreferencias.ARCHIVO, Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(it) }
        alCambiarApariencia = null
        cabecera?.retirar()
        cabecera = null
        complementos?.desenlazar(this)
        complementos = null
        limpiarWebView() // también si el sistema destruye la pantalla: el WebView nunca sobrevive a su actividad
        SesionPrueba.registrarDatos(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
