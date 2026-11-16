package com.finsana.app.cuentas

import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.Solicitud

/** Se usó algo de una cuenta que ya se cerró: sus servicios, su base y su control de acceso no pueden volver a operar. */
class CuentaCerradaException : IllegalStateException("La cuenta está cerrada: sus servicios ya no pueden operar")

/**
 * Interruptor de UNA apertura de cuenta. Se crea al abrirla y se cierra para siempre al cerrarla: una cuenta que se reabre recibe una guardia
 * NUEVA, así que las referencias de la apertura anterior siguen muertas aunque sea la misma cuenta.
 */
class GuardiaDeCuenta {
    @Volatile
    private var abierta = true

    @Volatile
    private var bloqueada = false

    val estaAbierta: Boolean get() = abierta

    /** Bloqueada = ya no se ADMITEN peticiones nuevas (el control las deniega), aunque una petición ya iniciada puede terminar. */
    val estaBloqueada: Boolean get() = bloqueada

    /**
     * Primera fase del cierre, inmediata y desde CUALQUIER hilo: el control de acceso de la cuenta deniega todo lo que aún no haya empezado.
     * No afecta a la petición que ya corre (los accesos a la base solo comprueban [estaAbierta]): termina de forma atómica.
     */
    fun bloquear() {
        bloqueada = true
    }

    /** Segunda fase (en el hilo de datos): la cuenta queda cerrada para siempre; también queda bloqueada. */
    fun cerrar() {
        bloqueada = true
        abierta = false
    }

    fun exigirAbierta() {
        if (!abierta) throw CuentaCerradaException()
    }
}

/**
 * Control de acceso de una cuenta: una vez cerrada la cuenta deniega TODO (aunque el control base sea permisivo), de modo que un procesador
 * del puente o un router de una cuenta cerrada responden 401 y no pueden operar. Mientras está abierta, decide el control base. Una excepción
 * del control base es denegación (el `ApiLocal` ya lo garantiza; aquí también).
 */
class ControlDeCuenta(private val base: ControlAcceso, private val guardia: GuardiaDeCuenta) : ControlAcceso {
    override fun permite(solicitud: Solicitud): Boolean = guardia.estaAbierta && !guardia.estaBloqueada && base.permite(solicitud)
}

/** Lo que mantiene abierta una cuenta (en Android: su base de datos y sus servicios). Se cierra una sola vez desde el gestor. */
interface RecursosDeCuenta {
    fun cerrar()
}

/** No se pudo abrir la base de la cuenta. Tras este fallo NO hay ninguna cuenta activa: nunca se conservan los servicios de la anterior. */
class AperturaDeCuentaFallida(causa: Throwable) : RuntimeException("No se pudo abrir la base de la cuenta", causa)

/**
 * Referencia a una cuenta abierta. [recursos] solo funciona mientras esa apertura siga viva; después lanza [CuentaCerradaException].
 */
class CuentaAbierta<R : RecursosDeCuenta> internal constructor(
    val id: CuentaId,
    private val recursos: R,
    private val guardia: GuardiaDeCuenta,
) {
    val estaAbierta: Boolean get() = guardia.estaAbierta

    fun recursos(): R {
        guardia.exigirAbierta()
        return recursos
    }

    /** Primera fase del cierre: se dejan de admitir peticiones nuevas. Cualquier hilo. */
    internal fun bloquear() = guardia.bloquear()

    /** Primero se cierra la guardia (nada puede operar ya) y después los recursos. */
    internal fun cerrar() {
        guardia.cerrar()
        recursos.cerrar()
    }
}

/**
 * Abre y cierra los servicios de UNA cuenta a la vez. Reglas:
 *  - Validar el UID no tiene efectos: un UID inválido no cierra ni abre nada.
 *  - La cuenta anterior se cierra SIEMPRE antes de abrir la siguiente: nunca hay dos cuentas con servicios activos.
 *  - Si abrir la siguiente falla, NO queda ninguna cuenta activa y la anterior sigue cerrada (no se vuelve atrás ni se reutilizan sus servicios).
 *  - Cerrar es idempotente. Si el cierre de los recursos falla, la cuenta queda igualmente inutilizable (la guardia ya se cerró).
 *  - Cada operación comprueba el hilo con [verificarHilo] (en la app, el hilo de datos): abrir y cerrar no se mezclan con peticiones en curso.
 *
 * Es infraestructura interna: nada la usa todavía desde la interfaz, el puente ni la sesión.
 */
class GestorCuentas<R : RecursosDeCuenta>(
    private val fabrica: (CuentaId, GuardiaDeCuenta) -> R,
    private val verificarHilo: () -> Unit,
    private val alFallarCierre: (Throwable) -> Unit = {},
) {
    @Volatile
    private var actual: CuentaAbierta<R>? = null

    /** La cuenta abierta ahora, o `null`. */
    fun actual(): CuentaAbierta<R>? {
        verificarHilo()
        return actual?.takeIf { it.estaAbierta }
    }

    fun abrir(uid: String): CuentaAbierta<R> {
        verificarHilo()
        val id = CuentaId.de(uid) // 1) validar SIN efectos: si falla, no se tocó nada
        actual?.let { if (it.id == id && it.estaAbierta) return it }
        cerrarActualInterno() // 2) la cuenta anterior se cierra SIEMPRE antes de abrir la siguiente
        val guardia = GuardiaDeCuenta()
        val recursos = try {
            fabrica(id, guardia)
        } catch (e: Exception) {
            guardia.cerrar()
            throw AperturaDeCuentaFallida(e) // 3) un fallo deja SIN cuenta activa
        } catch (t: Throwable) {
            guardia.cerrar()
            throw t
        }
        return CuentaAbierta(id, recursos, guardia).also { actual = it }
    }

    /**
     * Primera fase del cierre de la cuenta activa: BLOQUEA las peticiones nuevas de inmediato y desde cualquier hilo (no cierra nada). Sin cuenta
     * activa no hace nada. La segunda fase es [cerrarActual], en el hilo de datos.
     */
    fun bloquearActual() {
        actual?.bloquear()
    }

    fun cerrarActual() {
        verificarHilo()
        cerrarActualInterno()
    }

    private fun cerrarActualInterno() {
        val cuenta = actual ?: return
        actual = null // primero: ya no hay cuenta activa
        try {
            cuenta.cerrar()
        } catch (e: Exception) {
            alFallarCierre(e) // la guardia ya se cerró: aunque el cierre de los recursos falle, esa cuenta no puede operar
        }
    }
}
