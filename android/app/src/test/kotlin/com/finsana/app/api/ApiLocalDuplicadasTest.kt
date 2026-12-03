package com.finsana.app.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** B2: el router rechaza al construirse dos rutas con el mismo método y la misma plantilla (antes tomaba en silencio la primera). */
class ApiLocalDuplicadasTest {

    private val reloj = Clock.fixed(Instant.parse("2026-11-03T19:00:00Z"), ZoneId.of("America/Mazatlan"))
    private fun ruta(metodo: String, plantilla: String, estado: Int = 200) = Ruta(metodo, plantilla) { Respuesta(estado) }
    private fun solicitud(metodo: String, ruta: String) = Solicitud("n1", metodo, ruta, emptyMap(), null)

    @Test
    fun `un par repetido de metodo y plantilla se rechaza y el mensaje lo nombra`() {
        try {
            ApiLocal(listOf(ruta("GET", "/a"), ruta("GET", "/b"), ruta("GET", "/a", 201)), ControlAbierto)
            fail("debía rechazar la ruta duplicada")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message, e.message!!.contains("GET /a"))
        }
    }

    @Test
    fun `rutas unicas se aceptan, aunque compartan plantilla con otro metodo o metodo con otra plantilla`() {
        val api = ApiLocal(listOf(ruta("GET", "/a"), ruta("PUT", "/a", 204), ruta("GET", "/b"), ruta("GET", "/c/{id}")), ControlAbierto)
        assertEquals(200, api.manejar(solicitud("GET", "/a")).estado)
        assertEquals(204, api.manejar(solicitud("PUT", "/a")).estado)
        assertEquals(200, api.manejar(solicitud("GET", "/c/7")).estado)
    }

    @Test
    fun `una lista vacia y las rutas basicas reales no tienen duplicados`() {
        ApiLocal(emptyList(), ControlAbierto)
        ApiLocal(rutasBasicas(reloj, "t"), ControlAbierto)
    }

    @Test
    fun `dos plantillas distintas con segmentos variables no se consideran la misma ruta`() {
        ApiLocal(listOf(ruta("GET", "/x/{id}"), ruta("GET", "/x/{mes}/y")), ControlAbierto)
    }

    @Test
    fun `la plantilla de una ruta es visible`() {
        assertEquals("/periodos/{mes}/cerrar", ruta("POST", "/periodos/{mes}/cerrar").plantilla)
    }
}
