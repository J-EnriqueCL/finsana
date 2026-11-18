package com.finsana.app.sesion

import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.MotivoRechazo
import com.finsana.app.prueba.Programador
import com.finsana.app.prueba.SesionEnMemoria
import com.finsana.app.prueba.TareaProgramada

/*
 * ETAPA 3: máquina de estados de la sesión de la variante `prueba`. Decide cuándo se abre y cuándo se cierra la cuenta cuya base se vincula al
 * UID autenticado. NO depende de Android (los puertos y el reloj se inyectan) y se usa SOLO desde el hilo principal; cada puerto que trabaja con
 * datos devuelve su resultado al hilo principal.
 *
 *   SIN_SESION --alAutenticar--> ABRIENDO --(cuenta abierta)--> ACTIVA --cerrarSesion--> CERRANDO --(cuenta cerrada)--> SIN_SESION
 *
 * Reglas: sin vencimiento propio (D1, opción A): la cuenta local sigue abierta hasta cerrar sesión o morir el proceso; el token de Supabase solo
 * sirve para el cierre remoto, que se ENTREGA a quien lo ejecute sin esperar a la red. El cierre local nunca depende de la red.
 */

enum class EstadoSesion { SIN_SESION, ABRIENDO, ACTIVA, CERRANDO }

sealed interface ResultadoApertura {
    object Abierta : ResultadoApertura
    class Rechazada(val motivo: MotivoRechazo) : ResultadoApertura
    object Fallida : ResultadoApertura
}

interface PuertosDeSesion {
    /** Abre la cuenta en el hilo de datos y entrega el resultado en el hilo principal. */
    fun abrirCuenta(cuenta: CuentaId, alTerminar: (ResultadoApertura) -> Unit)

    /** Primera fase del cierre: bloquea las peticiones nuevas. Inmediato y desde cualquier hilo; sin cuenta activa no hace nada. */
    fun bloquearCuenta()

    /** Segunda fase: cierra la cuenta en el hilo de datos (detrás de la petición que ya corre) y avisa en el hilo principal. */
    fun cerrarCuenta(alTerminar: () -> Unit)

    fun mostrarDatos(cuenta: CuentaId, correo: String?)

    /** Cubre la pantalla de datos con una vista neutra y bloquea sus controles. */
    fun cubrirDatos()

    /** Texto visible mientras el cierre tarda más de lo esperado. */
    fun avisarCerrando()

    /** Limpia y destruye el WebView y termina la pantalla de datos. */
    fun retirarDatos()

    fun mostrarEntrada(mensaje: String?)

    /** Entrega la sesión remota para que la pantalla de acceso pida su cierre (mejor esfuerzo, con su propio coordinador). */
    fun entregarCierreRemoto(sesion: SesionEnMemoria?)
}

object MensajesSesion {
    fun identidad(m: MotivoIdentidad): String = when (m) {
        MotivoIdentidad.SIN_UID, MotivoIdentidad.UID_INVALIDO -> "El servicio no entregó una identidad válida. No se abrió ninguna cuenta."
        MotivoIdentidad.UID_DISTINTO -> "El servicio devolvió identidades que no coinciden. No se abrió ninguna cuenta."
    }

    /** Mensajes genéricos: nunca llevan el UID, la huella ni rutas. Los archivos se conservan tal como estaban. */
    fun apertura(r: ResultadoApertura): String = "No se pudieron abrir tus datos en este dispositivo. " + when (r) {
        is ResultadoApertura.Rechazada -> when (r.motivo) {
            MotivoRechazo.CORRUPTA -> "Los datos locales de esta cuenta parecen dañados."
            MotivoRechazo.SIN_MARCA, MotivoRechazo.MARCA_DISTINTA -> "Los datos locales no corresponden a esta cuenta."
            MotivoRechazo.VERSION_MAS_NUEVA -> "Los datos son de una versión más nueva de la app."
            MotivoRechazo.INICIALIZACION_INTERRUMPIDA -> "Quedó una preparación de datos sin terminar."
            MotivoRechazo.RECUPERACION_REQUERIDA -> "Los datos necesitan una recuperación que esta versión no hace."
        }
        else -> "Ocurrió un error inesperado."
    } + " No se modificó ni se borró nada. Se cerró tu sesión."
}

