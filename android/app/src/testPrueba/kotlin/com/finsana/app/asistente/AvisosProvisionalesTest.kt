package com.finsana.app.asistente

import com.finsana.finanzas.domain.TextoDeRespuesta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bloque 4.6: fija cada texto de los avisos del chat (siguen siendo provisionales, pero ya no cambian sin que una prueba lo note). */
class AvisosProvisionalesTest {
    private val avisos = AvisosProvisionales

    private fun unido(t: TextoDeRespuesta) = t.lineas.joinToString(" ")

    @Test
    fun sesion_vencida_exacto() {
        assertEquals(
            listOf(
                "Tu sesión venció.",
                "Cierra sesión y vuelve a entrar para usar el asistente en línea. Mientras tanto, el modo guiado sigue disponible.",
            ),
            avisos.sesionVencida().lineas,
        )
    }

    @Test
    fun sin_conexion_exacto() {
        assertEquals(
            listOf("No hay conexión con el asistente en línea.", "Revisa tu conexión e intenta de nuevo. El modo guiado funciona sin conexión."),
            avisos.sinConexion().lineas,
        )
    }

    @Test
    fun servicio_no_disponible_exacto() {
        assertEquals(
            listOf("El asistente en línea no está disponible por ahora.", "Intenta de nuevo más tarde. Mientras tanto, el modo guiado sigue disponible."),
            avisos.servicioNoDisponible().lineas,
        )
    }

    @Test
    fun limite_de_uso_exacto() {
        assertEquals(
            listOf("El asistente en línea alcanzó un límite de uso.", "Vuelve a intentarlo más tarde. Mientras tanto, el modo guiado sigue disponible."),
            avisos.limiteDeUso().lineas,
        )
    }

    @Test
    fun caracteres_no_permitidos_exacto() {
        assertEquals(
            listOf("Tu mensaje tiene caracteres que no se pueden enviar.", "Escríbelo de nuevo usando solo letras, números y signos de puntuación normales."),
            avisos.caracteresNoPermitidos().lineas,
        )
    }

    @Test
    fun los_cuatro_avisos_de_canal_mencionan_el_modo_guiado_una_vez_y_el_de_caracteres_no() {
        for (t in listOf(avisos.sesionVencida(), avisos.sinConexion(), avisos.servicioNoDisponible(), avisos.limiteDeUso())) {
            assertEquals(1, Regex("modo guiado").findAll(unido(t)).count())
        }
        assertFalse(unido(avisos.caracteresNoPermitidos()).contains("modo guiado", ignoreCase = true))
    }

    @Test
    fun el_descargo_es_exactamente_este() {
        assertEquals("Información educativa y general; no es asesoría financiera personalizada.", AvisosProvisionales.DESCARGO)
    }

    @Test
    fun todos_llevan_el_descargo_sin_supuestos_ni_cifras() {
        val todos = listOf(avisos.sesionVencida(), avisos.sinConexion(), avisos.servicioNoDisponible(), avisos.limiteDeUso(), avisos.caracteresNoPermitidos())
        for (t in todos) {
            assertEquals(AvisosProvisionales.DESCARGO, t.descargo)
            assertTrue(t.supuestos.isEmpty())
            assertFalse(unido(t).any { it.isDigit() })
            assertTrue(t.lineas.isNotEmpty() && t.lineas.all { it.isNotBlank() })
        }
    }
}
