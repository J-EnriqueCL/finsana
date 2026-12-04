package com.finsana.app.sesion

import com.finsana.app.ConfiguracionAcceso
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.app.prueba.TransporteHttp
import com.finsana.app.prueba.TransporteUrlConnection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S1: `prueba` conserva AL CARÁCTER lo que tenía escrito antes de pasar a un objeto de variante (los guiones e2e dependen de estos textos), su lista de
 * rutas y el gancho de simulación de las autopruebas.
 */
class VariantePruebaTest {

    @After
    fun limpiar() {
        VariantePrueba.transporteDePrueba = null
    }

    @Test
    fun `la configuracion de prueba declara la variante de prueba`() {
        assertSame(VariantePrueba, ConfiguracionAcceso.variante())
    }

    @Test
    fun `los textos de prueba son exactamente los de siempre`() {
        val t = VariantePrueba.textos
        assertEquals("Acceso (prueba técnica)", t.tituloAcceso)
        assertEquals(
            "Inicia sesión para abrir tus datos de esta cuenta en este dispositivo. Es la variante de prueba: la sesión solo vive en memoria, " +
                "no se conecta con tu app normal y cada cuenta usa su propia base en este teléfono.",
            t.descripcionAcceso,
        )
        assertEquals("ID técnico de la base: abcd1234 (verificación; no es tu UID)", t.barraTecnica!!("abcd1234"))
    }

    @Test
    fun `la lista de rutas es la de prueba, restrictiva`() {
        assertSame(ControlRestrictivoPrueba.control, VariantePrueba.control)
    }

    @Test
    fun `prueba solo declara las capacidades asistente, sugerencia y disenoNuevo (sin capacidades del alcance B ni complementos de derecho)`() {
        assertEquals(listOf("asistente", "sugerencia", "disenoNuevo"), VariantePrueba.capacidades)
        assertTrue(VariantePrueba.disenoNuevo)
        // Los complementos de `prueba` son los de siempre (archivos rechazados, sin rutas de más, puerta siempre abierta): lo comprueban las autopruebas y el e2e de prueba.
        assertSame(com.finsana.app.api.PuertaDeAnalisis.SIEMPRE_ABIERTA, com.finsana.app.cuentas.ComplementosDeCuenta.NINGUNO.puerta)
        assertTrue(com.finsana.app.cuentas.ComplementosDeCuenta.NINGUNO.rutas.isEmpty())
        assertSame(com.finsana.app.cuentas.ArchivosRechazados, com.finsana.app.cuentas.ComplementosDeCuenta.NINGUNO.archivos)
    }

    @Test
    fun `el transporte es el real salvo que las autopruebas instalen el simulado`() {
        assertNull(VariantePrueba.transporteDePrueba)
        assertTrue(VariantePrueba.transporte() is TransporteUrlConnection)
        val falso = object : TransporteHttp by TransporteUrlConnection() {}
        VariantePrueba.transporteDePrueba = falso
        assertSame(falso, VariantePrueba.transporte())
        assertNotNull(VariantePrueba.transporteDePrueba)
    }
}