class ControladorDeSesion(
    private val puertos: PuertosDeSesion,
    private val programador: Programador,
    private val limiteCierreMs: Long = LIMITE_CIERRE_MS,
) {
    @Volatile
    var estado: EstadoSesion = EstadoSesion.SIN_SESION
        private set

    /** Cuenta de la sesión actual (solo mientras no esté `SIN_SESION`). */
    var cuenta: CuentaId? = null
        private set

    /** Cambia con cada sesión nueva: las pantallas y puentes de una sesión anterior dejan de ser vigentes. */
    @Volatile
    var generacion: Long = 0
        private set

    private var correo: String? = null
    @Volatile
    private var remota: SesionEnMemoria? = null

    /** La sesión remota de la cuenta en curso (para guardar o renovar su token de renovación). Solo el hilo principal. */
    val sesionRemota: SesionEnMemoria? get() = remota
    private var ticket = 0
    private var cerrarAlTerminarApertura = false
    private var limite: TareaProgramada? = null

    /**
     * La autenticación terminó bien. El controlador se queda con la sesión remota: si no puede abrir la cuenta, la entrega para su cierre.
     * Si ya hay una sesión en marcha, la nueva se entrega para su cierre y no cambia nada.
     */
    fun alAutenticar(uidDeLogin: String?, uidConfirmado: String?, correoUsuario: String?, sesionRemota: SesionEnMemoria?) {
        if (estado != EstadoSesion.SIN_SESION) {
            puertos.entregarCierreRemoto(sesionRemota)
            return
        }
        when (val r = ValidadorDeIdentidad.validar(uidDeLogin, uidConfirmado)) {
            is ResultadoIdentidad.Rechazada -> {
                puertos.mostrarEntrada(MensajesSesion.identidad(r.motivo))
                puertos.entregarCierreRemoto(sesionRemota)
            }
            is ResultadoIdentidad.Valida -> {
                cuenta = r.cuenta
                correo = correoUsuario
                remota = sesionRemota
                generacion++
                estado = EstadoSesion.ABRIENDO
                cerrarAlTerminarApertura = false
                val este = ++ticket
                puertos.abrirCuenta(r.cuenta) { resultado -> alAbrir(este, resultado) }
            }
        }
    }

    private fun alAbrir(este: Int, resultado: ResultadoApertura) {
        if (este != ticket) return // resultado de una apertura anterior
        when (estado) {
            EstadoSesion.ABRIENDO -> if (resultado is ResultadoApertura.Abierta) {
                estado = EstadoSesion.ACTIVA
                puertos.mostrarDatos(checkNotNull(cuenta), correo)
            } else {
                val sesion = remota
                olvidar()
                puertos.mostrarEntrada(MensajesSesion.apertura(resultado))
                puertos.entregarCierreRemoto(sesion)
            }
            EstadoSesion.CERRANDO -> if (cerrarAlTerminarApertura) {
                // El usuario pidió cerrar mientras se abría: si se abrió, se cierra de inmediato; si no, no hay nada que cerrar.
                if (resultado is ResultadoApertura.Abierta) iniciarCierreDeCuenta() else finalizarCierre()
            }
            else -> Unit
        }
    }

    /** Cierre ordenado de la sesión. Idempotente: si ya se está cerrando o no hay sesión, no hace nada. */
    fun cerrarSesion() {
        when (estado) {
            EstadoSesion.SIN_SESION, EstadoSesion.CERRANDO -> return
            EstadoSesion.ABRIENDO -> {
                estado = EstadoSesion.CERRANDO
                cerrarAlTerminarApertura = true
                puertos.bloquearCuenta() // si la cuenta ya está abierta en el hilo de datos, deja de admitir peticiones
            }
            EstadoSesion.ACTIVA -> {
                estado = EstadoSesion.CERRANDO
                iniciarCierreDeCuenta() // bloquea, cubre la pantalla y cierra en el hilo de datos
            }
        }
    }

    private fun iniciarCierreDeCuenta() {
        puertos.bloquearCuenta()
        puertos.cubrirDatos()
        val este = ++ticket
        limite?.cancelar()
        // Pasado el límite NO se fuerza nada: la cuenta sigue bloqueada y solo se informa de que el cierre tarda.
        limite = programador.despues(limiteCierreMs) { if (estado == EstadoSesion.CERRANDO && este == ticket) puertos.avisarCerrando() }
        puertos.cerrarCuenta {
            if (este == ticket && estado == EstadoSesion.CERRANDO) finalizarCierre()
        }
    }

    private fun finalizarCierre() {
        limite?.cancelar()
        limite = null
        val sesion = remota
        puertos.retirarDatos()
        olvidar()
        puertos.mostrarEntrada(null)
        puertos.entregarCierreRemoto(sesion)
    }

    private fun olvidar() {
        cuenta = null
        correo = null
        remota = null
        cerrarAlTerminarApertura = false
        estado = EstadoSesion.SIN_SESION
        ticket++ // cualquier resultado pendiente queda obsoleto
    }

    companion object {
        const val LIMITE_CIERRE_MS = 10_000L
    }
}
