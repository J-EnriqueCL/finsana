package com.finsana.app.derechos

import java.time.Duration
import java.time.Instant

/*
 * S3 (alcance B, docs/suscripcion.md): dominio de derechos. FUNCIONES PURAS: sin Android, sin red, sin reloj propio (la hora se recibe) y sin guardar nada.
 *
 * El derecho gobierna UN solo acto: crear análisis nuevos con el motor. Nunca decide si se puede ver, editar o exportar lo ya creado.
 */

/** Duración de la compra inicial: 365 días exactos desde el instante de la compra (no desde el primer análisis). */
val DURACION_COMPRA_INICIAL: Duration = Duration.ofDays(365)

/**
 * Cuánto vale una confirmación sin red: pasados 7 días desde la última, el derecho deja de aplicarse hasta confirmar de nuevo. Es una gracia SOLO para la falta
 * de red o un fallo temporal al confirmar: un reembolso, una revocación o un contracargo en revisión que Google ya confirmó NO tienen gracia (terminan el derecho
 * en cuanto el teléfono lo sabe, que es la siguiente sincronización).
 */
val GRACIA_SIN_CONFIRMAR: Duration = Duration.ofDays(7)

/** La compra inicial. [reembolsada] cubre reembolso y revocación. */
data class CompraInicial(val compradaEn: Instant, val reembolsada: Boolean = false) {
    val vigenteHasta: Instant get() = compradaEn.plus(DURACION_COMPRA_INICIAL)
}

/** Estados de una suscripción tal como los informa Google (ya traducidos; este dominio no conoce la API de Google). */
enum class EstadoSuscripcion {
    /** Al corriente. */
    ACTIVA,

    /** Cancelada por la persona: el acceso sigue hasta el fin del periodo ya pagado. */
    CANCELADA,

    /** Pago fallido con periodo de gracia: Google conserva el acceso. */
    EN_GRACIA_DE_PAGO,

    /** Pago fallido en retención: Google suspende el acceso. */
    EN_RETENCION,

    /** Pausada por la persona. */
    PAUSADA,

    VENCIDA,

    /** Reembolsada o revocada. */
    REEMBOLSADA,
}

/** La suscripción: [vigenteHasta] es la fecha que informa Google (fin del periodo pagado o de la gracia). */
data class Suscripcion(val estado: EstadoSuscripcion, val vigenteHasta: Instant)

/** Lo que se conoce del derecho de UNA cuenta. [ultimaConfirmacion] es la última vez que el servicio o Google Play (con red) lo confirmaron. */
data class DatosDeDerecho(
    val compra: CompraInicial? = null,
    val suscripcion: Suscripcion? = null,
    val ultimaConfirmacion: Instant? = null,
    /** Derecho PROVISIONAL (S8): se concedió por una compra validada localmente porque el servicio no respondió; falta confirmarlo con el servicio. */
    val sincronizacionPendiente: Boolean = false,
    /** Google está revisando un contracargo de esta cuenta: mientras dure NO hay derecho. Solo el servicio lo levanta, cuando Google confirma que la compra sigue válida. */
    val enRevision: Boolean = false,
) {
    companion object {
        val NINGUNO = DatosDeDerecho()
    }
}

enum class FuenteDeDerecho { COMPRA_INICIAL, SUSCRIPCION }

enum class MotivoDeDerecho {
    /** Hay derecho: vigente por fecha y confirmado hace 7 días o menos. */
    VIGENTE,

    /** Nunca hubo compra ni suscripción. */
    SIN_DERECHO,

    /** Hubo derecho, pero la fecha de vencimiento ya pasó (sin gracia extra). */
    VENCIDO,

    /** Vigente por fecha, pero sin confirmar hace más de 7 días: hay que conectarse para confirmar. */
    SIN_CONFIRMAR,

    /** La compra o la suscripción se reembolsó o revocó. */
    REEMBOLSADO,

    /** La suscripción está suspendida (retención de pago fallido o pausa). */
    SUSPENDIDO,

    /** El reloj del teléfono está por detrás de la última confirmación: no se puede confiar en la fecha; se trata como sin confirmar. */
    RELOJ_ATRASADO,

    /** Google está revisando un contracargo: no hay derecho hasta que confirme que la compra sigue válida (o termina en reembolso). */
    EN_REVISION,
}

/** Resultado de evaluar el derecho. [vigenteHasta] es el vencimiento efectivo (el máximo entre las fuentes aplicables), si lo hay. */
data class ResultadoDeDerecho(
    val vigente: Boolean,
    val motivo: MotivoDeDerecho,
    val vigenteHasta: Instant?,
    val fuente: FuenteDeDerecho?,
    val ultimaConfirmacion: Instant?,
) {
    /** Si se puede mostrar la invitación «conéctate para confirmar». */
    val requiereConfirmar: Boolean get() = motivo == MotivoDeDerecho.SIN_CONFIRMAR || motivo == MotivoDeDerecho.RELOJ_ATRASADO
}

object EvaluadorDeDerecho {

