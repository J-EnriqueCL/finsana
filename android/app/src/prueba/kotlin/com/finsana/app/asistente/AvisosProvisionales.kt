package com.finsana.app.asistente

import com.finsana.finanzas.domain.TextoDeRespuesta

/**
 * TEXTOS de los avisos del chat que no existen en el núcleo (bloque 4.6). Siguen siendo PROVISIONALES para la prueba (decisión del usuario), pero ya están
 * fijados por pruebas (`AvisosProvisionalesTest`): cambiar una palabra obliga a tocar la prueba. Educativos y generales: nunca asesoría.
 *
 * Regla de diseño: los cuatro avisos que fallan por causas ajenas a lo que la persona escribió (sesión, conexión, servicio, límite de uso) remiten al
 * MODO GUIADO, y esa mención es exactamente la que la pantalla convierte en el botón «Usar el modo guiado». El aviso de caracteres no permitidos NO lo menciona: lo que
 * corrige la persona es su texto, no el canal. Ningún texto repite lo que la persona escribió.
 */
object AvisosProvisionales : AvisosDelAsistente {
    const val DESCARGO = "Información educativa y general; no es asesoría financiera personalizada."

    private fun texto(vararg lineas: String) = TextoDeRespuesta(lineas.toList(), emptyList(), DESCARGO)

    override fun sesionVencida() = texto(
        "Tu sesión venció.",
        "Cierra sesión y vuelve a entrar para usar el asistente en línea. Mientras tanto, el modo guiado sigue disponible.",
    )

    override fun sinConexion() = texto(
        "No hay conexión con el asistente en línea.",
        "Revisa tu conexión e intenta de nuevo. El modo guiado funciona sin conexión.",
    )

    override fun servicioNoDisponible() = texto(
        "El asistente en línea no está disponible por ahora.",
        "Intenta de nuevo más tarde. Mientras tanto, el modo guiado sigue disponible.",
    )

    override fun limiteDeUso() = texto(
        "El asistente en línea alcanzó un límite de uso.",
        "Vuelve a intentarlo más tarde. Mientras tanto, el modo guiado sigue disponible.",
    )

    override fun caracteresNoPermitidos() = texto(
        "Tu mensaje tiene caracteres que no se pueden enviar.",
        "Escríbelo de nuevo usando solo letras, números y signos de puntuación normales.",
    )
}
