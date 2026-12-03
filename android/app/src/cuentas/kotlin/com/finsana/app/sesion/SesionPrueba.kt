package com.finsana.app.sesion

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.finsana.app.BuildConfig
import com.finsana.app.Composicion
import com.finsana.app.ConfiguracionAcceso
import com.finsana.app.api.ApiLocal
import com.finsana.app.cuentas.AperturaDeCuentaFallida
import com.finsana.app.cuentas.AperturaRechazada
import com.finsana.app.cuentas.ControlDenegarTodo
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.EstadoDeApertura
import com.finsana.app.cuentas.FabricaServiciosDeCuenta
import com.finsana.app.cuentas.GestorCuentas
import com.finsana.app.cuentas.ServiciosDeCuenta
import com.finsana.app.prueba.AccesoPruebaActivity
import com.finsana.app.prueba.ConfigSupabase
import com.finsana.app.prueba.SupabaseAuthPrueba
import com.finsana.app.prueba.Programador
import com.finsana.app.prueba.SesionEnMemoria
import com.finsana.app.prueba.TareaProgramada
import com.finsana.app.prueba.TransporteHttp
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.app.transporte.ProcesadorPuente
import java.lang.ref.WeakReference
import java.util.concurrent.Executor

/**
 * ETAPA 3, SOLO variante `prueba`: la sesión del proceso. Une el [ControladorDeSesion] (puro) con Android: abre y cierra las cuentas en el hilo de
 * datos con el control restrictivo, y comunica las dos pantallas (acceso y datos). TODO vive en memoria: nada se guarda en disco, preferencias ni
 * estado guardado. Se usa desde el hilo principal; las lecturas desde el hilo de datos solo son de campos volátiles.
 */
object SesionPrueba {
    private val manejador = Handler(Looper.getMainLooper())
    val principal: Executor = Executor { manejador.post(it) }

    private lateinit var contexto: Context

    /** El transporte lo decide la variante (`prueba` admite el gancho de las autopruebas; la comercial siempre usa el real). */
    fun transporte(): TransporteHttp = ConfiguracionAcceso.variante().transporte()

    // ------------------------------------------------------------------------------------------------ sesión entre arranques (S7)
    /** Qué se hace con la sesión entre arranques: la decide la variante (`prueba`: solo memoria; la comercial: token de renovación cifrado). */
    private val estrategia: EstrategiaDeSesion by lazy { ConfiguracionAcceso.variante().estrategiaDeSesion(contexto) }

    private var restauracionIntentada = false

    /** Aviso que se muestra en la pantalla de acceso tras un cierre provocado por el servidor (sesión revocada). */
    @Volatile
    private var avisoTrasCierre: String? = null

    /**
     * Borrado de cuenta (alcance B, criterio 20): el servicio ya borró la cuenta de Supabase. Cierra la sesión (el token guardado se borra al EMPEZAR el cierre) y deja
     * [aviso] en la pantalla de acceso. [trasCerrar] (hilo de datos, con la cuenta YA cerrada) es opcional: la comercial lo usa para borrar los datos locales SOLO si la
     * persona lo eligió. En `prueba` nadie lo llama.
     */
    fun cerrarPorBorradoDeCuenta(aviso: String, trasCerrar: (() -> Unit)?) {
        manejador.post {
            avisoTrasCierre = aviso
            tareaTrasCierre = trasCerrar
            controlador.cerrarSesion()
        }
    }

    @Volatile
    private var tareaTrasCierre: (() -> Unit)? = null

