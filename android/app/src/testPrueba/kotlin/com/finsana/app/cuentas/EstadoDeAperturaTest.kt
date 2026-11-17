package com.finsana.app.cuentas

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.Solicitud
import com.finsana.app.sesion.CapacidadesWeb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** B2: estado en memoria por apertura, la ruta `PUT /personalizacion/pospuesto` y la capacidad que se inyecta. */
class EstadoDeAperturaTest {

    private val url = "/personalizacion/pospuesto"
    private fun s(metodo: String = "PUT", ruta: String = url, consulta: Map<String, String> = emptyMap(), cuerpo: Map<String, Any?>? = null) =
        Solicitud("n1", metodo, ruta, consulta, cuerpo)

    private fun apiDe(estado: EstadoDeApertura, control: com.finsana.app.api.ControlAcceso = ControlAbierto) = ApiLocal(listOf(rutaPospuesto(estado)), control)

    // ------------------------------------------------------------------------------------------------ el estado
    @Test
    fun `una apertura nueva empieza sin posponer y sin cerrar`() {
        val e = EstadoDeApertura.nueva()
        assertFalse(e.estaPospuesto)
        assertFalse(e.estaCerrado)
    }

    @Test
    fun `posponer es idempotente`() {
        val e = EstadoDeApertura.nueva()
        assertTrue(e.posponer())
        assertTrue(e.posponer())
        assertTrue(e.estaPospuesto)
    }

    @Test
    fun `cerrar vacia lo pospuesto, no admite cambios y es idempotente`() {
        val e = EstadoDeApertura.nueva()
        e.posponer()
        e.cerrar()
        e.cerrar()
        assertTrue(e.estaCerrado)
        assertFalse("una apertura cerrada nunca está pospuesta", e.estaPospuesto)
        assertFalse("ya no admite cambios", e.posponer())
        assertFalse(e.estaPospuesto)
    }

    @Test
    fun `cada apertura tiene su propio estado y una generacion distinta`() {
        val a = EstadoDeApertura.nueva()
        val b = EstadoDeApertura.nueva()
        assertNotEquals(a.generacion, b.generacion)
        a.posponer()
        assertFalse("lo pospuesto en una apertura no se comparte con otra", b.estaPospuesto)
    }

    @Test
    fun `es visible entre hilos con indicadores atomicos`() {
        val e = EstadoDeApertura.nueva()
        val hilo = Executors.newSingleThreadExecutor()
        try {
            val listo = CountDownLatch(1)
            hilo.execute { e.posponer(); listo.countDown() }
            assertTrue(listo.await(5, TimeUnit.SECONDS))
            assertTrue("el hilo que lee ve lo que escribió otro", e.estaPospuesto)
            hilo.submit { e.cerrar() }.get(5, TimeUnit.SECONDS)
            assertTrue(e.estaCerrado)
        } finally {
            hilo.shutdownNow()
        }
    }

    // ------------------------------------------------------------------------------------------------ la ruta
    @Test
    fun `sin cuerpo ni parametros responde 204 y marca el estado`() {
        val e = EstadoDeApertura.nueva()
        val r = apiDe(e).manejar(s())
        assertEquals(204, r.estado)
        assertNull(r.cuerpo)
        assertTrue(e.estaPospuesto)
    }

    @Test
    fun `repetida es idempotente, siempre 204`() {
        val e = EstadoDeApertura.nueva()
        val api = apiDe(e)
        repeat(3) { assertEquals(204, api.manejar(s()).estado) }
        assertTrue(e.estaPospuesto)
    }

    @Test
    fun `cualquier cuerpo se rechaza con 400 y no cambia el estado, tambien uno con UID o generacion`() {
        val e = EstadoDeApertura.nueva()
        val api = apiDe(e)
        for (cuerpo in listOf(emptyMap<String, Any?>(), mapOf("uid" to "otra"), mapOf("generacion" to 7, "pospuesto" to true), mapOf("x" to null))) {
            val r = api.manejar(s(cuerpo = cuerpo))
            assertEquals("$cuerpo", 400, r.estado)
            assertEquals("CUERPO_INVALIDO", (r.cuerpo as Map<*, *>)["codigo"])
        }
        assertFalse(e.estaPospuesto)
    }

    @Test
    fun `cualquier parametro de consulta se rechaza con 400 y no cambia el estado`() {
        val e = EstadoDeApertura.nueva()
        val api = apiDe(e)
        for (consulta in listOf(mapOf("uid" to "otra"), mapOf("generacion" to "1"), mapOf("a" to "", "b" to "2"))) {
            val r = api.manejar(s(consulta = consulta))
            assertEquals("$consulta", 400, r.estado)
            assertEquals("PARAMETRO_INVALIDO", (r.cuerpo as Map<*, *>)["codigo"])
        }
        assertFalse(e.estaPospuesto)
    }

    @Test
    fun `cuerpo y parametro juntos tampoco cambian nada`() {
        val e = EstadoDeApertura.nueva()
        assertEquals(400, apiDe(e).manejar(s(consulta = mapOf("uid" to "x"), cuerpo = mapOf("uid" to "x"))).estado)
        assertFalse(e.estaPospuesto)
    }

    @Test
    fun `el estado afectado es el de los servicios por los que paso la peticion, no otro`() {
        val ana = EstadoDeApertura.nueva()
        val beto = EstadoDeApertura.nueva()
        val apiAna = apiDe(ana)
        val apiBeto = apiDe(beto)
        apiAna.manejar(s())
        assertTrue(ana.estaPospuesto)
        assertFalse(beto.estaPospuesto)
        apiBeto.manejar(s())
        assertTrue(beto.estaPospuesto)
    }

    @Test
    fun `una apertura ya cerrada responde 401 aunque el control la dejara pasar, y no marca nada`() {
        val e = EstadoDeApertura.nueva()
        e.cerrar()
        val r = apiDe(e).manejar(s())
        assertEquals(401, r.estado)
        assertEquals("NO_AUTENTICADO", (r.cuerpo as Map<*, *>)["codigo"])
        assertFalse(e.estaPospuesto)
    }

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
    fun `registrar la ruta dos veces en un mismo router se rechaza`() {
        val e = EstadoDeApertura.nueva()
        try {
            ApiLocal(listOf(rutaPospuesto(e), rutaPospuesto(e)), ControlAbierto)
            fail("debía rechazar la ruta duplicada")
        } catch (ex: IllegalArgumentException) {
            assertTrue(ex.message, ex.message!!.contains(url))
        }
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

    // ------------------------------------------------------------------------------------------------ capacidad inyectada
    @Test
    fun `el script declara la capacidad de solo lectura con el valor de pospuesta`() {
        for (pospuesta in listOf(true, false)) {
            val js = CapacidadesWeb.script(pospuesta)
            assertTrue(js.contains("personalizacion:true"))
            assertTrue(js.contains("personalizacionPospuesta:$pospuesta"))
            assertTrue("objeto congelado", js.contains("Object.freeze"))
            assertTrue("propiedad no reasignable ni borrable", js.contains("writable:false") && js.contains("configurable:false"))
            assertTrue("corto: bloquea la carga hasta terminar", js.length < 300)
            assertFalse("sin datos de la persona", js.contains("uid", ignoreCase = true) || js.contains("http"))
        }
        assertNotEquals(CapacidadesWeb.script(true), CapacidadesWeb.script(false))
    }
}
