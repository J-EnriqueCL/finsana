package com.finsana.app

import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.ControlDenegarTodo
import com.finsana.app.prueba.TransporteUrlConnection
import com.finsana.app.sesion.VarianteComercial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** S1: la variante comercial declara su configuración PROPIA, restrictiva, sin ganchos de simulación y con textos neutros. */
class ConfiguracionAccesoComercialTest {

    @Test
    fun `la comercial deniega todo en el singleton heredado y no reutiliza el control permisivo de la app personal`() {
        val control = ConfiguracionAcceso.control()
        assertSame(ControlDenegarTodo, control)
        assertNotSame(ControlAbierto, control)
        for ((metodo, ruta) in listOf("GET" to "/activos", "POST" to "/deudas", "GET" to "/contexto", "GET" to "/respaldo/estado", "GET" to "/no-existe")) {
            assertFalse("$metodo $ruta", control.permite(Solicitud("n1", metodo, ruta, emptyMap(), null)))
        }
    }

    @Test
    fun `la variante de la configuracion es la comercial`() {
        assertSame(VarianteComercial, ConfiguracionAcceso.variante())
    }

    @Test
    fun `el transporte es siempre el real y la variante no tiene gancho de simulacion`() {
        assertTrue(VarianteComercial.transporte() is TransporteUrlConnection)
        val clases = generateSequence<Class<*>>(VarianteComercial.javaClass) { it.superclass }.toList()
        val campos = clases.flatMap { c -> c.declaredFields.map { it.name } + c.declaredMethods.map { it.name } }
        assertFalse("sin gancho de transporte simulado: $campos", campos.any { it.contains("transporteDePrueba", ignoreCase = true) })
    }

    @Test
    fun `los textos son neutros y no hay barra tecnica`() {
        val t = VarianteComercial.textos
        assertNull(t.barraTecnica)
        assertEquals("Acceso", t.tituloAcceso)
        for (texto in listOf(t.tituloAcceso, t.descripcionAcceso)) {
            assertFalse(texto, texto.contains("prueba", ignoreCase = true) || texto.contains("técnic", ignoreCase = true) || texto.contains("UID"))
        }
    }

    @Test
    fun `la lista de rutas de la comercial es la suya`() {
        assertSame(com.finsana.app.cuentas.ControlRestrictivoComercial.control, VarianteComercial.control)
    }
}
