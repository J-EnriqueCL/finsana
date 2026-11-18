package com.finsana.app.sesion

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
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
                manejador.post(alTerminar)
            }
        }

        override fun mostrarDatos(cuenta: CuentaId, correo: String?) {
            correoActual = correo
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
            mensajePendiente = mensaje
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