    private class Tramo(val fuente: FuenteDeDerecho, val hasta: Instant, val aplicable: Boolean)

    /**
     * Evalúa el derecho en [ahora].
     *  1. Cada fuente se juzga por separado: la compra inicial dura 365 días; la suscripción, hasta la fecha que informe Google y solo si su estado la
     *     mantiene (activa, cancelada con periodo pagado o en gracia de pago). Un reembolso anula esa fuente.
     *  2. El derecho efectivo es el MÁXIMO entre las fuentes que aún no vencen.
     *  3. Si hay una fuente vigente por fecha, solo cuenta con confirmación de 7 días o menos (y un reloj que no esté por detrás de la confirmación).
     *     Pasado el vencimiento no hay gracia extra.
     *  4. Un contracargo en revisión manda sobre todo lo anterior: sin derecho y sin gracia, aunque haya una fuente vigente y una confirmación reciente.
     *  5. Sin derecho: nivel gratuito. Esta función NUNCA decide nada sobre lo ya creado.
     */
    fun evaluar(datos: DatosDeDerecho, ahora: Instant): ResultadoDeDerecho {
        val tramos = buildList {
            datos.compra?.let { if (!it.reembolsada) add(Tramo(FuenteDeDerecho.COMPRA_INICIAL, it.vigenteHasta, true)) }
            datos.suscripcion?.let { add(Tramo(FuenteDeDerecho.SUSCRIPCION, it.vigenteHasta, estadoMantieneAcceso(it.estado))) }
        }
        val sinDerecho = { motivo: MotivoDeDerecho, hasta: Instant? ->
            ResultadoDeDerecho(false, motivo, hasta, null, datos.ultimaConfirmacion)
        }

        if (datos.enRevision) return sinDerecho(MotivoDeDerecho.EN_REVISION, tramos.filter { it.aplicable }.maxOfOrNull { it.hasta })

        val vigentes = tramos.filter { it.aplicable && ahora.isBefore(it.hasta) }
        if (vigentes.isEmpty()) return sinDerecho(motivoSinFuente(datos, ahora), tramos.filter { it.aplicable }.maxOfOrNull { it.hasta })

        val mejor = vigentes.maxBy { it.hasta }
        val confirmada = datos.ultimaConfirmacion ?: return ResultadoDeDerecho(false, MotivoDeDerecho.SIN_CONFIRMAR, mejor.hasta, mejor.fuente, null)
        if (ahora.isBefore(confirmada)) return ResultadoDeDerecho(false, MotivoDeDerecho.RELOJ_ATRASADO, mejor.hasta, mejor.fuente, confirmada)
        if (Duration.between(confirmada, ahora) > GRACIA_SIN_CONFIRMAR) {
            return ResultadoDeDerecho(false, MotivoDeDerecho.SIN_CONFIRMAR, mejor.hasta, mejor.fuente, confirmada)
        }
        return ResultadoDeDerecho(true, MotivoDeDerecho.VIGENTE, mejor.hasta, mejor.fuente, confirmada)
    }

    /** ¿Este estado de Google conserva el acceso (mientras no pase la fecha)? Retención y pausa lo suspenden; vencida y reembolsada no lo dan. */
    fun estadoMantieneAcceso(estado: EstadoSuscripcion): Boolean = when (estado) {
        EstadoSuscripcion.ACTIVA, EstadoSuscripcion.CANCELADA, EstadoSuscripcion.EN_GRACIA_DE_PAGO -> true
        EstadoSuscripcion.EN_RETENCION, EstadoSuscripcion.PAUSADA, EstadoSuscripcion.VENCIDA, EstadoSuscripcion.REEMBOLSADA -> false
    }

    /** Por qué no hay fuente vigente. */
    private fun motivoSinFuente(datos: DatosDeDerecho, ahora: Instant): MotivoDeDerecho {
        val compra = datos.compra
        val susc = datos.suscripcion
        if (compra == null && susc == null) return MotivoDeDerecho.SIN_DERECHO
        // Una suscripción que Google mantiene (aún por fecha o ya vencida) manda sobre una compra reembolsada o vencida.
        if (susc != null && susc.estado in setOf(EstadoSuscripcion.EN_RETENCION, EstadoSuscripcion.PAUSADA) && ahora.isBefore(susc.vigenteHasta)) return MotivoDeDerecho.SUSPENDIDO
        val reembolsos = (compra?.reembolsada == true) || (susc?.estado == EstadoSuscripcion.REEMBOLSADA)
        val algoPorFecha = (compra != null && !compra.reembolsada && ahora.isBefore(compra.vigenteHasta)) ||
            (susc != null && susc.estado != EstadoSuscripcion.REEMBOLSADA && ahora.isBefore(susc.vigenteHasta))
        if (reembolsos && !algoPorFecha) {
            // Si lo único que existe se reembolsó, el motivo es el reembolso; si además algo venció, también: el reembolso es lo más relevante.
            return MotivoDeDerecho.REEMBOLSADO
        }
        return MotivoDeDerecho.VENCIDO
    }
}
