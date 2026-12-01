package com.finsana.app.asistente

import com.finsana.finanzas.domain.TextoDeRespuesta

/**
 * TEXTOS PROVISIONALES (decisión del usuario: se usan provisionales para la prueba) de los avisos que no existen en el núcleo. Se revisan y se fijan
 * con pruebas en el bloque 4.6; están aquí solo para que el cableado del bloque 4.3 compile y funcione. Educativos y generales: nunca asesoría.
 */
object AvisosProvisionales : AvisosDelAsistente {
    private const val DESCARGO = "Información educativa y general; no es asesoría financiera personalizada."

    private fun texto(vararg lineas: String) = TextoDeRespuesta(lineas.toList(), emptyList(), DESCARGO)

    override fun sesionVencida() = texto(
        "Tu sesión venció.",
        "Cierra sesión y vuelve a entrar para usar el asistente en línea. Mientras tanto puedes usar el modo guiado.",
    )

    override fun sinConexion() = texto(
        "No hay conexión con el servicio del asistente.",
        "Revisa tu conexión o usa el modo guiado, que funciona sin conexión.",
    )

    override fun servicioNoDisponible() = texto(
        "El asistente en línea no está disponible en este momento.",
        "Intenta más tarde o usa el modo guiado.",
    )

    override fun caracteresNoPermitidos() = texto(
        "Tu mensaje contiene caracteres que no se pueden enviar.",
        "Escríbelo de nuevo con texto normal.",
    )
}