    private val hiloSesion by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "finsana-sesion").also { h -> h.isDaemon = true } } }

    /**
     * Una vez por proceso: si la variante guarda la sesión y quedó una, reabre la cuenta SIN RED con el UID ya validado (la renovación del token ocurre
     * después, en segundo plano). Solo la última cuenta activa se recuerda. Si no hay nada o no se puede leer, no hace nada: se inicia sesión como siempre.
     */
    fun intentarRestaurar() {
        if (restauracionIntentada) return
        restauracionIntentada = true
        if (!estrategia.persistente || controlador.estado != EstadoSesion.SIN_SESION) return
        val guardada = estrategia.leer() ?: return
        controlador.alAutenticar(guardada.uid, guardada.uid, null, SesionEnMemoria(null, guardada.refresco))
        // Si el controlador rechazó la cuenta guardada (no es un UID válido), no se vuelve a intentar en cada arranque.
        if (controlador.estado == EstadoSesion.SIN_SESION) estrategia.borrar()
    }

    /** Tras abrir la cuenta: guarda el token de renovación (reemplaza al de otra cuenta) y lo renueva en segundo plano si hay red. */
    private fun conservarYRenovar(cuenta: CuentaId) {
        if (!estrategia.persistente) return
        val remota = controlador.sesionRemota ?: return
        // Solo se escribe si cambia (otra cuenta o un token nuevo): una sesión restaurada no se reescribe al abrirse.
        remota.refresco()?.let { nuevo ->
            val guardada = runCatching { estrategia.leer() }.getOrNull()
            if (guardada == null || guardada.uid != cuenta.uid || guardada.refresco != nuevo) runCatching { estrategia.guardar(cuenta.uid, nuevo) }
        }
        val generacion = controlador.generacion
        hiloSesion.execute {
            val cliente = SupabaseAuthPrueba(ConfigSupabase(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY), transporte())
            val r = try {
                RenovadorDeSesion(estrategia).renovar(remota, cuenta.uid, cliente::renovar)
            } catch (e: Exception) {
                RenovadorDeSesion.Resultado.Temporal(null)
            }
            manejador.post { alRenovar(generacion, r) }
        }
    }

    /**
     * Un token de acceso de Supabase para llamar al servicio de derechos (hilo de trabajo, nunca el principal): el de la sesión o, si no hay o ya caducó
     * ([renovar]), uno nuevo obtenido con el token de renovación (que queda guardado con rotación). `null` si no hay una sesión utilizable.
     */
    fun accesoParaElServicio(renovar: Boolean): String? {
        val remota = controlador.sesionRemota ?: return null
        val uid = controlador.cuenta?.uid ?: return null
        if (!renovar) remota.token()?.let { return it }
        if (!estrategia.persistente) return remota.token()
        val cliente = SupabaseAuthPrueba(ConfigSupabase(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY), transporte())
        return (RenovadorDeSesion(estrategia).renovar(remota, uid, cliente::renovar) as? RenovadorDeSesion.Resultado.Renovada)?.acceso
    }

    private fun alRenovar(generacion: Long, r: RenovadorDeSesion.Resultado) {
        if (!vigente(generacion)) return
        if (r === RenovadorDeSesion.Resultado.Revocada || r === RenovadorDeSesion.Resultado.OtraCuenta) {
            // El servidor ya no reconoce la sesión: se cierra (los datos de la cuenta siguen en el teléfono) y se pide iniciar sesión de nuevo.
            avisoTrasCierre = "La sesión ya no es válida. Inicia sesión de nuevo: tus datos siguen guardados en este teléfono."
            controlador.cerrarSesion()
        }
    }

    fun iniciar(contextoAplicacion: Context) {
        contexto = contextoAplicacion.applicationContext
    }

    /** Procesador neutro cuyo control deniega todo: lo que responde un puente sin cuenta vigente (401). */
    val sinCuenta: ProcesadorPuente = ProcesadorPuente(ApiLocal(emptyList(), ControlDenegarTodo))

    @Volatile
    private var gestorCreado: GestorCuentas<ServiciosDeCuenta>? = null

    private val gestor: GestorCuentas<ServiciosDeCuenta> by lazy {
        GestorCuentas(
            FabricaServiciosDeCuenta(contexto, Composicion.reloj, FabricaServiciosDeCuenta.bytesFcl(contexto), ConfiguracionAcceso.variante().control, EjecutorDatos::exigirHilo,
                complementos = { id, almacen, comprobar -> ConfiguracionAcceso.variante().complementos(contexto, id, almacen, Composicion.reloj, comprobar) },
            ),
            EjecutorDatos::exigirHilo,
        ).also { gestorCreado = it }
    }

    // ------------------------------------------------------------------------------------------------ pantallas
    private var acceso: WeakReference<AccesoPruebaActivity>? = null
    private var datos: WeakReference<FinanzasPruebaActivity>? = null

    fun registrarAcceso(a: AccesoPruebaActivity?) {
        acceso = a?.let { WeakReference(it) }
    }

    fun registrarDatos(d: FinanzasPruebaActivity?) {
        datos = d?.let { WeakReference(it) }
    }

    fun hayPantallaDeDatos(): Boolean = pantallaDeDatos() != null

    private fun pantallaDeAcceso() = acceso?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
    private fun pantallaDeDatos() = datos?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    // ------------------------------------------------------------------------------------------------ lo que la pantalla de acceso recoge
    private var mensajePendiente: String? = null
    private var cierreRemotoPendiente: SesionEnMemoria? = null

    /** La pantalla de acceso lo recoge al mostrarse: el mensaje (una sola vez) y la sesión remota cuyo cierre debe pedir (una sola vez). */
    fun tomarMensajePendiente(): String? = mensajePendiente.also { mensajePendiente = null }
    fun tomarCierreRemotoPendiente(): SesionEnMemoria? = cierreRemotoPendiente.also { cierreRemotoPendiente = null }

    /** Correo de la sesión para mostrarlo en la barra nativa (solo memoria). */
    var correoActual: String? = null
        private set

    // ------------------------------------------------------------------------------------------------ cableado
    private val programador = Programador { retrasoMs, tarea ->
        val r = Runnable { tarea() }
        manejador.postDelayed(r, retrasoMs)
        object : TareaProgramada {
            override fun cancelar() = manejador.removeCallbacks(r)
        }
    }

    private val puertos = object : PuertosDeSesion {
        override fun abrirCuenta(cuenta: CuentaId, alTerminar: (ResultadoApertura) -> Unit) {
            EjecutorDatos.hilo.execute {
                val resultado: ResultadoApertura = try {
                    gestor.abrir(cuenta.uid)
                    estadoDeApertura = gestor.actual()?.recursos()?.estado // visible para el hilo principal antes de que `alTerminar` llegue a él
                    complementosActuales = gestor.actual()?.recursos()?.complementos
                    ResultadoApertura.Abierta
                } catch (e: AperturaDeCuentaFallida) {
                    (e.cause as? AperturaRechazada)?.let { ResultadoApertura.Rechazada(it.motivo) } ?: ResultadoApertura.Fallida
                } catch (e: Exception) {
                    ResultadoApertura.Fallida
                }
                manejador.post { alTerminar(resultado) }
            }
        }

        override fun bloquearCuenta() {
            estadoDeApertura = null // ninguna pantalla nueva debe recibir capacidades de una apertura que se está cerrando
            complementosActuales = null
            // La sesión guardada se borra AL EMPEZAR el cierre (antes y sin esperar a la red): si el proceso muere a medias, no queda un token vivo.
            if (estrategia.persistente) estrategia.borrar()
            gestorCreado?.bloquearActual()
        }

        override fun cerrarCuenta(alTerminar: () -> Unit) {
            EjecutorDatos.hilo.execute {
                try {
                    gestor.cerrarActual()
                } catch (e: Exception) {
                    // el gestor ya deja la cuenta inutilizable aunque el cierre de un recurso falle
                } finally {
                    estadoDeApertura = null
                    complementosActuales = null
                }
                tareaTrasCierre?.let { tarea ->
                    tareaTrasCierre = null
                    runCatching { tarea() } // la cuenta ya está cerrada: nada puede operar sobre sus archivos
                }
                manejador.post(alTerminar)
            }
        }

        override fun mostrarDatos(cuenta: CuentaId, correo: String?) {
            correoActual = correo
            conservarYRenovar(cuenta)
            val intento = Intent(contexto, FinanzasPruebaActivity::class.java)
            val a = pantallaDeAcceso()
            if (a != null) a.startActivity(intento) else contexto.startActivity(intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        override fun cubrirDatos() {
            pantallaDeDatos()?.cubrir()
        }

        override fun avisarCerrando() {
            pantallaDeDatos()?.avisarCerrando()
        }

        override fun retirarDatos() {
            correoActual = null
            pantallaDeDatos()?.retirar()
            datos = null
        }

        override fun mostrarEntrada(mensaje: String?) {
            mensajePendiente = mensaje ?: avisoTrasCierre.also { avisoTrasCierre = null }
            asegurarEntrada()
        }

        override fun entregarCierreRemoto(sesion: SesionEnMemoria?) {
            if (sesion != null) {
                cierreRemotoPendiente?.olvidar() // no debería haber otra; si la hubiera, se suelta
                cierreRemotoPendiente = sesion
            }
            asegurarEntrada()
        }
    }

    /** La pantalla de acceso debe estar viva y al frente para recoger lo pendiente; si no existe, se lanza. */
    private fun asegurarEntrada() {
        val a = pantallaDeAcceso()
        if (a != null) {
            a.alCambiarLaSesion()
        } else {
            contexto.startActivity(
                Intent(contexto, AccesoPruebaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    val controlador: ControladorDeSesion by lazy { ControladorDeSesion(puertos, programador) }

    /** Servicios de la cuenta abierta, SOLO para el hilo de datos (los pide el despachador). */
    fun procesadorDeLaCuenta(): ProcesadorPuente? = gestor.actual()?.recursos()?.servicios?.procesador

    /** Estado en memoria de la apertura actual (B2). Lo publica el hilo de datos al abrir y se retira al bloquear o cerrar; se lee desde el principal. */
    @Volatile
    private var estadoDeApertura: EstadoDeApertura? = null

    /**
     * Para la inyección de capacidades (hilo principal): si la pantalla de esa generación sigue siendo vigente y su apertura sigue abierta, si la
     * personalización está pospuesta; si no, `null` y NO se inyecta nada (rige el comportamiento por defecto).
     */
    fun pospuestaDe(generacion: Long): Boolean? =
        if (vigente(generacion)) estadoDeApertura?.takeIf { !it.estaCerrado }?.estaPospuesto else null

    /** Complementos de la apertura actual (archivos, rutas, puerta): los publica el hilo de datos al abrir y se retiran al bloquear o cerrar. */
    @Volatile
    private var complementosActuales: ComplementosDeCuenta? = null

    /** Para enlazar los selectores de archivo (hilo principal): solo si la pantalla de esa generación sigue siendo vigente. */
    fun complementosDe(generacion: Long): ComplementosDeCuenta? = if (vigente(generacion)) complementosActuales else null

    /** Capacidades extra de la variante que se inyectan al frontend (vacío en `prueba`). */
    fun capacidadesExtra(): List<String> = ConfiguracionAcceso.variante().capacidades

    /** El puente de una pantalla de datos solo es vigente mientras la sesión que la creó siga ACTIVA. */
    fun vigente(generacion: Long): Boolean = controlador.estado == EstadoSesion.ACTIVA && controlador.generacion == generacion
}
