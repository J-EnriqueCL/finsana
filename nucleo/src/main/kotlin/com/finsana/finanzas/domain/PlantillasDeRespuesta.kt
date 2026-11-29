package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * Una respuesta del asistente lista para mostrar. Los textos son **provisionales**: están pendientes de aprobación del usuario
 * (`docs/asistente-chat.md`).
 *
 * @property lineas el cuerpo: 3 a 5 líneas en una respuesta con resultado; 1 a 3 en un aviso o rechazo.
 * @property supuestos lista aparte, solo en las simulaciones.
 * @property descargo siempre presente.
 */
data class TextoDeRespuesta(val lineas: List<String>, val supuestos: List<String>, val descargo: String) {
    fun comoTexto(): String = buildString {
        lineas.forEach { appendLine(it) }
        if (supuestos.isNotEmpty()) {
            appendLine()
            appendLine("Supuestos:")
            supuestos.forEach { appendLine("- $it") }
        }
        appendLine()
        append(descargo)
    }
}

/** Formato en español de México, determinista: no depende de la configuración regional del sistema. */
object FormatoMexicano {
    private val MESES = listOf(
        "enero", "febrero", "marzo", "abril", "mayo", "junio",
        "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre",
    )

    /** `$5,000.00`; los negativos como `-$2,000.00`. Redondeo a centavos, mitad hacia arriba. */
    fun pesos(valor: BigDecimal): String {
        val r = valor.setScale(2, RoundingMode.HALF_UP)
        val simbolos = DecimalFormatSymbols(Locale.ROOT).apply {
            decimalSeparator = '.'
            groupingSeparator = ','
        }
        val cuerpo = DecimalFormat("#,##0.00", simbolos).format(r.abs())
        return (if (r.signum() < 0) "-" else "") + "$" + cuerpo
    }

    fun mes(mes: YearMonth): String = "${MESES[mes.monthValue - 1]} de ${mes.year}"

    fun fecha(fecha: LocalDate): String = "${fecha.dayOfMonth} de ${MESES[fecha.monthValue - 1]} de ${fecha.year}"
}

/**
 * Redacta las respuestas con **plantillas fijas**, en el teléfono: el modelo nunca recibe ni redacta cifras
 * (`docs/asistente-chat.md` §3). Cada cifra del texto sale del resultado de la herramienta.
 */
class PlantillasDeRespuesta {

    fun redactar(respuesta: RespuestaDeHerramienta): TextoDeRespuesta = when (respuesta) {
        is RespuestaDeHerramienta.FechaDeterminada -> fecha(respuesta.fecha)
        is RespuestaDeHerramienta.GastoSimulado -> simulacion(respuesta.simulacion)
        is RespuestaDeHerramienta.Rechazada -> rechazo(respuesta)
    }

    fun fueraDeLista(): TextoDeRespuesta = conDescargo(
        "Solo puedo ayudarte con lo que está en la lista:",
        "• Simular el efecto de un gasto sobre tus activos líquidos.",
        "• Resolver una fecha, por ejemplo qué mes es dentro de 2 meses.",
    )

    fun mensajeRechazado(motivo: MotivoRechazoMensaje): TextoDeRespuesta = when (motivo) {
        MotivoRechazoMensaje.MENSAJE_VACIO -> conDescargo("Escribe tu pregunta para que pueda ayudarte.")
        MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO -> conDescargo(
            "Tu mensaje es demasiado largo: el máximo es de ${ParametrosAsistente.LONGITUD_MAXIMA_MENSAJE} caracteres.",
            "Acórtalo e inténtalo de nuevo.",
        )
        MotivoRechazoMensaje.IMPORTE_CON_PALABRAS, MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO -> conDescargo(
            "Escribe el importe en cifras, en uno de estos formatos: 5000, 5,000, \$5000, \$5,000 o 5k.",
            "Por ejemplo: «¿Puedo gastar \$5,000 dentro de 2 meses?».",
        )
        MotivoRechazoMensaje.MARCADOR_EN_TEXTO -> conDescargo(
            "Tu mensaje tiene llaves ({ o }) que no puedo procesar.",
            "Quítalas e inténtalo de nuevo.",
        )
    }

    fun cuotaAgotada(motivo: MotivoCuotaAgotada): TextoDeRespuesta = when (motivo) {
        MotivoCuotaAgotada.CONSULTAS -> conDescargo(
            "Ya usaste las ${CuotasDelAsistente.CONSULTAS_POR_DIA} consultas de hoy con el asistente en línea.",
            "Puedes seguir con el modo guiado, sin límite.",
            "El límite se reinicia a la medianoche, hora de Mazatlán.",
        )
        MotivoCuotaAgotada.FALLOS -> conDescargo(
            "El asistente en línea tuvo ${CuotasDelAsistente.FALLOS_POR_DIA} fallos hoy y se pausó hasta mañana.",
            "Puedes seguir con el modo guiado, sin límite.",
            "El límite se reinicia a la medianoche, hora de Mazatlán.",
        )
    }

