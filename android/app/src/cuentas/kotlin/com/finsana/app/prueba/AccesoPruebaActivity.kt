package com.finsana.app.prueba

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.finsana.app.BuildConfig
import com.finsana.app.ConfiguracionAcceso
import com.finsana.app.apariencia.ClaseDeBoton
import com.finsana.app.apariencia.coloresDe
import com.finsana.app.apariencia.estilar
import com.finsana.app.apariencia.pintarBarrasDelSistema
import com.finsana.app.apariencia.redondeado
import com.finsana.app.sesion.EstadoSesion
import com.finsana.app.sesion.FinanzasPruebaActivity
import com.finsana.app.sesion.SesionPrueba
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * PRUEBA TÉCNICA (solo variante `prueba`): iniciar y cerrar sesión con Supabase Auth con un usuario precreado, por correo y contraseña o con
 * «Continuar con Google». NO es el acceso definitivo de FinSana, no protege rutas ni datos y no toca la app normal ni su base de datos.
 *
 * La sesión vive solo en memoria de esta pantalla: no se escribe en preferencias, archivos, estado guardado ni registros. Los campos
 * no guardan su estado (`isSaveEnabled = false`) y la pantalla se marca FLAG_SECURE (sin capturas ni vista previa en recientes).
 * La red va en un hilo aparte con tiempos de espera. El ID token de Google pasa una sola vez al intercambio con Supabase; el nonce es
 * nuevo en cada intento y no se guarda. Las respuestas tardías o de intentos anteriores se ignoran (tickets).
 */
class AccesoPruebaActivity : Activity() {

    private val red: ExecutorService = Executors.newSingleThreadExecutor()
    private val manejadorPrincipal = Handler(Looper.getMainLooper())
    private val principal = Executor { manejadorPrincipal.post(it) }

    @Volatile
    private var destruida = false
    private var senalGoogle: CancellationSignal? = null

    /** Mensaje del resultado de abrir o cerrar la cuenta (p. ej. «no se pudieron abrir tus datos»), que se antepone al resultado del cierre remoto. */
    private var prefijoCierre = ""

    /** Último mensaje del controlador de sesión; se conserva para que el resultado del cierre remoto (que llega después) no lo sobrescriba. */
    private var ultimoMensaje = ""

    /** Número del intento de acceso en curso: una respuesta que llega con otro número es de un intento anterior y se ignora. */
    private var intentoAcceso = 0

    private lateinit var campoCorreo: EditText
    private lateinit var campoContrasena: EditText
    private lateinit var texto: TextView
    private lateinit var botonEntrar: Button
    private lateinit var botonGoogle: Button

    /** Hay un acceso (contraseña o Google) en curso. */
    private var ocupado = false

    // Solo con el diseño nuevo (`prueba`): indicador de carga, ver la contraseña y los colores con los que se pintó.
    private val disenoNuevo by lazy { ConfiguracionAcceso.variante().disenoNuevo }
    private var cargando: ProgressBar? = null
    private var botonVer: Button? = null
    private var pintadaEnOscuro = false

    private val configSupabase by lazy { ConfigSupabase(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY) }
    private val configGoogle by lazy { ConfigGoogle(BuildConfig.SUPABASE_GOOGLE_WEB_CLIENT_ID) }
    private val cliente by lazy { SupabaseAuthPrueba(configSupabase, SesionPrueba.transporte()) }
    private val google by lazy { GoogleIdPrueba(this, configGoogle.webClientId) }

