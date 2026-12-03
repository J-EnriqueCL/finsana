package com.finsana.app.cuentas

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.Solicitud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B2: las pruebas de `EstadoDeAperturaTest` que dependen de la LISTA de rutas de la variante `prueba` (`ControlRestrictivoPrueba`). Se separaron para que
 * el resto se comparta con la variante comercial sin cambiar el cuerpo de ninguna prueba.
 */
class EstadoDeAperturaConListaTest {

    private val url = "/personalizacion/pospuesto"
    private fun s(metodo: String = "PUT", ruta: String = url, consulta: Map<String, String> = emptyMap(), cuerpo: Map<String, Any?>? = null) =
        Solicitud("n1", metodo, ruta, consulta, cuerpo)

    // ------------------------------------------------------------------------------------------------ control de la cuenta
    private fun apiDeCuenta(e: EstadoDeApertura, guardia: GuardiaDeCuenta) =
        ApiLocal(listOf(rutaPospuesto(e)), ControlDeCuenta(ControlRestrictivoPrueba.control, guardia))

    @Test
    fun `con la cuenta abierta el control restrictivo permite solo PUT`() {
        val e = EstadoDeApertura.nueva()
        val api = apiDeCuenta(e, GuardiaDeCuenta())
        assertEquals(204, api.manejar(s("PUT")).estado)
        for (metodo in listOf("GET", "POST", "PATCH", "DELETE")) assertEquals(metodo, 401, api.manejar(s(metodo)).estado)
        assertEquals("la ruta no admite variantes", 401, api.manejar(s("PUT", "$url/x")).estado)
    }

    @Test
    fun `con la cuenta bloqueada responde 401 sin ejecutar la ruta`() {
        val e = EstadoDeApertura.nueva()
        val guardia = GuardiaDeCuenta()
        val api = apiDeCuenta(e, guardia)
        guardia.bloquear()
        assertEquals(401, api.manejar(s()).estado)
        assertFalse(e.estaPospuesto)
    }

    @Test
    fun `con la cuenta cerrada responde 401 sin ejecutar la ruta`() {
        val e = EstadoDeApertura.nueva()
        val guardia = GuardiaDeCuenta()
        val api = apiDeCuenta(e, guardia)
        guardia.cerrar()
        assertEquals(401, api.manejar(s()).estado)
        assertFalse(e.estaPospuesto)
    }

    @Test
    fun `lo marcado antes de cerrar se descarta con la cuenta`() {
        val e = EstadoDeApertura.nueva()
        val guardia = GuardiaDeCuenta()
        val api = apiDeCuenta(e, guardia)
        assertEquals(204, api.manejar(s()).estado)
        assertTrue(e.estaPospuesto)
        guardia.cerrar()
        e.cerrar()
        assertFalse(e.estaPospuesto)
    }

    // ------------------------------------------------------------------------------------------------ registro y duplicados
    @Test
    fun `la ruta es la 38 de la lista permitida y su plantilla coincide con la del router`() {
        assertTrue(ControlRestrictivoPrueba.RUTAS_PERMITIDAS.contains("PUT" to url))
        assertEquals(38, ControlRestrictivoPrueba.RUTAS_PERMITIDAS.size)
        val r = rutaPospuesto(EstadoDeApertura.nueva())
        assertEquals("PUT", r.metodo)
        assertEquals(url, r.plantilla)
        assertEquals(RUTA_POSPUESTO, r.plantilla)
    }

    @Test
    fun `la ruta nueva no se solapa con ninguna plantilla de la lista permitida`() {
        val ejemplos = mapOf("{id}" to "42", "{mes}" to "2026-10")
        for ((metodo, plantilla) in ControlRestrictivoPrueba.RUTAS_PERMITIDAS) {
            if (metodo == "PUT" && plantilla == url) continue
            var ruta = plantilla
            ejemplos.forEach { (k, v) -> ruta = ruta.replace(k, v) }
            assertFalse("$metodo $plantilla", metodo == "PUT" && ruta == url)
        }
        val r = Ruta("PUT", "/perfil") { Respuesta.sinContenido() }
        assertNotNull(r.parametros("/perfil"))
        assertNull(r.parametros(url))
    }
}
