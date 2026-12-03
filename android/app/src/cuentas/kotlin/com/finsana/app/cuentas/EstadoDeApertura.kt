package com.finsana.app.cuentas

import com.finsana.app.api.CuerpoInvalido
import com.finsana.app.api.ParametroInvalido
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * B2, SOLO variante `prueba`: el estado en memoria de UNA apertura de cuenta (docs/personalizacion.md, §9). Se crea junto con los servicios de la cuenta
 * y se cierra con ella. Nunca va a disco, a SQLite ni al navegador: una apertura nueva (misma cuenta u otra) empieza siempre con `pospuesto` en falso, y
 * la muerte del proceso lo pierde.
 *
 * Lo leen dos hilos (el principal, al inyectar la capacidad, y el de datos, desde la ruta), por eso usa indicadores atómicos.
 *
 * @property generacion número de apertura, distinto en cada una dentro del proceso (no es el de la sesión ni se deriva del UID).
 */
class EstadoDeApertura internal constructor(val generacion: Long) {
    private val pospuesto = AtomicBoolean(false)
    private val cerrado = AtomicBoolean(false)

    val estaCerrado: Boolean get() = cerrado.get()

    /** «Configurar después» elegido en esta apertura. Una apertura cerrada nunca está pospuesta (nada se hereda a la siguiente). */
    val estaPospuesto: Boolean get() = !cerrado.get() && pospuesto.get()

    /** Marca `pospuesto`. Idempotente. Devuelve `false`, sin efecto, si la apertura ya se cerró. */
    fun posponer(): Boolean {
        if (cerrado.get()) return false
        pospuesto.set(true)
        return true
    }

    /** Cierra el estado junto con la cuenta: se descarta lo marcado y ya no admite cambios. Idempotente. */
    fun cerrar() {
        cerrado.set(true)
        pospuesto.set(false)
    }

    companion object {
        private val contador = AtomicLong(0)

        /** Un estado limpio para una apertura nueva, con una generación que no se repite en el proceso. */
        fun nueva(): EstadoDeApertura = EstadoDeApertura(contador.incrementAndGet())
    }
}

/**
 * `PUT /personalizacion/pospuesto`: sin cuerpo y sin parámetros (cualquiera es 400, de modo que la interfaz NO PUEDE enviar un UID ni una generación). La
 * cuenta afectada es la del [estado] de los servicios por los que pasó la petición, nunca una elegida por el frontend. Responde 204 y es idempotente.
 * El control de acceso de la cuenta (401 sin sesión, bloqueada o cerrada) actúa antes que este manejador.
 */
fun rutaPospuesto(estado: EstadoDeApertura): Ruta = Ruta("PUT", RUTA_POSPUESTO) { p ->
    if (p.solicitud.cuerpo != null) throw CuerpoInvalido("Esta ruta no admite cuerpo")
    p.solicitud.consulta.keys.firstOrNull()?.let { throw ParametroInvalido(it) }
    if (estado.posponer()) {
        Respuesta.sinContenido()
    } else {
        Respuesta.error(401, "NO_AUTENTICADO", "Se requiere iniciar sesión") // defensa: la apertura ya se cerró
    }
}

const val RUTA_POSPUESTO = "/personalizacion/pospuesto"
