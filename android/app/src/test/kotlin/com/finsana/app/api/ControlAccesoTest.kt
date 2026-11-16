package com.finsana.app.api

import com.finsana.app.json.Json
import com.finsana.app.transporte.ProcesadorPuente
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Puerta neutra de acceso (etapa 1): el gancho existe, `ControlAbierto` conserva el comportamiento actual y una implementación que
 * deniega, que falla o que solo admite una lista explícita no puede ser eludida, ni siquiera con rutas desconocidas.
 */
class ControlAccesoTest {

    private var invocaciones = 0
    private val orden = mutableListOf<String>()

    private fun rutas() = listOf(
        Ruta("GET", "/privado") { invocaciones++; orden += "ruta"; Respuesta.ok(mapOf("secreto" to "dato")) },
        Ruta("POST", "/privado") { invocaciones++; Respuesta.creado(mapOf("hecho" to true)) },
        Ruta("GET", "/catalogo") { invocaciones++; Respuesta.ok(mapOf("x" to 1)) },
        Ruta("GET", "/auth/yo") { invocaciones++; Respuesta.ok(mapOf("id" to 1)) },
        Ruta("GET", "/explota") { invocaciones++; throw IllegalStateException("secreto interno") },
    )

    private fun solicitud(metodo: String, ruta: String) = Solicitud("n1", metodo, ruta, emptyMap(), null)
    private fun api(control: ControlAcceso) = ApiLocal(rutas(), control)
    private fun cuerpo(r: Respuesta) = r.cuerpo as Map<*, *>

    private class DenegarTodo : ControlAcceso {
        var consultas = 0
        override fun permite(solicitud: Solicitud): Boolean { consultas++; return false }
    }

    private class Falla(val error: Throwable) : ControlAcceso {
        var consultas = 0
        override fun permite(solicitud: Solicitud): Boolean { consultas++; throw error }
    }

    /** Lista EXPLÍCITA y exacta de (método, ruta): lo demás se deniega. Es la forma que tendría una implementación restrictiva. */
    private class SoloEstas(val permitidas: Set<Pair<String, String>>) : ControlAcceso {
        override fun permite(solicitud: Solicitud) = (solicitud.metodo to solicitud.ruta) in permitidas
    }

    // ------------------------------------------------------------------------------------------------ conserva el comportamiento actual

    @Test
    fun `ControlAbierto conserva el comportamiento actual de la app personal`() {
        val api = api(ControlAbierto)
        assertEquals(200, api.manejar(solicitud("GET", "/privado")).estado)
        assertEquals(201, api.manejar(solicitud("POST", "/privado")).estado)
        val noExiste = api.manejar(solicitud("GET", "/no-existe"))
        assertEquals(404, noExiste.estado)
        assertEquals("RUTA_NO_ENCONTRADA", cuerpo(noExiste)["codigo"])
        val metodo = api.manejar(solicitud("DELETE", "/privado"))
        assertEquals(405, metodo.estado)
        assertEquals("METODO_NO_PERMITIDO", cuerpo(metodo)["codigo"])
        val error = api.manejar(solicitud("GET", "/explota"))
        assertEquals(500, error.estado)
        assertEquals("ERROR_INTERNO", cuerpo(error)["codigo"])
        assertFalse("el detalle interno no se expone", Json.escribir(error.cuerpo).contains("secreto interno"))
    }

    @Test
    fun `ControlAbierto es una sola instancia permisiva y explicita`() {
        assertSame(ControlAbierto, ControlAbierto)
        assertTrue(ControlAbierto.permite(solicitud("DELETE", "/lo-que-sea")))
    }

    // ------------------------------------------------------------------------------------------------ un control que deniega

    @Test
    fun `un control que deniega responde 401 NO_AUTENTICADO y no invoca ninguna ruta`() {
        val control = DenegarTodo()
        val api = api(control)
        for ((metodo, ruta) in listOf("GET" to "/privado", "POST" to "/privado", "GET" to "/catalogo", "GET" to "/auth/yo", "GET" to "/explota")) {
            val r = api.manejar(solicitud(metodo, ruta))
            assertEquals("$metodo $ruta", 401, r.estado)
            assertEquals("NO_AUTENTICADO", cuerpo(r)["codigo"])
            assertEquals(emptyList<Any>(), cuerpo(r)["detalles"])
        }
        assertEquals("ninguna ruta se ejecutó", 0, invocaciones)
        assertEquals("se consultó al control una vez por solicitud", 5, control.consultas)
    }

    @Test
    fun `una ruta desconocida o con otro metodo tampoco elude el control`() {
        val api = api(DenegarTodo())
        val desconocida = api.manejar(solicitud("GET", "/no-existe"))
        val otroMetodo = api.manejar(solicitud("DELETE", "/privado"))
        val conocida = api.manejar(solicitud("GET", "/privado"))
        for (r in listOf(desconocida, otroMetodo, conocida)) {
            assertEquals(401, r.estado)
            assertEquals("NO_AUTENTICADO", cuerpo(r)["codigo"])
        }
        assertEquals("no hay 404 ni 405 que delaten qué rutas existen", Json.escribir(conocida.cuerpo), Json.escribir(desconocida.cuerpo))
        assertEquals(Json.escribir(conocida.cuerpo), Json.escribir(otroMetodo.cuerpo))
    }

