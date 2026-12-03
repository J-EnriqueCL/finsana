package com.finsana.finanzas.domain

import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Parámetros del asistente de chat (`docs/asistente-chat.md`). No son parte del modelo financiero. */
object ParametrosAsistente {
    /** Horizonte máximo de una simulación, en meses de calendario desde la fecha de negocio de hoy. */
    const val HORIZONTE_MAXIMO_MESES = 24

    /** Más allá de este horizonte la simulación lleva un aviso fuerte. */
    const val HORIZONTE_AVISO_FUERTE_MESES = 2

    /** Longitud máxima del mensaje del usuario, en caracteres. */
    const val LONGITUD_MAXIMA_MENSAJE = 500
}

/** Lo que el modelo puede pedir como fecha: datos estructurados, nunca texto libre. */
sealed interface ExpresionDeFecha {
    /** «Dentro de [meses] meses»: meses de calendario desde la fecha de negocio de hoy. 0 es el mes en curso. */
    data class EnMeses(val meses: Int) : ExpresionDeFecha

    /** Un mes de calendario concreto. */
    data class MesCalendario(val anio: Int, val mes: Int) : ExpresionDeFecha
}

/**
 * Un mes ya resuelto.
 *
 * @property hoy fecha de negocio con la que se resolvió.
 * @property mesesDesdeHoy diferencia en meses de calendario entre el mes resuelto y el mes de [hoy] (0 = este mes).
 */
data class FechaResuelta(val mes: YearMonth, val hoy: LocalDate, val mesesDesdeHoy: Int) {
    /** El horizonte supera [ParametrosAsistente.HORIZONTE_AVISO_FUERTE_MESES]. */
    val avisoFuerte: Boolean get() = mesesDesdeHoy > ParametrosAsistente.HORIZONTE_AVISO_FUERTE_MESES
}

enum class MotivoFechaNoResuelta(val mensaje: String) {
    MES_INVALIDO("El mes indicado no existe."),
    MES_PASADO("Solo se pueden simular meses de hoy en adelante."),
    FUERA_DE_HORIZONTE("El horizonte máximo de simulación es de ${ParametrosAsistente.HORIZONTE_MAXIMO_MESES} meses."),
}

sealed interface ResultadoFecha {
    data class Resuelta(val fecha: FechaResuelta) : ResultadoFecha

    data class NoResuelta(val motivo: MotivoFechaNoResuelta) : ResultadoFecha
}

/**
 * Convierte una [ExpresionDeFecha] en un mes de calendario. «2 meses» son **meses de calendario** contados desde la fecha
 * de negocio de hoy (no 60 días). Solo lectura: no consulta ni guarda datos. El reloj y la zona se inyectan; nunca se usa
 * la zona del sistema.
 */
class ResolutorDeFechas(private val reloj: Clock, private val zonaDeNegocio: ZoneId) {

    fun hoy(): LocalDate = LocalDate.now(reloj.withZone(zonaDeNegocio))

    fun resolver(expresion: ExpresionDeFecha): ResultadoFecha {
        val hoy = hoy()
        val mesActual = YearMonth.from(hoy)
        val destino = when (expresion) {
            is ExpresionDeFecha.EnMeses -> {
                if (expresion.meses < 0) return ResultadoFecha.NoResuelta(MotivoFechaNoResuelta.MES_PASADO)
                if (expresion.meses > ParametrosAsistente.HORIZONTE_MAXIMO_MESES) {
                    return ResultadoFecha.NoResuelta(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE)
                }
                mesActual.plusMonths(expresion.meses.toLong())
            }

            is ExpresionDeFecha.MesCalendario -> {
                if (expresion.mes !in 1..12 || expresion.anio !in 1..9999) {
                    return ResultadoFecha.NoResuelta(MotivoFechaNoResuelta.MES_INVALIDO)
                }
                YearMonth.of(expresion.anio, expresion.mes)
            }
        }
        val diferencia = (destino.year - mesActual.year) * 12L + (destino.monthValue - mesActual.monthValue)
        if (diferencia < 0) return ResultadoFecha.NoResuelta(MotivoFechaNoResuelta.MES_PASADO)
        if (diferencia > ParametrosAsistente.HORIZONTE_MAXIMO_MESES) {
            return ResultadoFecha.NoResuelta(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE)
        }
        return ResultadoFecha.Resuelta(FechaResuelta(destino, hoy, diferencia.toInt()))
    }
}
