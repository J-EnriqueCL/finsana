package com.finsana.app.apariencia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Contraste WCAG AA de las pantallas nativas, en claro y en oscuro, y elección según la apariencia guardada. */
class ColoresNativosTest {

    private fun luminancia(color: Int): Double {
        fun canal(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * canal(color shr 16 and 0xFF) + 0.7152 * canal(color shr 8 and 0xFF) + 0.0722 * canal(color and 0xFF)
    }

    private fun contraste(a: Int, b: Int): Double {
        val l = listOf(luminancia(a), luminancia(b)).sortedDescending()
        return (l[0] + 0.05) / (l[1] + 0.05)
    }

    @Test
    fun `el texto llega a 4,5 a 1 en claro y en oscuro`() {
        for (k in listOf(ColoresNativos.CLARO, ColoresNativos.OSCURO)) {
            for ((nombre, a, b) in listOf(
                Triple("texto/fondo", k.texto, k.fondo), Triple("texto/superficie", k.texto, k.superficie), Triple("suave/fondo", k.suave, k.fondo),
                Triple("suave/superficie", k.suave, k.superficie), Triple("primario/fondo", k.primario, k.fondo), Triple("primario/superficie", k.primario, k.superficie),
                Triple("texto del botón", k.primarioTexto, k.primario), Triple("peligro/fondo", k.peligro, k.fondo),
            )) assertTrue("oscuro=${k.oscuro} $nombre ${contraste(a, b)}", contraste(a, b) >= 4.5)
        }
    }

    @Test
    fun `la apariencia guardada manda y «sistema» sigue al teléfono`() {
        assertEquals(ColoresNativos.CLARO, ColoresNativos.elegir("claro", sistemaOscuro = true))
        assertEquals(ColoresNativos.OSCURO, ColoresNativos.elegir("oscuro", sistemaOscuro = false))
        assertEquals(ColoresNativos.OSCURO, ColoresNativos.elegir("sistema", sistemaOscuro = true))
        assertEquals(ColoresNativos.CLARO, ColoresNativos.elegir("sistema", sistemaOscuro = false))
    }
}