    private val coordinador = CoordinadorCierre(
        programador = { retrasoMs, tarea ->
            val r = Runnable { tarea() }
            manejadorPrincipal.postDelayed(r, retrasoMs)
            object : TareaProgramada {
                override fun cancelar() = manejadorPrincipal.removeCallbacks(r)
            }
        },
        alCambiar = { vista ->
            if (!destruida && SesionPrueba.controlador.estado == EstadoSesion.SIN_SESION && !ocupado) {
                val cierre = MensajesPrueba.cierreCompleto(vista)
                texto.text = if (prefijoCierre.isEmpty()) cierre else prefijoCierre + "\n\n" + cierre
                actualizarBotones()
            }
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null) // nunca se restaura nada guardado
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        SesionPrueba.iniciar(applicationContext)
        SesionPrueba.registrarAcceso(this)
        // Variante comercial: si quedó una sesión guardada, se reabre la cuenta sin red (con el UID ya validado). En `prueba` no hay nada guardado.
        SesionPrueba.intentarRestaurar()
        setContentView(if (disenoNuevo) construirPantallaNueva() else construirPantalla())
        val problema = configSupabase.problema()
        // El diseño nuevo no enseña un estado interno cuando no hay nada que decir.
        texto.text = if (problema != null) MensajesPrueba.configuracion(problema) else if (disenoNuevo) "" else "Sin sesión."
        actualizarBotones()
        alCambiarLaSesion()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        alCambiarLaSesion()
    }

