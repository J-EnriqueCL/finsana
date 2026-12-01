package com.finsana.app.asistente

import com.finsana.app.json.Json
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import com.finsana.finanzas.domain.MotivoCuotaAgotada
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Bloque 4.2: el cliente HTTP del proxy contra un transporte FALSO (sin red, sin Android). Cada fila de `docs/asistente-chat-etapa4.md` §3.B tiene aquí
 * su prueba. Las URL, claves y tokens son ficticios.
 */
class ClienteDelProxyHttpTest {

    private val base = "https://proyecto-ficticio.supabase.co"
    private val clave = "sb_publishable_CLAVE_FICTICIA_DE_PRUEBA"
    private val pregunta = "¿Puedo gastar {IMPORTE_1} dentro de 2 meses?"
    private val ok = """{"herramienta":"simular_gasto","parametros":{"importe":"{IMPORTE_1}","meses":"2"},"consultasRestantes":19,"fallosRestantes":5}"""

    /** Transporte con guion: cada llamada se anota y la respuesta sale de [guion]. */
    private class TransporteGuionado(private val guion: (Int, SolicitudHttp) -> RespuestaHttp) : TransporteHttp {
        val solicitudes = mutableListOf<SolicitudHttp>()
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
            solicitudes += solicitud
            return guion(solicitudes.size, solicitud)
        }
    }

    private fun siempre(estado: Int, cuerpo: String) = TransporteGuionado { _, _ -> RespuestaHttp(estado, cuerpo) }

    private fun cliente(
        t: TransporteHttp,
        url: String = base,
        token: () -> String? = { "TOKEN_FICTICIO_1" },
        renovar: () -> Boolean = { false },
    ) = ClienteDelProxyHttp(t, url, clave, token, renovar)

    // ---- la petición -------------------------------------------------------------------------------------------------------

    @Test
    fun `la peticion es un POST a la funcion con el token, la clave y un cuerpo de una sola clave`() {
        val t = siempre(200, ok)
        cliente(t).consultar(pregunta)
        val s = t.solicitudes.single()
        assertEquals("POST", s.metodo)
        assertEquals("$base/functions/v1/asistente", s.url)
        assertEquals("Bearer TOKEN_FICTICIO_1", s.cabeceras["Authorization"])
        assertEquals(clave, s.cabeceras["apikey"])
        assertEquals("application/json", s.cabeceras["Content-Type"])
        assertEquals(mapOf("pregunta" to pregunta), Json.leer(s.cuerpo!!))
    }

    @Test
    fun `una barra final en la URL base no duplica la ruta`() {
        val t = siempre(200, ok)
        cliente(t, url = "$base/").consultar(pregunta)
        assertEquals("$base/functions/v1/asistente", t.solicitudes.single().url)
    }

    @Test
    fun `una URL base que no es https o tiene consulta, fragmento o espacios no llama a la red`() {
        for (u in listOf("", "   ", "http://x.supabase.co", "https://", "https://x.supabase.co?a=1", "https://x.supabase.co#f", "https://x supabase.co", "ftp://x")) {
            val t = siempre(200, ok)
            assertEquals(u, RespuestaDelProxy.ServicioNoDisponible("CONFIGURACION_INVALIDA"), cliente(t, url = u).consultar(pregunta))
            assertTrue(u, t.solicitudes.isEmpty())
        }
    }

    @Test
    fun `una pregunta vacia o excesiva no sale`() {
        for (p in listOf("", "   ", "x".repeat(4001))) {
            val t = siempre(200, ok)
            assertEquals(RespuestaDelProxy.ServicioNoDisponible("PREGUNTA_NO_ENVIABLE"), cliente(t).consultar(p))
            assertTrue(t.solicitudes.isEmpty())
        }
    }

    @Test
    fun `sin clave publicable no se envia la cabecera apikey`() {
        val t = siempre(200, ok)
        ClienteDelProxyHttp(t, base, "", { "TOKEN_FICTICIO_1" }, { false }).consultar(pregunta)
        assertFalse(t.solicitudes.single().cabeceras.containsKey("apikey"))
    }

    // ---- 200 ---------------------------------------------------------------------------------------------------------------

    @Test
    fun `200 da la propuesta con sus contadores`() {
        val r = cliente(siempre(200, ok)).consultar(pregunta)
        assertEquals(
            RespuestaDelProxy.Propuesta("simular_gasto", mapOf("importe" to "{IMPORTE_1}", "meses" to "2"), 19, 5),
            r,
        )
    }

    @Test
    fun `una propuesta con anio y mes de calendario se entrega tal cual`() {
        val cuerpo = """{"herramienta":"resolver_fecha","parametros":{"anio":"2027","mes":"3"},"consultasRestantes":1,"fallosRestantes":0}"""
        assertEquals(
            RespuestaDelProxy.Propuesta("resolver_fecha", mapOf("anio" to "2027", "mes" to "3"), 1, 0),
            cliente(siempre(200, cuerpo)).consultar(pregunta),
        )
    }

    @Test
    fun `los contadores que no son enteros razonables se ignoran`() {
        for (c in listOf("19.5", "-1", "\"19\"", "null", "1000001", "true")) {
            val cuerpo = """{"herramienta":"fuera_de_lista","parametros":{},"consultasRestantes":$c,"fallosRestantes":$c}"""
            assertEquals(c, RespuestaDelProxy.Propuesta("fuera_de_lista", emptyMap(), null, null), cliente(siempre(200, cuerpo)).consultar(pregunta))
        }
        val sinContadores = """{"herramienta":"fuera_de_lista","parametros":{}}"""
        assertEquals(RespuestaDelProxy.Propuesta("fuera_de_lista", emptyMap(), null, null), cliente(siempre(200, sinContadores)).consultar(pregunta))
    }

    @Test
    fun `un 200 que no se entiende es servicio no disponible, sin filtrar el cuerpo`() {
        val ilegible = RespuestaDelProxy.ServicioNoDisponible("RESPUESTA_ILEGIBLE")
        for (cuerpo in listOf(
            "", "no es json", "[]", "{}", "null", """{"herramienta":1,"parametros":{}}""", """{"herramienta":"x"}""",
            """{"herramienta":"x","parametros":[]}""", """{"herramienta":"x","parametros":{"a":1}}""", """{"herramienta":"x","parametros":{"a":null}}""",
            """{"herramienta":"x","parametros":{}} basura""",
        )) {
            assertEquals(cuerpo, ilegible, cliente(siempre(200, cuerpo)).consultar(pregunta))
        }
    }

    // ---- 422 ---------------------------------------------------------------------------------------------------------------

    @Test
    fun `cada motivo del 422 llega como pregunta invalida con ese motivo`() {
        for (m in MotivoPreguntaDelProxy.entries) {
            val cuerpo = """{"codigo":"PREGUNTA_INVALIDA","motivo":"${m.name}"}"""
            assertEquals(m.name, RespuestaDelProxy.PreguntaInvalida(m), cliente(siempre(422, cuerpo)).consultar(pregunta))
        }
    }

    @Test
    fun `un 422 con motivo desconocido o sin la forma esperada es servicio no disponible`() {
        assertEquals(
            RespuestaDelProxy.ServicioNoDisponible("PREGUNTA_INVALIDA"),
            cliente(siempre(422, """{"codigo":"PREGUNTA_INVALIDA","motivo":"INVENTADO"}""")).consultar(pregunta),
        )
        assertEquals(RespuestaDelProxy.ServicioNoDisponible("HTTP_422"), cliente(siempre(422, "no es json")).consultar(pregunta))
        assertEquals(
            RespuestaDelProxy.ServicioNoDisponible("OTRO_CODIGO"),
            cliente(siempre(422, """{"codigo":"OTRO_CODIGO","motivo":"VACIA"}""")).consultar(pregunta),
        )
    }

    // ---- 429, 503, 502, 500, 400... ---------------------------------------------------------------------------------------

    @Test
    fun `el 429 del proxy con CONSULTAS o FALLOS es cuota agotada`() {
        assertEquals(
            RespuestaDelProxy.CuotaAgotada(MotivoCuotaAgotada.CONSULTAS),
            cliente(siempre(429, """{"codigo":"CUOTA_AGOTADA","motivo":"CONSULTAS"}""")).consultar(pregunta),
        )
        assertEquals(
            RespuestaDelProxy.CuotaAgotada(MotivoCuotaAgotada.FALLOS),
            cliente(siempre(429, """{"codigo":"CUOTA_AGOTADA","motivo":"FALLOS"}""")).consultar(pregunta),
        )
    }

    @Test
    fun `un 429 que no es de la cuota de la persona NO se toma por cuota agotada`() {
        assertEquals(
            RespuestaDelProxy.ServicioNoDisponible("CUOTA_MOTIVO_DESCONOCIDO"),
            cliente(siempre(429, """{"codigo":"CUOTA_AGOTADA","motivo":"OTRA"}""")).consultar(pregunta),
        )
        assertEquals(RespuestaDelProxy.ServicioNoDisponible("HTTP_429"), cliente(siempre(429, "Too Many Requests")).consultar(pregunta))
        assertEquals(
            RespuestaDelProxy.ServicioNoDisponible("LIMITE_DE_LA_PLATAFORMA"),
            cliente(siempre(429, """{"codigo":"LIMITE_DE_LA_PLATAFORMA"}""")).consultar(pregunta),
        )
    }

    @Test
    fun `503, 502, 500 y los errores de forma son servicio no disponible con el codigo del proxy`() {
        val casos = mapOf(
            503 to ("PROVEEDOR_SATURADO" to """{"codigo":"PROVEEDOR_SATURADO","estadoProveedor":429}"""),
            502 to ("FALLO_DEL_PROVEEDOR" to """{"codigo":"FALLO_DEL_PROVEEDOR","fallo":"TIEMPO_AGOTADO","estadoProveedor":null}"""),
            500 to ("ERROR_INTERNO" to """{"codigo":"ERROR_INTERNO"}"""),
            400 to ("CUERPO_INVALIDO" to """{"codigo":"CUERPO_INVALIDO"}"""),
            405 to ("METODO_NO_PERMITIDO" to """{"codigo":"METODO_NO_PERMITIDO"}"""),
            413 to ("CUERPO_DEMASIADO_GRANDE" to """{"codigo":"CUERPO_DEMASIADO_GRANDE"}"""),
        )
        for ((estado, par) in casos) {
            assertEquals("$estado", RespuestaDelProxy.ServicioNoDisponible(par.first), cliente(siempre(estado, par.second)).consultar(pregunta))
        }
    }

    @Test
    fun `un codigo de error con otra forma no pasa y se usa HTTP y el estado`() {
        val cuerpos = listOf(
            """{"codigo":"minusculas"}""",
            """{"codigo":"CON ESPACIOS Y TEXTO DE LA PREGUNTA"}""",
            """{"codigo":"${"A".repeat(60)}"}""",
            """{"codigo":42}""",
            """{"mensaje":"algo"}""",
            "<html>Bad Gateway</html>",
            "",
        )
        for (c in cuerpos) {
            assertEquals(c, RespuestaDelProxy.ServicioNoDisponible("HTTP_502"), cliente(siempre(502, c)).consultar(pregunta))
        }
        assertEquals(RespuestaDelProxy.ServicioNoDisponible("HTTP_404"), cliente(siempre(404, "")).consultar(pregunta))
    }

    // ---- 401 y la sesión ----------------------------------------------------------------------------------------------------

    @Test
    fun `un 401 renueva la sesion una vez y reintenta una vez con el token nuevo`() {
        var token = "TOKEN_VIEJO"
        var renovaciones = 0
        val t = TransporteGuionado { n, s ->
            if (n == 1) RespuestaHttp(401, """{"codigo":"NO_AUTENTICADO"}""") else RespuestaHttp(200, ok).also { assertEquals("Bearer TOKEN_NUEVO", s.cabeceras["Authorization"]) }
        }
        val r = cliente(t, token = { token }, renovar = { renovaciones++; token = "TOKEN_NUEVO"; true }).consultar(pregunta)
        assertTrue(r is RespuestaDelProxy.Propuesta)
        assertEquals(1, renovaciones)
        assertEquals(listOf("Bearer TOKEN_VIEJO", "Bearer TOKEN_NUEVO"), t.solicitudes.map { it.cabeceras["Authorization"] })
    }

    @Test
    fun `si el 401 se repite tras renovar es sesion vencida, con exactamente dos peticiones y una renovacion`() {
        var renovaciones = 0
        val t = siempre(401, """{"codigo":"NO_AUTENTICADO"}""")
        val r = cliente(t, renovar = { renovaciones++; true }).consultar(pregunta)
        assertEquals(RespuestaDelProxy.SesionVencida, r)
        assertEquals(2, t.solicitudes.size)
        assertEquals(1, renovaciones)
    }

    @Test
    fun `si no se puede renovar el 401 es sesion vencida tras una sola peticion`() {
        val t = siempre(401, "")
        assertEquals(RespuestaDelProxy.SesionVencida, cliente(t, renovar = { false }).consultar(pregunta))
        assertEquals(1, t.solicitudes.size)
        // Una renovacion que lanza una excepcion tambien cuenta como no renovada.
        val t2 = siempre(401, "")
        assertEquals(RespuestaDelProxy.SesionVencida, cliente(t2, renovar = { throw IllegalStateException("x") }).consultar(pregunta))
        assertEquals(1, t2.solicitudes.size)
    }

    @Test
    fun `sin token se intenta renovar una vez antes de enviar y si no hay sesion no se llama a la red`() {
        val t = siempre(200, ok)
        assertEquals(RespuestaDelProxy.SesionVencida, cliente(t, token = { null }, renovar = { false }).consultar(pregunta))
        assertTrue(t.solicitudes.isEmpty())

        var token: String? = null
        val t2 = siempre(200, ok)
        val r = cliente(t2, token = { token }, renovar = { token = "TOKEN_RENOVADO"; true }).consultar(pregunta)
        assertTrue(r is RespuestaDelProxy.Propuesta)
        assertEquals("Bearer TOKEN_RENOVADO", t2.solicitudes.single().cabeceras["Authorization"])

        // Renovada pero sin token (el proveedor de token sigue en null): sesion vencida y nada enviado.
        val t3 = siempre(200, ok)
        assertEquals(RespuestaDelProxy.SesionVencida, cliente(t3, token = { null }, renovar = { true }).consultar(pregunta))
        assertTrue(t3.solicitudes.isEmpty())
    }

    @Test
    fun `renovar al inicio por falta de token gasta la unica renovacion de la consulta`() {
        var token: String? = null
        var renovaciones = 0
        val t = siempre(401, "")
        val r = cliente(t, token = { token }, renovar = { renovaciones++; token = "T"; true }).consultar(pregunta)
        assertEquals(RespuestaDelProxy.SesionVencida, r)
        assertEquals(1, renovaciones)
        assertEquals(1, t.solicitudes.size)
    }

    // ---- red y fallos del transporte ------------------------------------------------------------------------------------

    @Test
    fun `sin respuesta es sin red y no se reintenta`() {
        for (falla in listOf<() -> Nothing>({ throw IOException("sin red") }, { throw SocketTimeoutException("tiempo") })) {
            val t = TransporteGuionado { _, _ -> falla() }
            assertEquals(RespuestaDelProxy.SinRed, cliente(t).consultar(pregunta))
            assertEquals(1, t.solicitudes.size)
        }
    }

    @Test
    fun `una excepcion inesperada del transporte es servicio no disponible y no se propaga`() {
        val t = TransporteGuionado { _, _ -> throw IllegalStateException("TEXTO_DE_LA_PREGUNTA_QUE_NO_DEBE_SALIR") }
        val r = cliente(t).consultar(pregunta)
        assertEquals(RespuestaDelProxy.ServicioNoDisponible("ERROR_DE_TRANSPORTE"), r)
        assertFalse(r.toString().contains("NO_DEBE_SALIR"))
    }

    // ---- privacidad ----------------------------------------------------------------------------------------------------------

    @Test
    fun `ningun resultado conserva el token, la clave ni la pregunta`() {
        val secretos = listOf("TOKEN_FICTICIO_1", clave, pregunta)
        val respuestas = listOf(
            200 to ok, 422 to """{"codigo":"PREGUNTA_INVALIDA","motivo":"VACIA"}""", 429 to """{"codigo":"CUOTA_AGOTADA","motivo":"FALLOS"}""",
            503 to """{"codigo":"PROVEEDOR_SATURADO"}""", 500 to "", 401 to "",
        )
        for ((estado, cuerpo) in respuestas) {
            val texto = cliente(siempre(estado, cuerpo)).consultar(pregunta).toString()
            for (s in secretos) assertFalse("$estado filtra «$s»", texto.contains(s))
        }
    }

    @Test
    fun `una respuesta de error no repite en el resultado un texto que venia en su cuerpo`() {
        val r = cliente(siempre(500, """{"codigo":"ERROR_INTERNO","mensaje":"TEXTO_LIBRE_DEL_SERVIDOR_$pregunta"}""")).consultar(pregunta)
        assertEquals(RespuestaDelProxy.ServicioNoDisponible("ERROR_INTERNO"), r)
        assertFalse(r.toString().contains("TEXTO_LIBRE"))
    }
}
