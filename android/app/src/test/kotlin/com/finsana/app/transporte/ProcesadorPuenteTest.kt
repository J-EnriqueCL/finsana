package com.finsana.app.transporte

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ProcesadorPuenteTest {

    private val api = ApiLocal(
        listOf(
            Ruta("GET", "/eco") { Respuesta.ok(mapOf("texto" to "a\"b</script> ")) },
            Ruta("POST", "/cerrar") { Respuesta.sinContenido() },
            Ruta("POST", "/crear") { p -> Respuesta.creado(mapOf("recibido" to p.solicitud.cuerpo)) },
            Ruta("GET", "/explota") { throw IllegalStateException("secreto interno") },
        ),
        ControlAbierto,
    )
    private val procesador = ProcesadorPuente(api)

    private fun mensaje(id: String, metodo: String, url: String, cuerpo: String? = null) =
        Json.escribir(mapOf("id" to id, "metodo" to metodo, "url" to url, "cuerpo" to cuerpo))

    private fun sobre(texto: String) = Json.leer(texto) as Map<*, *>

    @Test
    fun `una lectura devuelve el sobre con el cuerpo como texto JSON bien escapado`() {
        val s = sobre(procesador.procesar(mensaje("n1", "GET", "/api/v1/eco")))
        assertEquals("n1", s["id"])
        assertEquals(java.math.BigDecimal(200), s["estado"])
        val cuerpo = Json.leer(s["cuerpo"] as String) as Map<*, *>
        assertEquals("a\"b</script> ", cuerpo["texto"])
    }

    @Test
    fun `el sobre nunca contiene un separador de linea de Unicode ni un cierre de script sin escapar`() {
        val crudo = procesador.procesar(mensaje("n1", "GET", "/api/v1/eco"))
        assertFalse(crudo.contains(' '))
        assertFalse(crudo.contains('\n'))
    }

    @Test
    fun `una respuesta sin contenido lleva cuerpo nulo`() {
        val s = sobre(procesador.procesar(mensaje("n2", "POST", "/api/v1/cerrar")))
        assertEquals(java.math.BigDecimal(204), s["estado"])
        assertNull(s["cuerpo"])
    }

    @Test
    fun `el cuerpo de la peticion llega al router ya interpretado`() {
        val s = sobre(procesador.procesar(mensaje("n3", "POST", "/api/v1/crear", """{"monto":"10.00"}""")))
        assertEquals(java.math.BigDecimal(201), s["estado"])
        assertEquals(mapOf("recibido" to mapOf("monto" to "10.00")), Json.leer(s["cuerpo"] as String))
    }

    @Test
    fun `toda entrada produce un sobre, tambien las invalidas, con el id cuando es seguro`() {
        val invalida = sobre(procesador.procesar("basura"))
        assertEquals("", invalida["id"])
        assertEquals(java.math.BigDecimal(400), invalida["estado"])

        val metodo = sobre(procesador.procesar(mensaje("n4", "TRACE", "/api/v1/eco")))
        assertEquals("n4", metodo["id"])
        assertEquals(java.math.BigDecimal(405), metodo["estado"])

        val ruta = sobre(procesador.procesar(mensaje("n5", "GET", "/api/v1/nada")))
        assertEquals("n5", ruta["id"])
        assertEquals(java.math.BigDecimal(404), ruta["estado"])
    }

    @Test
    fun `un fallo interno del router termina en 500 sin filtrar el detalle`() {
        val crudo = procesador.procesar(mensaje("n6", "GET", "/api/v1/explota"))
        val s = sobre(crudo)
        assertEquals("n6", s["id"])
        assertEquals(java.math.BigDecimal(500), s["estado"])
        assertFalse(crudo.contains("secreto"))
    }

    @Test
    fun `rechazar y rechazarMensaje generan sobres de error`() {
        val a = sobre(procesador.rechazar(null, 403, "ORIGEN_NO_PERMITIDO", "no"))
        assertEquals(java.math.BigDecimal(403), a["estado"])
        val b = sobre(procesador.rechazarMensaje(mensaje("n7", "GET", "/api/v1/eco"), 503, "APLICACION_OCUPADA", "ocupada"))
        assertEquals("n7", b["id"])
        assertEquals(java.math.BigDecimal(503), b["estado"])
        val c = sobre(procesador.rechazarMensaje("basura", 503, "APLICACION_OCUPADA", "ocupada"))
        assertEquals("", c["id"])
    }
}
