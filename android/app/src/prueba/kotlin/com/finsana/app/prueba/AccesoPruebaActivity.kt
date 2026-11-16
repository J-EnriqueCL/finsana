package com.finsana.app.prueba

import android.app.Activity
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
    private var sesion: SesionEnMemoria? = null
    private var senalGoogle: CancellationSignal? = null

    /** Número del intento de acceso en curso: una respuesta que llega con otro número es de un intento anterior y se ignora. */
    private var intentoAcceso = 0

    private lateinit var campoCorreo: EditText
    private lateinit var campoContrasena: EditText
    private lateinit var texto: TextView
    private lateinit var botonEntrar: Button
    private lateinit var botonGoogle: Button
    private lateinit var botonSalir: Button

    /** Hay un acceso (contraseña o Google) en curso. */
    private var ocupado = false

    private val configSupabase by lazy { ConfigSupabase(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY) }
    private val configGoogle by lazy { ConfigGoogle(BuildConfig.SUPABASE_GOOGLE_WEB_CLIENT_ID) }
    private val cliente by lazy { SupabaseAuthPrueba(configSupabase, TransporteUrlConnection()) }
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
            if (!destruida && sesion == null && !ocupado) {
                texto.text = MensajesPrueba.cierreCompleto(vista)
                actualizarBotones()
            }
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null) // nunca se restaura nada guardado
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(construirPantalla())
        val problema = configSupabase.problema()
        texto.text = if (problema != null) MensajesPrueba.configuracion(problema) else "Sin sesión."
        actualizarBotones()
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
        // Mejor esfuerzo: si queda una sesión, se pide su cierre local al servidor para no dejarla huérfana. Si no hay red, se pierde la
        // referencia en memoria igualmente y el servidor la conserva hasta que caduque.
        val token = sesion?.token()
        sesion?.olvidar()
        sesion = null
        if (token != null) red.execute { runCatching { cliente.cerrarSesion(token) } }
        red.shutdown()
        super.onDestroy()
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

    private fun puedeIniciarAcceso() = !ocupado && sesion == null && !coordinador.remotoEnCurso

    /** Marca un intento nuevo: invalida cualquier cierre anterior y bloquea los botones mientras dura. */
    private fun comenzarAcceso(mensaje: String): Int {
        coordinador.invalidar() // lo que llegue de un cierre anterior ya no puede alterar este intento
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
            s?.olvidar()
            if (token != null && !red.isShutdown) red.execute { runCatching { cliente.cerrarSesion(token) } }
            return
        }
        ocupado = false
        if (resultado is ResultadoAcceso.Exito) {
            sesion = resultado.sesion
            campoContrasena.setText("") // tras un inicio correcto no queda la contraseña escrita
        }
        texto.text = MensajesPrueba.acceso(resultado, viaGoogle)
        actualizarBotones()
    }

    private fun salir() {
        if (ocupado || coordinador.remotoEnCurso) return
        val actual = sesion ?: return
        val token = actual.token()
        actual.olvidar() // la sesión en memoria se borra SIEMPRE, aunque falle la red
        sesion = null
        intentoAcceso++ // cualquier respuesta de un acceso anterior queda obsoleta
        val ticket = coordinador.iniciar(conCierreRemoto = token != null)
        // Para poder elegir otra cuenta de Google: se limpia el estado de Credential Manager de esta app (no cierra la cuenta del teléfono ni
        // revoca permisos). Tiene un límite de espera dentro del coordinador.
        try {
            // Credential Manager responde en un hilo de binder: se lleva al principal antes de tocar el coordinador o las vistas. El ticket y
            // el límite se validan dentro del coordinador, y `destruida` aquí, ya en el momento de ejecutarse.
            google.limpiarEstado(principal, enHiloPrincipal(principal) { limpio: Boolean ->
                if (!destruida) coordinador.alLimpieza(ticket, limpio)
            })
        } catch (e: Exception) {
            coordinador.alLimpieza(ticket, false)
        }
        if (token != null) {
            red.execute {
                val resultado = try {
                    cliente.cerrarSesion(token)
                } catch (e: Exception) {
                    ResultadoCierre.NoConfirmado(null, null)
                }
                runOnUiThread { coordinador.alRemoto(ticket, resultado) }
            }
        }
    }

    private fun actualizarBotones() {
        val libre = !ocupado && sesion == null && !coordinador.remotoEnCurso
        botonEntrar.isEnabled = libre
        // Mientras Credential Manager limpia (con su límite de espera) no se abre otro selector de cuentas.
        botonGoogle.isEnabled = libre && !coordinador.limpiando
        botonSalir.isEnabled = !ocupado && sesion != null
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
        columna.addView(etiqueta("Acceso (prueba técnica)", 22f, true))
        columna.addView(
            etiqueta(
                "Prueba aislada de inicio de sesión con Supabase. No es el acceso definitivo de FinSana, no protege tus datos y no se " +
                    "conecta con tu app normal. La sesión solo vive en la memoria de esta pantalla.",
            ),
        )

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
        botonSalir = Button(this).apply {
            text = "Cerrar sesión"
            setOnClickListener { salir() }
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
        columna.addView(botonSalir)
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
