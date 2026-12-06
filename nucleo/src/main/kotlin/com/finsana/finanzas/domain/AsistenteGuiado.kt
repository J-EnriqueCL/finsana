package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.time.YearMonth

/** Cuotas del asistente en línea (decisión del usuario, `docs/asistente-chat.md` §5). Las aplica el proxy; aquí solo dan los números a los textos. */
object CuotasDelAsistente {
    const val CONSULTAS_POR_DIA = 20
    const val FALLOS_POR_DIA = 5
}

enum class MotivoCuotaAgotada { CONSULTAS, FALLOS }

/** Una opción del menú guiado. Sin texto libre: el usuario elige y llena campos. */
enum class OpcionDeMenu(val titulo: String) {
    SIMULAR_GASTO("Simular un gasto"),
    RESOLVER_FECHA("Resolver una fecha"),
    VIABILIDAD_GASTO("¿Cabe un gasto?"),
}

/**
 * El asistente guiado: ejecuta una [SolicitudDeHerramienta] con la lista cerrada de herramientas y redacta la respuesta con
 * plantillas. Es el único camino de respuesta: lo usan el menú (variante local, cuota agotada) y la propuesta ya validada del
 * modelo. No lee ni escribe nada fuera de [HerramientasDeLectura], y no llama a ninguna red.
 */
class AsistenteGuiado(
    private val herramientas: HerramientasDeLectura,
    private val plantillas: PlantillasDeRespuesta,
) {

    fun menu(): List<OpcionDeMenu> = OpcionDeMenu.entries.toList()

    fun responder(solicitud: SolicitudDeHerramienta): TextoDeRespuesta =
        plantillas.redactar(herramientas.ejecutar(solicitud))

    fun simularGasto(importe: BigDecimal, expresion: ExpresionDeFecha): TextoDeRespuesta =
        responder(SolicitudDeHerramienta.SimularGasto(importe, expresion))

    fun resolverFecha(expresion: ExpresionDeFecha): TextoDeRespuesta =
        responder(SolicitudDeHerramienta.ResolverFecha(expresion))

    fun viabilidadDeGasto(importe: BigDecimal?, expresion: ExpresionDeFecha): TextoDeRespuesta =
        responder(SolicitudDeHerramienta.ViabilidadDeGasto(importe, expresion))

    fun fueraDeLista(): TextoDeRespuesta = plantillas.fueraDeLista()

    fun mensajeRechazado(motivo: MotivoRechazoMensaje): TextoDeRespuesta = plantillas.mensajeRechazado(motivo)

    fun cuotaAgotada(motivo: MotivoCuotaAgotada): TextoDeRespuesta = plantillas.cuotaAgotada(motivo)

    fun respuestaInvalidaDelModelo(): TextoDeRespuesta = plantillas.respuestaInvalidaDelModelo()

    fun faltaFecha(): TextoDeRespuesta = plantillas.faltaFecha()

    /**
     * Responde a una pregunta ESCRITA. El mes sale de lo que dice la pregunta ([ReconocedorDeFecha]), calculado con el reloj del teléfono, aunque
     * la propuesta diga otro. Sin ninguna fecha reconocida, o con dos meses distintos, no se calcula: se pide el mes. Al resolver una fecha, sin
     * una única fecha reconocida vale la propuesta.
     */
    fun entender(solicitud: SolicitudDeHerramienta, extraccion: ResultadoExtraccion.Enmascarada): RespuestaEntendida {
        val hoy = mesActual()
        val dichas = ReconocedorDeFecha.reconocer(extraccion.textoSeguro)
        val meses = dichas.map { mesDe(it.expresion, hoy) }.distinct()
        val dicha = dichas.firstOrNull().takeIf { meses.size == 1 }
        if (dicha == null && solicitud !is SolicitudDeHerramienta.ResolverFecha) {
            return RespuestaEntendida(faltaFecha(), plantillas.entendidoSinMes(solicitud, hoy, meses.size > 1, extraccion, dichas))
        }
        val usada = if (dicha == null) solicitud else solicitud.conFecha(dicha.expresion)
        val respuesta = responder(usada)
        val mes = mesDe(usada.fecha, hoy) ?: return RespuestaEntendida(respuesta, null)
        val origen = dicha?.let { plantillas.origenDelMes(it, hoy) }
        return RespuestaEntendida(respuesta, plantillas.entendido(usada, mes, origen, respuesta, extraccion, dichas))
    }

    /** Responde con un mes que la persona eligió con un botón. */
    fun entenderElegida(solicitud: SolicitudDeHerramienta): RespuestaEntendida {
        val respuesta = responder(solicitud)
        val mes = mesDe(solicitud.fecha, mesActual()) ?: return RespuestaEntendida(respuesta, null)
        return RespuestaEntendida(respuesta, plantillas.entendido(solicitud, mes, plantillas.mesElegido(), respuesta, null, emptyList()))
    }

    /** El mes de hoy en la zona de negocio, pedido por la única puerta de las herramientas (resolver «este mes» no lee saldos). */
    private fun mesActual(): YearMonth {
        val r = herramientas.ejecutar(SolicitudDeHerramienta.ResolverFecha(ExpresionDeFecha.EnMeses(0)))
        return YearMonth.from((r as RespuestaDeHerramienta.FechaDeterminada).fecha.hoy)
    }

    /** El mes de calendario de una expresión; `null` si no existe (un mes 13). No dice si se puede calcular. */
    private fun mesDe(expresion: ExpresionDeFecha, hoy: YearMonth): YearMonth? = when (expresion) {
        is ExpresionDeFecha.EnMeses -> hoy.plusMonths(expresion.meses.toLong())
        is ExpresionDeFecha.MesCalendario -> if (expresion.mes in 1..12) YearMonth.of(expresion.anio, expresion.mes) else null
    }
}
