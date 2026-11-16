package com.finsana.app

import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Solicitud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La variante prueba declara su control APARTE del de la app personal. En la etapa 1 es transitorio y permisivo (la sesión real aún no
 * está integrada); lo importante es que NO sea `ControlAbierto` por herencia u olvido. En la etapa 2 estas pruebas se reemplazan por las
 * del control restrictivo basado en sesión.
 */
class ConfiguracionAccesoPruebaTest {

    @Test
    fun `prueba declara su propio control transitorio y no reutiliza el de la app personal`() {
        val control = ConfiguracionAcceso.control()
        assertSame(ControlTransitorioPrueba, control)
        assertNotSame("prueba no comparte el control permisivo de la app personal", ControlAbierto, control)
        assertEquals("ControlTransitorioPrueba", control.javaClass.simpleName)
    }

    @Test
    fun `el control transitorio de prueba es permisivo solo mientras no exista la sesion real`() {
        // Documenta el estado de la etapa 1: deja pasar todo. Cuando se integre la sesión, este test debe sustituirse por uno restrictivo.
        assertTrue(ControlTransitorioPrueba.permite(Solicitud("n1", "GET", "/patrimonio", emptyMap(), null)))
    }
}