    fun respuestaInvalidaDelModelo(): TextoDeRespuesta = conDescargo(
        "No pude entender bien tu pregunta.",
        "Puedes usar el modo guiado para simular un gasto o resolver una fecha.",
    )

    private fun fecha(f: FechaResuelta): TextoDeRespuesta {
        val dist = when (f.mesesDesdeHoy) {
            0 -> "El mes que preguntas es este mes: ${FormatoMexicano.mes(f.mes)}."
            1 -> "El mes que preguntas es ${FormatoMexicano.mes(f.mes)}, a 1 mes de calendario de hoy."
            else -> "El mes que preguntas es ${FormatoMexicano.mes(f.mes)}, a ${f.mesesDesdeHoy} meses de calendario de hoy."
        }
        return conDescargo(
            "Hoy es ${FormatoMexicano.fecha(f.hoy)}.",
            dist,
            "Los meses se cuentan por calendario, no por 30 días.",
        )
    }

    private fun simulacion(s: ResultadoSimulacion): TextoDeRespuesta {
        val cuando = if (s.fecha.mesesDesdeHoy == 0) {
            "este mes (${FormatoMexicano.mes(s.fecha.mes)})"
        } else {
            "en ${FormatoMexicano.mes(s.fecha.mes)}"
        }
        val primera = "Si gastas ${FormatoMexicano.pesos(s.importe)} $cuando, tus activos líquidos pasarían de " +
            "${FormatoMexicano.pesos(s.liquidoActual)} a ${FormatoMexicano.pesos(s.liquidoDespues)}."
        val segunda = when {
            s.liquidoNegativo ->
                "Eso es más de lo que tienes hoy en activos líquidos: te faltarían ${FormatoMexicano.pesos(s.liquidoDespues.negate())}."
            s.reservaEmergencia.signum() == 0 ->
                "No tienes una reserva de emergencia marcada; te quedarían ${FormatoMexicano.pesos(s.liquidoDespues)} líquidos."
            s.tocaReserva ->
                "Quedarías por debajo de tu reserva de emergencia (${FormatoMexicano.pesos(s.reservaEmergencia)}): " +
                    "usarías ${FormatoMexicano.pesos(s.reservaEmergencia - s.liquidoDespues)} de ella."
            s.liquidoDespues.compareTo(s.reservaEmergencia) == 0 ->
                "Quedarías justo en el nivel de tu reserva de emergencia (${FormatoMexicano.pesos(s.reservaEmergencia)})."
            else ->
                "Seguirías por encima de tu reserva de emergencia (${FormatoMexicano.pesos(s.reservaEmergencia)})."
        }
        val lineas = mutableListOf(
            primera,
            segunda,
            "Es una simulación con los saldos de hoy: no es un análisis ni una recomendación.",
        )
        if (s.avisoFuerte) {
            lineas += "Aviso: ese mes queda a ${s.fecha.mesesDesdeHoy} meses de hoy; tus saldos de entonces pueden ser muy " +
                "distintos de los actuales, así que toma la cifra solo como referencia."
        }
        return TextoDeRespuesta(lineas, s.supuestos.map { it.mensaje }, DESCARGO)
    }

    private fun rechazo(r: RespuestaDeHerramienta.Rechazada): TextoDeRespuesta = when (r.motivo) {
        MotivoHerramientaRechazada.IMPORTE_INVALIDO -> conDescargo("El importe debe ser mayor que cero.")
        MotivoHerramientaRechazada.SIN_SALDOS -> conDescargo(
            "Aún no hay saldos declarados en la app, así que no puedo simular.",
            "Captura tus activos líquidos y vuelve a intentarlo.",
        )
        MotivoHerramientaRechazada.FECHA_NO_RESUELTA -> when (r.motivoDeFecha) {
            MotivoFechaNoResuelta.MES_INVALIDO -> conDescargo("Esa fecha no es válida.")
            MotivoFechaNoResuelta.MES_PASADO -> conDescargo("Solo puedo simular de este mes en adelante.")
            MotivoFechaNoResuelta.FUERA_DE_HORIZONTE -> conDescargo(
                "Solo puedo simular hasta ${ParametrosAsistente.HORIZONTE_MAXIMO_MESES} meses a partir de hoy.",
            )
            null -> conDescargo("No pude resolver la fecha.")
        }
    }

    private fun conDescargo(vararg lineas: String) = TextoDeRespuesta(lineas.toList(), emptyList(), DESCARGO)

    companion object {
        const val DESCARGO = "Información educativa y general; no es asesoría financiera personalizada."
    }
}