    override fun onStart() {
        super.onStart()
        repintarSiCambioElTema()
        // Si hay una sesión activa y su pantalla de datos ya no existe (el sistema la destruyó), se vuelve a abrir con un WebView nuevo.
        if (SesionPrueba.controlador.estado == EstadoSesion.ACTIVA && !SesionPrueba.hayPantallaDeDatos()) {
            startActivity(Intent(this, FinanzasPruebaActivity::class.java))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // No se guarda nada: ni campos, ni sesión, ni token.
    }

    override fun onStop() {
        super.onStop()
        campoContrasena.setText("") // al salir de la pantalla no queda la contraseña escrita
        verContrasena(false)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        repintarSiCambioElTema()
    }

    override fun onDestroy() {
        destruida = true
        campoContrasena.setText("")
        coordinador.invalidar()
        senalGoogle?.cancel()
        senalGoogle = null
        // La sesión ya NO vive en esta pantalla (la tiene el controlador del proceso): destruirla no cierra ninguna sesión.
        SesionPrueba.registrarAcceso(null)
        red.shutdown()
        super.onDestroy()
    }

    /**
     * El controlador cambió algo que esta pantalla debe mostrar: un mensaje (p. ej. «no se pudieron abrir tus datos») y/o una sesión remota cuyo
     * cierre hay que pedir. Se recoge UNA vez. El cierre local de la cuenta ya terminó antes: esto no espera a la red.
     */
    fun alCambiarLaSesion() {
        if (destruida) return
        val mensaje = SesionPrueba.tomarMensajePendiente()
        val remota = SesionPrueba.tomarCierreRemotoPendiente()
        if (mensaje != null) ultimoMensaje = mensaje
        if (remota != null) {
            iniciarCierreRemoto(remota, ultimoMensaje)
        } else if (mensaje != null) {
            prefijoCierre = ""
            texto.text = mensaje
        }
        actualizarBotones()
    }

    // ------------------------------------------------------------------------------------------------ acciones

    private fun iniciar() {
        if (!puedeIniciarAcceso()) return
        val correo = campoCorreo.text.toString().trim()
        val contrasena = campoContrasena.text.toString()
        if (correo.isEmpty() || contrasena.isEmpty()) {
            texto.text = "Escribe tu correo y tu contraseña."
            if (disenoNuevo) (if (correo.isEmpty()) campoCorreo else campoContrasena).requestFocus()
            return
        }
        val intento = comenzarAcceso("Iniciando sesión…")
        red.execute {
            val resultado = try {
                cliente.iniciarSesion(correo, contrasena)
            } catch (e: Exception) {
                ResultadoAcceso.Inesperado(0)
            }
            runOnUiThread { terminarAcceso(intento, resultado, viaGoogle = false) }
        }
    }

    /** «Continuar con Google»: elegir cuenta (Google) y, solo si Google entrega un ID token, intercambiarlo en Supabase. */
    private fun iniciarConGoogle() {
        if (!puedeIniciarAcceso()) return
        configSupabase.problema()?.let { texto.text = MensajesPrueba.configuracion(it); return }
        configGoogle.problema()?.let { texto.text = MensajesPrueba.configuracionGoogle(it); return }
        val intento = comenzarAcceso("Abriendo el selector de cuentas de Google…")
        val nonce = NonceGoogle.nuevo() // NUEVO en cada intento
        val senal = CancellationSignal()
        senalGoogle = senal
        try {
            // La respuesta se lleva al hilo principal ANTES de comprobar nada: la validez (pantalla viva e intento actual) se comprueba ya
            // allí, en el momento de ejecutarse, no al encolarla.
            google.elegirCuenta(nonce.cifrado, senal, principal, enHiloPrincipal(principal) { resultadoGoogle: ResultadoGoogle ->
                if (destruida || intento != intentoAcceso) return@enHiloPrincipal // respuesta tardía o de un intento anterior
                senalGoogle = null
                if (resultadoGoogle is ResultadoGoogle.Token) {
                    texto.text = MensajesPrueba.google(resultadoGoogle)
                    val idToken = resultadoGoogle.idToken
                    red.execute {
                        val resultado = try {
                            cliente.iniciarSesionConGoogle(idToken, nonce.original)
                        } catch (e: Exception) {
                            ResultadoAcceso.Inesperado(0)
                        }
                        runOnUiThread { terminarAcceso(intento, resultado, viaGoogle = true) }
                    }
                } else {
                    ocupado = false
                    texto.text = MensajesPrueba.google(resultadoGoogle)
                    actualizarBotones()
                }
            })
        } catch (e: Exception) {
            senalGoogle = null
            ocupado = false
            texto.text = MensajesPrueba.google(ResultadoGoogle.Otro(e.javaClass.simpleName))
            actualizarBotones()
        }
    }

    private fun puedeIniciarAcceso() = !ocupado && SesionPrueba.controlador.estado == EstadoSesion.SIN_SESION && !coordinador.remotoEnCurso

    /** Marca un intento nuevo: invalida cualquier cierre anterior y bloquea los botones mientras dura. */
    private fun comenzarAcceso(mensaje: String): Int {
        coordinador.invalidar() // lo que llegue de un cierre anterior ya no puede alterar este intento
        prefijoCierre = ""
        ultimoMensaje = ""
        intentoAcceso++
        ocupado = true
        texto.text = mensaje
        actualizarBotones()
        return intentoAcceso
    }

    private fun terminarAcceso(intento: Int, resultado: ResultadoAcceso, viaGoogle: Boolean) {
        if (destruida || intento != intentoAcceso) {
            // Respuesta tardía o de un intento anterior: no toca la pantalla. Si trae una sesión, se descarta y se pide su cierre local.
            val s = (resultado as? ResultadoAcceso.Exito)?.sesion
            val token = s?.token()
            val refresco = s?.refresco()
            s?.olvidar()
            if ((token != null || refresco != null) && !red.isShutdown) red.execute { runCatching { cliente.cerrarSesionRemota(token, refresco) } }
            return
        }
        ocupado = false
        if (resultado is ResultadoAcceso.Exito) {
            campoContrasena.setText("") // tras un inicio correcto no queda la contraseña escrita
            texto.text = "Sesión iniciada. Abriendo tus datos…"
            // La sesión pasa al controlador del proceso, que valida la identidad y abre SOLO la base de esa cuenta. Si no puede, lo dirá aquí.
            SesionPrueba.controlador.alAutenticar(resultado.uid, resultado.identidades.uidConfirmado, resultado.correo, resultado.sesion)
            actualizarBotones()
            return
        }
        texto.text = ConfiguracionAcceso.variante().textos.mensajeDeAcceso(resultado, viaGoogle)
        actualizarBotones()
    }

    /**
     * Pide el cierre REMOTO de una sesión (el local de la cuenta ya terminó): borra el token de memoria SIEMPRE, aunque falle la red, y limpia el
     * estado de Credential Manager para poder elegir otra cuenta de Google. No espera a la red para nada más.
     */
    private fun iniciarCierreRemoto(remota: SesionEnMemoria, prefijo: String) {
        val token = remota.token()
        val refresco = remota.refresco()
        remota.olvidar()
        prefijoCierre = prefijo
        intentoAcceso++ // cualquier respuesta de un acceso anterior queda obsoleta
        val ticket = coordinador.iniciar(conCierreRemoto = token != null || refresco != null)
        try {
            // Credential Manager responde en un hilo de binder: se lleva al principal antes de tocar el coordinador o las vistas.
            google.limpiarEstado(principal, enHiloPrincipal(principal) { limpio: Boolean ->
                if (!destruida) coordinador.alLimpieza(ticket, limpio)
            })
        } catch (e: Exception) {
            coordinador.alLimpieza(ticket, false)
        }
        if (token != null || refresco != null) {
            red.execute {
                val resultado = try {
                    cliente.cerrarSesionRemota(token, refresco)
                } catch (e: Exception) {
                    ResultadoCierre.NoConfirmado(null, null)
                }
                runOnUiThread { coordinador.alRemoto(ticket, resultado) }
            }
        }
    }

    private fun actualizarBotones() {
        val libre = !ocupado && SesionPrueba.controlador.estado == EstadoSesion.SIN_SESION && !coordinador.remotoEnCurso
        botonEntrar.isEnabled = libre
        // Mientras Credential Manager limpia (con su límite de espera) no se abre otro selector de cuentas.
        botonGoogle.isEnabled = libre && !coordinador.limpiando
        campoCorreo.isEnabled = libre
        campoContrasena.isEnabled = libre
        if (disenoNuevo) {
            botonEntrar.text = if (ocupado) "Entrando…" else "Entrar"
            cargando?.visibility = if (ocupado) View.VISIBLE else View.GONE
            botonVer?.isEnabled = libre
        }
    }

    // ------------------------------------------------------------------------------------------------ pantalla nueva (rediseño §7.1)

    private fun repintarSiCambioElTema() {
        if (!disenoNuevo || destruida || ocupado || coloresDe(this).oscuro == pintadaEnOscuro) return
        // Se vuelve a construir: el correo escrito se conserva solo en memoria; la contraseña, no.
        val correo = campoCorreo.text.toString()
        val mensaje = texto.text
        setContentView(construirPantallaNueva())
        campoCorreo.setText(correo)
        texto.text = mensaje
        actualizarBotones()
    }

    private fun verContrasena(ver: Boolean) {
        val boton = botonVer ?: return
        val posicion = campoContrasena.selectionEnd
        // Solo cambia cómo se pinta: el campo sigue siendo de contraseña para el teclado, sin autorrelleno ni estado guardado.
        campoContrasena.transformationMethod = if (ver) null else PasswordTransformationMethod.getInstance()
        if (posicion >= 0) campoContrasena.setSelection(minOf(posicion, campoContrasena.length()))
        boton.text = if (ver) "Ocultar" else "Ver"
        boton.contentDescription = if (ver) "Ocultar contraseña" else "Mostrar contraseña"
        boton.isSelected = ver
    }

    private fun construirPantallaNueva(): View {
        val k = coloresDe(this)
        pintadaEnOscuro = k.oscuro
        pintarBarrasDelSistema(k)
        val textos = ConfiguracionAcceso.variante().textos

        fun linea(t: String, tam: Float, color: Int, negrita: Boolean = false, centrada: Boolean = false) = TextView(this).apply {
            text = t
            textSize = tam
            setTextColor(color)
            if (negrita) setTypeface(typeface, Typeface.BOLD)
            if (centrada) gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }
        fun ancho(arriba: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(arriba) }
        fun campo() = EditText(this).apply {
            id = View.generateViewId()
            textSize = 16f
            setTextColor(k.texto)
            minHeight = dp(52)
            background = redondeado(k.superficie, 14, k.borde)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isSaveEnabled = false
        }

        val columna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        columna.addView(
            linea("F", 30f, k.primarioTexto, negrita = true, centrada = true).apply { background = redondeado(k.primario, 32) },
            LinearLayout.LayoutParams(dp(64), dp(64)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(24) },
        )
        columna.addView(linea("FinSana", 30f, k.primario, negrita = true, centrada = true), ancho(8))
        columna.addView(linea("Tu mes, de un vistazo", 16f, k.suave, centrada = true), ancho())

        campoCorreo = campo().apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        campoContrasena = campo().apply {
            // ORDEN IMPORTANTE: el tipo de contraseña va después de setSingleLine() (ver la pantalla de siempre).
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        columna.addView(linea("Correo", 14f, k.texto, negrita = true).apply { labelFor = campoCorreo.id }, ancho(24))
        columna.addView(campoCorreo, ancho())
        columna.addView(linea("Contraseña", 14f, k.texto, negrita = true).apply { labelFor = campoContrasena.id }, ancho(12))
        val ver = Button(this).apply {
            estilar(ClaseDeBoton.TEXTO, k)
            setOnClickListener { verContrasena(!isSelected) }
        }
        botonVer = ver
        columna.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(campoContrasena, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(ver, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            },
            ancho(),
        )
        verContrasena(false)

        // El error (o el estado del acceso) va junto a los campos, y desaparece cuando no hay nada que decir.
        texto = linea("", 15f, k.peligro).apply {
            isSaveEnabled = false
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE
                }
            })
        }
        columna.addView(texto, ancho(8))