    @Test
    fun `el control se consulta antes de la ruta y la respuesta de denegacion no filtra nada`() {
        val control = object : ControlAcceso {
            override fun permite(solicitud: Solicitud): Boolean { orden += "control ${solicitud.metodo} ${solicitud.ruta}"; return solicitud.ruta == "/privado" }
        }
        val api = api(control)
        assertEquals(200, api.manejar(solicitud("GET", "/privado")).estado)
        assertEquals(listOf("control GET /privado", "ruta"), orden)
        orden.clear()
        val denegada = api.manejar(solicitud("GET", "/catalogo"))
        assertEquals(401, denegada.estado)
        assertEquals(listOf("control GET /catalogo"), orden)
        assertFalse(Json.escribir(denegada.cuerpo).contains("catalogo"))
    }

    @Test
    fun `el control recibe el metodo y la ruta tal como llegan`() {
        var visto: Solicitud? = null
        val control = object : ControlAcceso {
            override fun permite(solicitud: Solicitud): Boolean { visto = solicitud; return true }
        }
        val s = Solicitud("abc", "PATCH", "/periodos/2026-10/cerrar", mapOf("a" to "1"), mapOf("k" to "v"))
        api(control).manejar(s)
        assertSame(s, visto)
    }

    // ------------------------------------------------------------------------------------------------ una excepción NUNCA es autorización

    @Test
    fun `una excepcion del control es denegacion con la misma respuesta`() {
        val denegacion = api(DenegarTodo()).manejar(solicitud("GET", "/privado"))
        for (error in listOf(IllegalStateException("fallo del control"), RuntimeException("otro"), NullPointerException(), StackOverflowError(), OutOfMemoryError())) {
            val control = Falla(error)
            val r = api(control).manejar(solicitud("GET", "/privado"))
            assertEquals(error.javaClass.simpleName, 401, r.estado)
            assertEquals(Json.escribir(denegacion.cuerpo), Json.escribir(r.cuerpo))
            assertEquals(1, control.consultas)
            assertFalse("el mensaje de la excepción no se expone", Json.escribir(r.cuerpo).contains("fallo del control"))
        }
        assertEquals("ninguna ruta se ejecutó", 0, invocaciones)
    }

    @Test
    fun `una excepcion del control tampoco autoriza rutas desconocidas ni otros metodos`() {
        val api = api(Falla(IllegalStateException("x")))
        for ((m, r) in listOf("GET" to "/no-existe", "DELETE" to "/privado", "POST" to "/catalogo")) assertEquals("$m $r", 401, api.manejar(solicitud(m, r)).estado)
        assertEquals(0, invocaciones)
    }

    // ------------------------------------------------------------------------------------------------ lista explícita

    @Test
    fun `con una lista explicita solo pasa lo listado y ninguna variante de la ruta ni del metodo`() {
        val api = api(SoloEstas(setOf("GET" to "/auth/yo")))
        assertEquals(200, api.manejar(solicitud("GET", "/auth/yo")).estado)
        val denegadas = listOf(
            "POST" to "/auth/yo", "GET" to "/auth/yo/", "GET" to "/AUTH/YO", "GET" to "/auth/yox", "GET" to "/auth", "GET" to "/",
            "GET" to "/auth/yo/../privado", "GET" to "//auth/yo", "get" to "/auth/yo", "GET" to "/privado", "GET" to "/catalogo",
        )
        for ((m, r) in denegadas) {
            val respuesta = api.manejar(solicitud(m, r))
            assertEquals("$m $r", 401, respuesta.estado)
        }
        assertEquals("solo se ejecutó la ruta listada", 1, invocaciones)
    }

    // ------------------------------------------------------------------------------------------------ a través del puente

    private fun mensaje(id: String, metodo: String, url: String) = Json.escribir(mapOf("id" to id, "metodo" to metodo, "url" to url, "cuerpo" to null))
    private fun sobre(texto: String) = Json.leer(texto) as Map<*, *>

    @Test
    fun `a traves del procesador del puente la denegacion llega como 401 y las rutas desconocidas tambien`() {
        val procesador = ProcesadorPuente(api(DenegarTodo()))
        for (url in listOf("/api/v1/privado", "/api/v1/no-existe", "/api/v1/auth/yo")) {
            val s = sobre(procesador.procesar(mensaje("n1", "GET", url)))
            assertEquals(url, java.math.BigDecimal(401), s["estado"])
            assertEquals("NO_AUTENTICADO", (Json.leer(s["cuerpo"] as String) as Map<*, *>)["codigo"])
        }
        assertEquals(0, invocaciones)
    }

    @Test
    fun `una solicitud mal formada sigue recibiendo su error de forma y nunca llega a los datos`() {
        // El validador de formato actúa ANTES del router: lo malformado recibe su 400 o 404 de siempre (sin datos), no 401.
        val procesador = ProcesadorPuente(api(DenegarTodo()))
        val fueraDelPrefijo = sobre(procesador.procesar(mensaje("n1", "GET", "/otra/cosa")))
        assertEquals(java.math.BigDecimal(404), fueraDelPrefijo["estado"])
        val conPuntos = sobre(procesador.procesar(mensaje("n2", "GET", "/api/v1/auth/../privado")))
        assertEquals(java.math.BigDecimal(400), conPuntos["estado"])
        assertEquals(0, invocaciones)
    }

    @Test
    fun `con ControlAbierto el procesador del puente se comporta como antes`() {
        val procesador = ProcesadorPuente(api(ControlAbierto))
        assertEquals(java.math.BigDecimal(200), sobre(procesador.procesar(mensaje("n1", "GET", "/api/v1/privado")))["estado"])
        assertEquals(java.math.BigDecimal(404), sobre(procesador.procesar(mensaje("n2", "GET", "/api/v1/no-existe")))["estado"])
    }
}
