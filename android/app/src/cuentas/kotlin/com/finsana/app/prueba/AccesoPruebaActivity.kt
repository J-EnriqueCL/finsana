package com.finsana.app.prueba

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.finsana.app.BuildConfig
import com.finsana.app.ConfiguracionAcceso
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
        setContentView(construirPantalla())
        val problema = configSupabase.problema()
        texto.text = if (problema != null) MensajesPrueba.configuracion(problema) else "Sin sesión."
        actualizarBotones()
        alCambiarLaSesion()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        alCambiarLaSesion()
    }

    override fun onStart() {
        super.onStart()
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
