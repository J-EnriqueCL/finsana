package com.finsana.app.transporte

import com.finsana.app.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidadorSolicitudTest {

    private fun mensaje(id: Any? = "n1", metodo: Any? = "GET", url: Any? = "/api/v1/contexto", cuerpo: Any? = null, extra: Map<String, Any?> = emptyMap()) =
        Json.escribir(linkedMapOf("id" to id, "metodo" to metodo, "url" to url, "cuerpo" to cuerpo) + extra)

    private fun valida(m: String): com.finsana.app.api.Solicitud =
        (ValidadorSolicitud.validar(m) as Validacion.Valida).solicitud

    private fun invalida(m: String): Validacion.Invalida = ValidadorSolicitud.validar(m) as Validacion.Invalida

    private fun estado(i: Validacion.Invalida) = i.respuesta.estado

    private fun codigo(i: Validacion.Invalida) = (i.respuesta.cuerpo as Map<*, *>)["codigo"]

    @Test
    fun `acepta una lectura sencilla`() {
        val s = valida(mensaje())
        assertEquals("n1", s.id)
        assertEquals("GET", s.metodo)
        assertEquals("/contexto", s.ruta)
        assertEquals(emptyMap<String, String>(), s.consulta)
        assertNull(s.cuerpo)
    }

    @Test
    fun `acepta una escritura con cuerpo objeto y decodifica la consulta`() {
        val s = valida(mensaje(metodo = "PUT", url = "/api/v1/movimientos/12?mes=2026-10&categoria=a%20b", cuerpo = """{"monto":"10.00"}"""))
        assertEquals("/movimientos/12", s.ruta)
        assertEquals(mapOf("mes" to "2026-10", "categoria" to "a b"), s.consulta)
        assertEquals(mapOf("monto" to "10.00"), s.cuerpo)
    }

    @Test
    fun `una escritura sin cuerpo es valida (cerrar un periodo)`() {
        assertNull(valida(mensaje(metodo = "POST", url = "/api/v1/periodos/2026-10/cerrar")).cuerpo)
    }

    @Test
    fun `rechaza mensajes que no son un objeto JSON y los demasiado grandes`() {
        assertEquals(400, estado(invalida("no es json")))
        assertEquals(400, estado(invalida("[1,2]")))
        val enorme = invalida("x".repeat(LimitesPuente.MAX_MENSAJE + 1))
        assertEquals(413, estado(enorme))
        assertNull(enorme.id)
    }

    @Test
    fun `exige un id acotado y solo las cuatro claves permitidas`() {
        listOf(null, "", "con espacio", "a".repeat(65), "<script>", 7).forEach {
            assertNull("id no válido: $it", invalida(mensaje(id = it)).id)
        }
        val i = invalida(mensaje(extra = mapOf("otro" to 1)))
        assertEquals("n1", i.id) // el id sí era válido: la interfaz recibe su respuesta de error
        assertEquals(400, estado(i))
    }

    @Test
    fun `solo admite los cinco metodos`() {
        listOf("TRACE", "OPTIONS", "get", "HEAD", null, 5).forEach { assertEquals(405, estado(invalida(mensaje(metodo = it)))) }
    }

    @Test
    fun `la url debe estar bajo api v1 y usar un alfabeto cerrado`() {
        assertEquals(404, estado(invalida(mensaje(url = "/otra/ruta"))))
        assertEquals(404, estado(invalida(mensaje(url = "https://example.com/api/v1/x"))))
        listOf(
            "/api/v1/../etc", "/api/v1/a//b", "/api/v1/a\\b", "/api/v1/a%2e%2e/b", "/api/v1/a b", "/api/v1/a#x", "/api/v1/a\u0000b", "/api/v1/ñ",
        ).forEach { assertEquals("debía rechazar: $it", 400, estado(invalida(mensaje(url = it)))) }
        assertEquals(414, estado(invalida(mensaje(url = "/api/v1/" + "a".repeat(LimitesPuente.MAX_URL)))))
    }

    @Test
    fun `acota los parametros de consulta`() {
        val muchos = (1..LimitesPuente.MAX_PARAMETROS + 1).joinToString("&") { "p$it=1" }
        assertEquals(400, estado(invalida(mensaje(url = "/api/v1/movimientos?$muchos"))))
        assertEquals(400, estado(invalida(mensaje(url = "/api/v1/movimientos?a=1&a=2"))))
        assertEquals(400, estado(invalida(mensaje(url = "/api/v1/movimientos?a=" + "x".repeat(LimitesPuente.MAX_PARAMETRO + 1)))))
        assertEquals(400, estado(invalida(mensaje(url = "/api/v1/movimientos?a=%ZZ"))))
        assertEquals(400, estado(invalida(mensaje(url = "/api/v1/movimientos?=1"))))
    }

    @Test
    fun `get y delete no llevan cuerpo y el cuerpo debe ser texto JSON de un objeto`() {
        assertEquals("CUERPO_INVALIDO", codigo(invalida(mensaje(metodo = "GET", cuerpo = "{}"))))
        assertEquals("CUERPO_INVALIDO", codigo(invalida(mensaje(metodo = "DELETE", url = "/api/v1/movimientos/1", cuerpo = "{}"))))
        assertEquals("CUERPO_INVALIDO", codigo(invalida(mensaje(metodo = "POST", cuerpo = "[1]"))))
        assertEquals("CUERPO_INVALIDO", codigo(invalida(mensaje(metodo = "POST", cuerpo = "{roto"))))
        assertEquals("CUERPO_INVALIDO", codigo(invalida(mensaje(metodo = "POST", cuerpo = mapOf("a" to 1)))))
    }

    @Test
    fun `no deja pasar una ruta con id que se haga pasar por otra`() {
        // Los segmentos variables solo pueden contener el alfabeto cerrado; el router decide si tienen sentido.
        val s = valida(mensaje(url = "/api/v1/periodos/2026-10/saldos/sugeridos"))
        assertTrue(s.ruta.startsWith("/periodos/"))
    }
}
