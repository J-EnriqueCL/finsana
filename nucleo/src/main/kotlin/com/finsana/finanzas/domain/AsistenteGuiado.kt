package com.finsana.finanzas.domain

import java.math.BigDecimal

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
}
