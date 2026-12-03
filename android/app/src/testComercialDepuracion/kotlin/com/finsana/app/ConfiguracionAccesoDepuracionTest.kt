package com.finsana.app

import com.finsana.app.cuentas.ControlDenegarTodo
import com.finsana.app.cuentas.ControlRestrictivoComercial
import com.finsana.app.prueba.TransporteHttp
import com.finsana.app.prueba.TransporteUrlConnection
import com.finsana.app.sesion.GanchosDeDepuracion
import com.finsana.app.sesion.VarianteComercialDepuracion
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** El gemelo de depuración es la variante comercial completa con el gancho de simulación que solo existe aquí. */
class ConfiguracionAccesoDepuracionTest {

    @After
    fun limpiar() {
        GanchosDeDepuracion.transporteSimulado = null
    }

    @Test
    fun `la configuracion declara la variante de depuracion y deniega todo en el singleton heredado`() {
        assertSame(VarianteComercialDepuracion, ConfiguracionAcceso.variante())
        assertSame(ControlDenegarTodo, ConfiguracionAcceso.control())
        assertSame("la misma lista de rutas que la comercial", ControlRestrictivoComercial.control, VarianteComercialDepuracion.control)
        assertTrue(VarianteComercialDepuracion.capacidades.containsAll(listOf("exportacion", "derechos")))
    }

    @Test
    fun `el transporte es el real salvo que las autopruebas instalen el simulado`() {
        assertNull(GanchosDeDepuracion.transporteSimulado)
        assertTrue(VarianteComercialDepuracion.transporte() is TransporteUrlConnection)
        val falso = object : TransporteHttp by TransporteUrlConnection() {}
        GanchosDeDepuracion.transporteSimulado = falso
        assertSame(falso, VarianteComercialDepuracion.transporte())
    }
}
