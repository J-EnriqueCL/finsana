package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/**
 * Una respuesta del asistente lista para mostrar. Están aprobados los textos de la viabilidad de un gasto, el de «fuera de lista» y el de
 * «no pude entender»; los demás siguen **provisionales** (`docs/asistente-chat.md`).
 *
 * @property lineas el cuerpo: 3 a 5 líneas en una respuesta con resultado; 1 a 4 en un aviso o rechazo.
 * @property supuestos lista aparte, solo en las simulaciones y proyecciones.
 * @property descargo siempre presente.
 * @property pideCosto el mes (ya resuelto) para el que falta indicar el costo; `null` si la respuesta no lo pide.
 */
data class TextoDeRespuesta(val lineas: List<String>, val supuestos: List<String>, val descargo: String, val pideCosto: YearMonth? = null) {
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
        is RespuestaDeHerramienta.ViabilidadEvaluada -> viabilidad(respuesta.resultado)
        is RespuestaDeHerramienta.Rechazada -> rechazo(respuesta)
    }

    fun fueraDeLista(): TextoDeRespuesta = conDescargo(
        "Solo puedo ayudarte con lo que está en la lista:",
        "• Ver si un gasto o un plan cabría en un mes, con tus meses cerrados.",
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
        "Puedes usar el modo guiado para ver si un gasto cabría, simular un gasto o resolver una fecha.",
    )

    /** La pregunta no dice para cuándo es ([ReconocedorDeFecha]): la pantalla pone los botones de mes tras esta línea. Texto **provisional**. */
    fun faltaFecha(): TextoDeRespuesta = conDescargo("¿Para qué mes es?")

    // ---- «Entendí…» (textos en borrador, `docs/asistente-entendi-propuesta.md`) --------------------------------------------------------
    // Muestra SIEMPRE el importe y el mes: si uno no existe, lo dice.

    fun origenDelMes(dicha: FechaReconocida, hoy: YearMonth): String = when (dicha.forma) {
        FormaDeFecha.CANTIDAD_DE_MESES -> "Mes: escribiste «${dicha.fragmento}»; contado desde ${FormatoMexicano.mes(hoy)}."
        FormaDeFecha.ESTE_MES, FormaDeFecha.MES_SIGUIENTE, FormaDeFecha.MES_Y_ANIO -> "Mes: escribiste «${dicha.fragmento}»."
    }

    fun mesElegido(): String = "Mes: lo elegiste tú."

    fun entendido(
        solicitud: SolicitudDeHerramienta,
        mes: YearMonth,
        origen: String?,
        respuesta: TextoDeRespuesta,
        extraccion: ResultadoExtraccion.Enmascarada?,
        dichas: List<FechaReconocida>,
    ): Entendido {
        val nombre = FormatoMexicano.mes(mes)
        val importe = importeDe(solicitud)
        val frase = when (solicitud) {
            is SolicitudDeHerramienta.ViabilidadDeGasto -> solicitud.importe
                ?.let { "Entendí: ver si cabe un gasto de ${FormatoMexicano.pesos(it)} en $nombre." }
                ?: "Entendí: ver cuánto hay disponible para un gasto en $nombre. Importe: no lo indicaste."
            is SolicitudDeHerramienta.SimularGasto -> "Entendí: simular un gasto de ${FormatoMexicano.pesos(solicitud.importe)} en $nombre."
            is SolicitudDeHerramienta.ResolverFecha -> when (val e = solicitud.expresion) {
                is ExpresionDeFecha.EnMeses -> "Entendí: saber qué mes es ${dentroDe(e.meses)}: $nombre. Importe: ninguno."
                is ExpresionDeFecha.MesCalendario -> "Entendí: revisar la fecha $nombre. Importe: ninguno."
            }
        }
        val lineas = listOfNotNull(frase, origen) + detalles(importe, extraccion, dichas)
        return Entendido(opcionDe(solicitud), importe, mes, lineas, lugarDelBloque(respuesta))
    }

    fun entendidoSinMes(
        solicitud: SolicitudDeHerramienta,
        hoy: YearMonth,
        variosMeses: Boolean,
        extraccion: ResultadoExtraccion.Enmascarada,
        dichas: List<FechaReconocida>,
    ): Entendido {
        val importe = importeDe(solicitud)
        val accion = when (solicitud) {
            is SolicitudDeHerramienta.ViabilidadDeGasto -> importe
                ?.let { "ver si cabe un gasto de ${FormatoMexicano.pesos(it)}." }
                ?: "ver cuánto hay disponible para un gasto. Importe: no lo indicaste."
            is SolicitudDeHerramienta.SimularGasto -> "simular un gasto de ${FormatoMexicano.pesos(solicitud.importe)}."
            is SolicitudDeHerramienta.ResolverFecha -> "saber qué mes es. Importe: ninguno."
        }
        val lineas = listOfNotNull(
            "Entendí: $accion Mes: falta. Elegirlo no gasta otra consulta.",
            "Tu pregunta menciona más de un mes.".takeIf { variosMeses },
        ) + detalles(importe, extraccion, dichas)
        val opciones = listOf("Este mes", "El mes que entra", "En 2 meses").mapIndexed { i, rotulo ->
            val mes = hoy.plusMonths(i.toLong())
            OpcionDeMes("$rotulo · ${FormatoMexicano.mes(mes)}", mes)
        }
        return Entendido(opcionDe(solicitud), importe, null, lineas, 1, opciones)
    }

    /** Importes de más o sin usar, y cómo indicar dinero cuando un número se leyó como año. */
    private fun detalles(importe: BigDecimal?, extraccion: ResultadoExtraccion.Enmascarada?, dichas: List<FechaReconocida>): List<String> {
        if (extraccion == null) return emptyList()
        val cuantos = extraccion.marcadores.size
        val sobreImportes = when {
            importe != null && cuantos > 1 -> "Tu pregunta tenía $cuantos importes; usé ${FormatoMexicano.pesos(importe)}."
            importe == null && cuantos == 1 -> "Escribiste un importe que no usé."
            importe == null && cuantos > 1 -> "Escribiste importes que no usé."
            else -> null
        }
        val sinFechas = dichas.fold(extraccion.textoSeguro) { texto, f -> texto.replace(f.fragmento, " ") }
        return listOfNotNull(sobreImportes, AYUDA_DINERO.takeIf { ANIO_SUELTO.containsMatchIn(sinFechas) })
    }

    /** Tras cuántas líneas va el bloque: sin separar el veredicto de su advertencia, ni la pregunta del costo de su botón. */
    private fun lugarDelBloque(r: TextoDeRespuesta): Int = when {
        r.pideCosto != null -> r.lineas.indexOfFirst { it.startsWith("¿") } + 1
        r.lineas.getOrNull(1) == ADVERTENCIA_ESTIMACION -> 2
        else -> 1
    }

    private fun dentroDe(meses: Int): String = when (meses) {
        0 -> "este mes"
        1 -> "dentro de 1 mes"
        else -> "dentro de $meses meses"
    }

    private fun importeDe(solicitud: SolicitudDeHerramienta): BigDecimal? = when (solicitud) {
        is SolicitudDeHerramienta.ResolverFecha -> null
        is SolicitudDeHerramienta.SimularGasto -> solicitud.importe
        is SolicitudDeHerramienta.ViabilidadDeGasto -> solicitud.importe
    }

    private fun opcionDe(solicitud: SolicitudDeHerramienta): OpcionDeMenu = when (solicitud) {
        is SolicitudDeHerramienta.ResolverFecha -> OpcionDeMenu.RESOLVER_FECHA
        is SolicitudDeHerramienta.SimularGasto -> OpcionDeMenu.SIMULAR_GASTO
        is SolicitudDeHerramienta.ViabilidadDeGasto -> OpcionDeMenu.VIABILIDAD_GASTO
    }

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

    // ---- viabilidad de un gasto (textos aprobados el 2026-12-04) --------------------------------------------------------------------

    private fun viabilidad(r: ResultadoViabilidad): TextoDeRespuesta {
        val mes = FormatoMexicano.mes(r.fecha.mes)
        return when (r) {
            is ResultadoViabilidad.SinSaldos -> conDescargo(
                "Para proyectar $mes necesito tus saldos, y aún no hay ninguno declarado.",
                "Captura tus activos líquidos y vuelve a intentarlo.",
            )
            is ResultadoViabilidad.HistorialInsuficiente -> conDescargo(
                "Todavía no puedo proyectar $mes: necesito al menos ${ParametrosViabilidad.MESES_MINIMOS} meses seguidos cerrados " +
                    "y tienes ${r.mesesCerrados}.",
                "Falta cerrar: ${enumerar(r.mesesPorCerrar.map(FormatoMexicano::mes))}. Cierra un mes solo cuando su captura esté completa.",
                "Mientras tanto, «Simular un gasto» muestra cómo quedaría tu dinero líquido con los saldos de hoy; " +
                    "eso no indica si el gasto cabría.",
            )
            is ResultadoViabilidad.SinIngresos -> conDescargo(
                "Todavía no puedo proyectar $mes: en tus ${r.mesesCerrados} meses cerrados no hay ingresos registrados.",
                "Sin ese dato no doy un resultado. Revisa que la captura de esos meses esté completa.",
            )
            is ResultadoViabilidad.Proyectada -> proyeccion(r, mes)
        }
    }

    private fun proyeccion(r: ResultadoViabilidad.Proyectada, mes: String): TextoDeRespuesta {
        val prudente = FormatoMexicano.pesos(r.disponiblePrudente)
        val tipico = FormatoMexicano.pesos(r.disponibleTipico)
        val disponible = "Disponible estimado hasta $mes, sin tocar tu reserva: $prudente en un escenario prudente y $tipico en uno típico."
        val lineas = mutableListOf<String>()
        val importe = r.importe
        if (importe == null) {
            lineas += disponible
            if (r.disponibleTipico.signum() <= 0) {
                lineas += "Con tus datos, hoy no hay dinero disponible fuera de tu reserva para este gasto."
            }
            lineas += "¿Cuánto calculas que costará? Indica el costo para ver si cabría."
        } else {
            val gasto = "${FormatoMexicano.pesos(importe)} en $mes"
            when (checkNotNull(r.veredicto)) {
                VeredictoDeViabilidad.CABE -> {
                    lineas += "Con tus datos, este gasto cabría: $gasto, sin tocar tu reserva de emergencia."
                    lineas += disponible
                    lineas += "En el escenario prudente quedarían ${FormatoMexicano.pesos(r.disponiblePrudente - importe)} después del gasto."
                }
                VeredictoDeViabilidad.CABE_CON_AJUSTES -> {
                    lineas += "Con tus datos, este gasto cabría solo con ajustes: $gasto."
                    lineas += disponible
                    lineas += if (importe <= r.disponibleTipico) {
                        "Cabe en el escenario típico, pero en el prudente faltarían " +
                            "${FormatoMexicano.pesos(importe - r.disponiblePrudente)}."
                    } else {
                        "En el escenario típico faltarían ${FormatoMexicano.pesos(importe - r.disponibleTipico)}: habría que recortar " +
                            "al menos eso del gasto no esencial (estimado hasta ese mes: ${FormatoMexicano.pesos(r.noEsencialEstimado)})."
                    }
                }
                VeredictoDeViabilidad.NO_CABE -> {
                    lineas += "Con tus datos, este gasto no cabría sin tocar tu reserva de emergencia: $gasto."
                    lineas += disponible
                    val falta = FormatoMexicano.pesos(importe - r.disponibleTipico - r.recortable)
                    lineas += if (r.recortable.signum() == 0) {
                        "No hay gasto no esencial estimado que recortar: en el escenario típico faltarían $falta."
                    } else {
                        "Aun recortando la mitad del gasto no esencial estimado (${FormatoMexicano.pesos(r.recortable)}), " +
                            "faltarían $falta."
                    }
                }
            }
        }
        val m = r.mesPreguntado
        lineas += "Para $mes, en un escenario típico estimo ingresos de ${FormatoMexicano.pesos(m.ingresosTipico)}, gastos de " +
            "${FormatoMexicano.pesos(m.gastosTipico)} (${FormatoMexicano.pesos(m.gastoEstable)} en categorías que se repiten casi igual) " +
            "y cuotas de deuda de ${FormatoMexicano.pesos(r.cuotasPrevistas)}."
        val motivos = r.motivosDeConfianza.joinToString("") { "; " + motivo(it, r) }
        lineas += "Confianza ${r.confianza.name.lowercase(Locale.ROOT)}: ${r.mesesUsados} meses cerrados seguidos, de " +
            "${FormatoMexicano.mes(r.desde)} a ${FormatoMexicano.mes(r.hasta)}$motivos. Saldos del ${FormatoMexicano.fecha(r.saldoDesde)}."
        // Segunda línea, junto al titular: la advertencia se lee sin desplazarse y nunca va en una parte plegada.
        lineas.add(1, ADVERTENCIA_ESTIMACION)
        return TextoDeRespuesta(lineas, r.supuestos.map { it.mensaje }, DESCARGO, pideCosto = if (importe == null) r.fecha.mes else null)
    }

    private fun motivo(m: MotivoDeConfianza, r: ResultadoViabilidad.Proyectada): String = when (m) {
        MotivoDeConfianza.VARIACION_ALTA -> "tus ingresos y gastos cambian mucho de un mes a otro"
        MotivoDeConfianza.SALDO_ANTIGUO -> "hay saldos sin actualizar desde hace más de ${ParametrosViabilidad.DIAS_SALDO_ANTIGUO} días"
        MotivoDeConfianza.HORIZONTE_LARGO -> "ese mes queda a ${r.fecha.mesesDesdeHoy} meses de hoy"
    }

    /** «a», «a y b», «a, b y c». */
    private fun enumerar(partes: List<String>): String =
        if (partes.size < 2) partes.joinToString() else partes.dropLast(1).joinToString(", ") + " y " + partes.last()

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
        const val ADVERTENCIA_ESTIMACION = "Es una estimación con tu historial: no es un análisis ni una garantía."

        const val AYUDA_DINERO =
            "Para indicar dinero, escribe «pesos» o \$ (por ejemplo, «2027 pesos» o «\$2027»); sin eso, un número como 2027 puede leerse como año."

        private val ANIO_SUELTO = Regex("""\b20\d{2}\b""")

        const val DESCARGO = "Información educativa y general; no es asesoría financiera personalizada."
    }
}