        botonEntrar = Button(this).apply {
            text = "Entrar"
            estilar(ClaseDeBoton.PRIMARIO, k)
            setOnClickListener { iniciar() }
        }
        columna.addView(botonEntrar, ancho(16))
        val giro = ProgressBar(this).apply {
            visibility = View.GONE
            indeterminateTintList = ColorStateList.valueOf(k.primario)
            contentDescription = "Entrando"
        }
        cargando = giro
        columna.addView(giro, LinearLayout.LayoutParams(dp(32), dp(32)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
        columna.addView(linea("o", 14f, k.suave, centrada = true), ancho(4))
        botonGoogle = Button(this).apply {
            text = "Continuar con Google"
            estilar(ClaseDeBoton.SECUNDARIO, k)
            setOnClickListener { iniciarConGoogle() }
        }
        columna.addView(botonGoogle, ancho(4))

        columna.addView(linea("Educativo: no es asesoría financiera.", 13f, k.suave, centrada = true), ancho(24))
        val detalle = linea(textos.descripcionAcceso, 13f, k.suave, centrada = true).apply { visibility = View.GONE }
        columna.addView(
            Button(this).apply {
                text = "Versión de prueba · Saber más"
                estilar(ClaseDeBoton.TEXTO, k)
                textSize = 14f
                setOnClickListener { detalle.visibility = if (detalle.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
            },
            ancho(),
        )
        columna.addView(detalle, ancho())

        return ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(k.fondo)
            addView(columna)
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener { v, insets ->
                val b = dp(20)
                v.setPadding(
                    b + insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    b + insets.systemWindowInsetRight,
                    b + insets.systemWindowInsetBottom,
                )
                insets
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ pantalla

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun construirPantalla(): View {
        val columna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun etiqueta(t: String, tam: Float = 14f, negrita: Boolean = false) = TextView(this).apply {
            text = t
            textSize = tam
            if (negrita) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(6))
        }
        val textos = ConfiguracionAcceso.variante().textos
        columna.addView(etiqueta(textos.tituloAcceso, 22f, true))
        columna.addView(etiqueta(textos.descripcionAcceso))

        campoCorreo = EditText(this).apply {
            hint = "Correo"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            isSaveEnabled = false
        }
        campoContrasena = EditText(this).apply {
            hint = "Contraseña"
            // ORDEN IMPORTANTE: setSingleLine() reemplaza el método de transformación del texto; si se llamara DESPUÉS de fijar el tipo
            // de contraseña, la contraseña quedaría a la vista. El tipo va el último.
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        botonEntrar = Button(this).apply {
            text = "Iniciar sesión"
            setOnClickListener { iniciar() }
        }
        botonGoogle = Button(this).apply {
            text = "Continuar con Google"
            setOnClickListener { iniciarConGoogle() }
        }
        texto = TextView(this).apply {
            textSize = 15f
            isSaveEnabled = false
            setPadding(0, dp(12), 0, dp(12))
        }
        columna.addView(campoCorreo)
        columna.addView(campoContrasena)
        columna.addView(botonEntrar)
        columna.addView(botonGoogle)
        columna.addView(texto)

        return ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(columna)
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener { v, insets ->
                val b = dp(16)
                v.setPadding(
                    b + insets.systemWindowInsetLeft,
                    b + insets.systemWindowInsetTop,
                    b + insets.systemWindowInsetRight,
                    b + insets.systemWindowInsetBottom,
                )
                insets
            }
        }
    }
}
