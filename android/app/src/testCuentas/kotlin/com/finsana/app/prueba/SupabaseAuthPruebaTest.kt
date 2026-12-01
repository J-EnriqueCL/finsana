package com.finsana.app.prueba

import com.finsana.app.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Contrato REST, clasificación de errores y secretos fuera de los textos. Sin red real: el transporte es simulado. */
class SupabaseAuthPruebaTest {

    private val url = "https://proyecto-ficticio.supabase.co"
    private val clave = "sb_publishable_CLAVE_FICTICIA_DE_PRUEBA"
    /** Marcador FALSO: lo unico que importa es el prefijo, que es lo que el codigo rechaza. No es una clave. */
    private val claveSecretaFalsa = "sb_secret_" + "SOLO_PARA_PRUEBAS_NO_ES_UNA_CLAVE"
    private val contrasena = "contraseña \"rara\" \\ con ñ y 日本"
    private val tokenFicticio = "TOKEN_DE_ACCESO_FICTICIO_123"

    private class Falso(private val respuesta: (SolicitudHttp) -> RespuestaHttp) : TransporteHttp {
        val solicitudes = mutableListOf<SolicitudHttp>()
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
            solicitudes += solicitud
            return respuesta(solicitud)
        }
    }

    private fun cliente(t: TransporteHttp, u: String = url, c: String = clave) = SupabaseAuthPrueba(ConfigSupabase(u, c), t)
    private fun responde(estado: Int, cuerpo: String = "") = Falso { RespuestaHttp(estado, cuerpo) }
    private fun falla(e: IOException) = Falso { throw e }
    private val exitoJson = """{"access_token":"$tokenFicticio","token_type":"bearer","expires_in":3600,"refresh_token":"REFRESH_FICTICIO","user":{"id":"uid","email":"ana@ejemplo.test"}}"""

    // ------------------------------------------------------------------------------------------------ contrato del login

    @Test
    fun `el login usa POST token con grant_type password, clave publishable en apikey y SIN Authorization`() {
        val t = responde(200, exitoJson)
        cliente(t).iniciarSesion("  ana@ejemplo.test ", contrasena)
        val s = t.solicitudes.first()
        assertEquals("POST", s.metodo)
        assertEquals("$url/auth/v1/token?grant_type=password", s.url)
        assertEquals(clave, s.cabeceras["apikey"])
        assertFalse("la clave publishable no es el JWT del usuario", s.cabeceras.keys.any { it.equals("Authorization", true) })
        assertEquals("application/json", s.cabeceras["Content-Type"])
        val cuerpo = Json.leer(s.cuerpo!!) as Map<*, *>
        assertEquals("ana@ejemplo.test", cuerpo["email"])
        assertEquals("la contraseña viaja intacta (comillas, barras, Unicode)", contrasena, cuerpo["password"])
        assertEquals(setOf("email", "password"), cuerpo.keys)
    }

    @Test
    fun `una barra final en la URL no duplica separadores`() {
        val t = responde(200, exitoJson)
        cliente(t, "$url/").iniciarSesion("a@b.c", "x")
        assertEquals("$url/auth/v1/token?grant_type=password", t.solicitudes.first().url)
    }

    @Test
    fun `exito con 200 guarda el token solo en memoria y devuelve el correo`() {
        val r = cliente(responde(200, exitoJson)).iniciarSesion("ana@ejemplo.test", "x") as ResultadoAcceso.Exito
        assertEquals("ana@ejemplo.test", r.correo)
        assertEquals(tokenFicticio, r.sesion.token())
        r.sesion.olvidar()
        assertNull(r.sesion.token())
    }

    @Test
    fun `200 sin access_token o con cuerpo ilegible es una respuesta inesperada, no un exito`() {
        assertTrue(cliente(responde(200, """{"user":{}}""")).iniciarSesion("a@b.c", "x") is ResultadoAcceso.Inesperado)
        assertTrue(cliente(responde(200, "no es json")).iniciarSesion("a@b.c", "x") is ResultadoAcceso.Inesperado)
        assertTrue(cliente(responde(200, """{"access_token":""}""")).iniciarSesion("a@b.c", "x") is ResultadoAcceso.Inesperado)
    }

    // ------------------------------------------------------------------------------------------------ clasificación de errores

    @Test
    fun `cada tipo de fallo tiene su propia categoria y su propio mensaje`() {
        fun acceso(t: TransporteHttp) = cliente(t).iniciarSesion("a@b.c", "x")
        val rechazado = acceso(responde(400, """{"error_code":"invalid_credentials","msg":"Invalid login credentials"}""")) as ResultadoAcceso.Rechazado
        assertEquals("invalid_credentials", rechazado.codigo)
        val sinConfirmar = acceso(responde(400, """{"error_code":"email_not_confirmed"}""")) as ResultadoAcceso.Rechazado
        assertEquals("email_not_confirmed", sinConfirmar.codigo)
        val generico = acceso(responde(401, """{"msg":"texto que NO debe mostrarse"}""")) as ResultadoAcceso.Rechazado
        assertNull("un código desconocido no llega a la interfaz", generico.codigo)
        assertNull((acceso(responde(403, """{"error_code":"codigo_inventado"}""")) as ResultadoAcceso.Rechazado).codigo)
        assertTrue(acceso(responde(429)) is ResultadoAcceso.LimiteDeIntentos)
        for (e in listOf(500, 502, 503)) assertEquals(e, (acceso(responde(e)) as ResultadoAcceso.ErrorServicio).estado)
        assertEquals(404, (acceso(responde(404)) as ResultadoAcceso.Inesperado).estado)
        assertTrue(acceso(falla(SocketTimeoutException())) is ResultadoAcceso.SinConexion)

        val mensajes = listOf(
            MensajesPrueba.acceso(rechazado), MensajesPrueba.acceso(sinConfirmar), MensajesPrueba.acceso(generico),
            MensajesPrueba.acceso(ResultadoAcceso.LimiteDeIntentos), MensajesPrueba.acceso(ResultadoAcceso.ErrorServicio(500)),
            MensajesPrueba.acceso(ResultadoAcceso.SinConexion(DetalleConexion.TIEMPO)), MensajesPrueba.acceso(ResultadoAcceso.SinConfiguracion(ProblemaConfig.AUSENTE)),
            MensajesPrueba.acceso(ResultadoAcceso.Inesperado(404)),
        )
        assertEquals("todos los mensajes son distintos", mensajes.size, mensajes.toSet().size)
        // Solo «credenciales incorrectas» dice credenciales incorrectas: un 500, un 429 o una caída de red no.
        assertTrue(MensajesPrueba.acceso(rechazado).contains("incorrectos"))
        for (otro in mensajes - MensajesPrueba.acceso(rechazado)) assertFalse(otro, otro.contains("incorrectos"))
        assertFalse(MensajesPrueba.acceso(generico).contains("texto que NO debe mostrarse"))
    }

    @Test
    fun `los fallos de red se distinguen por causa y nunca se confunden con rechazo de credenciales`() {
        fun detalle(e: IOException) = (cliente(falla(e)).iniciarSesion("a@b.c", "x") as ResultadoAcceso.SinConexion).detalle
        assertEquals(DetalleConexion.TIEMPO, detalle(SocketTimeoutException("secreto en el mensaje")))
        assertEquals(DetalleConexion.SERVIDOR, detalle(UnknownHostException("host")))
        assertEquals(DetalleConexion.CONECTAR, detalle(ConnectException("x")))
        assertEquals(DetalleConexion.SEGURA, detalle(SSLException("x")))
        assertEquals(DetalleConexion.OTRO, detalle(IOException("x")))
        // El mensaje de la excepción nunca llega a la interfaz.
        val m = MensajesPrueba.acceso(ResultadoAcceso.SinConexion(detalle(SocketTimeoutException("secreto en el mensaje"))))
        assertFalse(m.contains("secreto"))
    }

    // ------------------------------------------------------------------------------------------------ configuración

    @Test
    fun `sin configuracion no se hace ninguna llamada`() {
        for ((u, c) in listOf("" to "", url to "", "" to clave, "   " to "  ")) {
            val t = responde(200, exitoJson)
            val r = cliente(t, u, c).iniciarSesion("a@b.c", "x")
            assertEquals(ProblemaConfig.AUSENTE, (r as ResultadoAcceso.SinConfiguracion).problema)
            assertTrue("sin configuración no hay red", t.solicitudes.isEmpty())
        }
    }

    @Test
    fun `una URL no https o una clave secreta se rechazan antes de enviar nada`() {
        val t = responde(200, exitoJson)
        assertEquals(ProblemaConfig.URL_NO_SEGURA, (cliente(t, "http://x.supabase.co").iniciarSesion("a@b.c", "x") as ResultadoAcceso.SinConfiguracion).problema)
        assertEquals(ProblemaConfig.CLAVE_SECRETA, (cliente(t, url, claveSecretaFalsa).iniciarSesion("a@b.c", "x") as ResultadoAcceso.SinConfiguracion).problema)
        val cuerpoJwt = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"role":"service_role"}""".toByteArray())
        assertEquals(ProblemaConfig.CLAVE_SECRETA, (cliente(t, url, "eyJhbGciOiJIUzI1NiJ9.$cuerpoJwt.firma").iniciarSesion("a@b.c", "x") as ResultadoAcceso.SinConfiguracion).problema)
        val anon = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"role":"anon"}""".toByteArray())
        assertNull(ConfigSupabase(url, "eyJhbGciOiJIUzI1NiJ9.$anon.firma").problema())
        assertTrue(t.solicitudes.isEmpty())
    }

    @Test
    fun `la configuracion no imprime la clave`() {
        assertFalse(ConfigSupabase(url, clave).toString().contains(clave))
    }

    // ------------------------------------------------------------------------------------------------ cierre de sesión

    @Test
    fun `el cierre usa scope local, apikey publishable y el token del usuario en Authorization`() {
        val t = responde(204)
        val r = cliente(t).cerrarSesion(tokenFicticio)
        assertTrue(r is ResultadoCierre.Confirmado)
        val s = t.solicitudes.single()
        assertEquals("POST", s.metodo)
        assertEquals("$url/auth/v1/logout?scope=local", s.url)
        assertEquals(clave, s.cabeceras["apikey"])
        assertEquals("Bearer $tokenFicticio", s.cabeceras["Authorization"])
        assertNotEquals("la publishable no se usa como JWT", "Bearer $clave", s.cabeceras["Authorization"])
        assertNull(s.cuerpo)
    }

    @Test
    fun `el cierre distingue confirmado, sesion ya invalida y no confirmado`() {
        for (e in listOf(401, 403, 404)) assertTrue(cliente(responde(e)).cerrarSesion("t") is ResultadoCierre.YaNoEraValida)
        val sinRed = cliente(falla(UnknownHostException())).cerrarSesion("t") as ResultadoCierre.NoConfirmado
        assertEquals(DetalleConexion.SERVIDOR, sinRed.conexion)
        val caido = cliente(responde(503)).cerrarSesion("t") as ResultadoCierre.NoConfirmado
        assertEquals(503, caido.estado)
        assertTrue(MensajesPrueba.cierre(sinRed).contains("no se pudo confirmar el cierre remoto"))
        assertTrue(MensajesPrueba.cierre(caido).contains("no se pudo confirmar el cierre remoto"))
        assertFalse(MensajesPrueba.cierre(ResultadoCierre.Confirmado).contains("no se pudo confirmar"))
    }

    // ------------------------------------------------------------------------------------------------ Google: nonce

    @Test
    fun `el nonce cifrado es el SHA-256 hexadecimal del original (vector conocido)`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", NonceGoogle.sha256Hex("abc"))
        val n = NonceGoogle.nuevo()
        assertEquals(NonceGoogle.sha256Hex(n.original), n.cifrado)
        assertNotEquals("a Google no se le da el original", n.original, n.cifrado)
        assertEquals(64, n.cifrado.length)
    }

    @Test
    fun `cada intento usa un nonce nuevo`() {
        val originales = (1..200).map { NonceGoogle.nuevo().original }
        assertEquals(200, originales.toSet().size)
        assertTrue(originales.all { it.length >= 32 })
        assertFalse(NonceGoogle.nuevo().toString().contains(NonceGoogle.nuevo().original))
    }

    // ------------------------------------------------------------------------------------------------ Google: intercambio del ID token

    private val idTokenFicticio = "ID_TOKEN_FICTICIO_DE_GOOGLE_999"
    private val exitoGoogleJson = """{"access_token":"$tokenFicticio","refresh_token":"R","user":{"id":"3f2a9c1e-1111-4222-8333-444455556666","email":"ana@ejemplo.test","app_metadata":{"provider":"email","providers":["email","google"]},"identities":[{"provider":"email"},{"provider":"google"}]}}"""

    @Test
    fun `el intercambio usa grant_type id_token, provider google, nonce ORIGINAL, apikey publishable y SIN Authorization`() {
        val t = responde(200, exitoGoogleJson)
        val nonce = NonceGoogle.nuevo()
        cliente(t).iniciarSesionConGoogle(idTokenFicticio, nonce.original)
        val s = t.solicitudes.first()
        assertEquals("POST", s.metodo)
        assertEquals("$url/auth/v1/token?grant_type=id_token", s.url)
        assertEquals(clave, s.cabeceras["apikey"])
        assertFalse(s.cabeceras.keys.any { it.equals("Authorization", true) })
        val cuerpo = Json.leer(s.cuerpo!!) as Map<*, *>
        assertEquals(setOf("provider", "id_token", "nonce"), cuerpo.keys)
        assertEquals("google", cuerpo["provider"])
        assertEquals(idTokenFicticio, cuerpo["id_token"])
        assertEquals("a Supabase le llega el nonce ORIGINAL, no el cifrado", nonce.original, cuerpo["nonce"])
        assertNotEquals(nonce.cifrado, cuerpo["nonce"])
    }

    @Test
    fun `un exito con Google informa uid y metodos vinculados sin exponer tokens`() {
        val r = cliente(responde(200, exitoGoogleJson)).iniciarSesionConGoogle(idTokenFicticio, "n") as ResultadoAcceso.Exito
        assertEquals("3f2a9c1e-1111-4222-8333-444455556666", r.uid)
        // Aquí la consulta de identidades recibe la misma respuesta del inicio de sesión (sin `identities` en la raíz): no se confirma.
        assertEquals(listOf("email", "google"), r.identidades.proveedores)
        assertFalse(r.identidades.confirmadas)
        val m = MensajesPrueba.acceso(r, viaGoogle = true)
        assertTrue(m.contains("UID: 3f2a9c1e-1111-4222-8333-444455556666"))
        assertTrue(m.contains("Métodos vinculados (lista no confirmada: no se pudo consultar al servidor): email, google"))
        assertTrue("avisa del posible incidente si la cuenta no era la invitada", m.contains("incidente de control de acceso"))
        for (secreto in listOf(tokenFicticio, idTokenFicticio, clave)) assertFalse(m.contains(secreto))
        assertFalse("con correo y contraseña no se habla de incidente de Google", MensajesPrueba.acceso(r, viaGoogle = false).contains("incidente"))
    }

    @Test
    fun `uid y proveedores raros se descartan`() {
        val raro = """{"access_token":"T","user":{"id":"<script>","email":"a@b.c","identities":[{"provider":"Google; DROP"},{"provider":"google"}]}}"""
        val r = cliente(responde(200, raro)).iniciarSesionConGoogle("x", "n") as ResultadoAcceso.Exito
        assertNull(r.uid)
        assertEquals(listOf("google"), r.identidades.proveedores)
    }

    @Test
    fun `signup_disabled (422) es un rechazo del SERVIDOR con su propio mensaje y no es credenciales incorrectas`() {
        val r = cliente(responde(422, """{"code":422,"error_code":"signup_disabled","msg":"Signups not allowed for this instance"}"""))
            .iniciarSesionConGoogle(idTokenFicticio, "n") as ResultadoAcceso.Rechazado
        assertEquals(422, r.estado)
        assertEquals("signup_disabled", r.codigo)
        val m = MensajesPrueba.acceso(r, viaGoogle = true)
        assertTrue(m.contains("no está invitada") && m.contains("registro está cerrado") && m.contains("HTTP 422") && m.contains("SÍ lo emitió el servidor"))
        assertFalse(m.contains("incorrectos"))
        assertFalse("no se filtra el texto del cuerpo", m.contains("Signups not allowed"))
    }

    @Test
    fun `otros rechazos del intercambio se distinguen y no se confunden con credenciales`() {
        fun acceso(estado: Int, cuerpo: String) = cliente(responde(estado, cuerpo)).iniciarSesionConGoogle("x", "n")
        assertEquals("provider_email_needs_verification", (acceso(422, """{"error_code":"provider_email_needs_verification"}""") as ResultadoAcceso.Rechazado).codigo)
        assertEquals("user_banned", (acceso(403, """{"error_code":"user_banned"}""") as ResultadoAcceso.Rechazado).codigo)
        assertNull((acceso(400, """{"error_code":"bad_oauth_callback"}""") as ResultadoAcceso.Rechazado).codigo)
        assertTrue(acceso(429, "") is ResultadoAcceso.LimiteDeIntentos)
        assertTrue(acceso(500, "") is ResultadoAcceso.ErrorServicio)
        assertTrue(cliente(falla(UnknownHostException())).iniciarSesionConGoogle("x", "n") is ResultadoAcceso.SinConexion)
        val textos = listOf(
            MensajesPrueba.acceso(acceso(422, """{"error_code":"signup_disabled"}""")),
            MensajesPrueba.acceso(acceso(422, """{"error_code":"provider_email_needs_verification"}""")),
            MensajesPrueba.acceso(acceso(403, """{"error_code":"user_banned"}""")),
            MensajesPrueba.acceso(acceso(422, "{}")),
        )
        assertEquals(textos.size, textos.toSet().size)
    }

    @Test
    fun `sin configuracion de Supabase no se intercambia nada`() {
        val t = responde(200, exitoGoogleJson)
        assertTrue(cliente(t, "", "").iniciarSesionConGoogle("x", "n") is ResultadoAcceso.SinConfiguracion)
        assertTrue(t.solicitudes.isEmpty())
    }

    @Test
    fun `el ID de cliente Web de Google se valida y es opcional hasta usarlo`() {
        assertEquals(ProblemaGoogle.AUSENTE, ConfigGoogle("").problema())
        assertEquals(ProblemaGoogle.AUSENTE, ConfigGoogle("   ").problema())
        assertEquals(ProblemaGoogle.FORMATO, ConfigGoogle("123-abc").problema())
        assertEquals(ProblemaGoogle.FORMATO, ConfigGoogle("123 abc.apps.googleusercontent.com").problema())
        assertNull(ConfigGoogle("1234567890-abcdef.apps.googleusercontent.com").problema())
        assertTrue(MensajesPrueba.configuracionGoogle(ProblemaGoogle.AUSENTE).contains("supabase.googleWebClientId"))
    }

    @Test
    fun `los fallos de Google dicen que no se envio nada y que no prueban el control del servidor`() {
        val casos = listOf(
            ResultadoGoogle.Cancelado, ResultadoGoogle.SinCredencial, ResultadoGoogle.SinServiciosGoogle,
            ResultadoGoogle.Interrumpido, ResultadoGoogle.Otro("TipoDeExcepcion"),
        )
        val textos = casos.map { MensajesPrueba.google(it) }
        assertEquals("todos distintos", textos.size, textos.toSet().size)
        for (t in textos) {
            assertTrue(t, t.contains("No se envió nada a Supabase"))
            assertTrue(t, t.contains("NO demuestra ni refuta el control de acceso del servidor"))
            assertFalse(t, t.contains("signup_disabled") || t.contains("no está invitada"))
        }
        assertFalse(MensajesPrueba.google(ResultadoGoogle.Token("ID_TOKEN_QUE_NO_DEBE_VERSE")).contains("ID_TOKEN_QUE_NO_DEBE_VERSE"))
        assertFalse(ResultadoGoogle.Token("ID_TOKEN_QUE_NO_DEBE_VERSE").toString().contains("ID_TOKEN"))
    }

    // ------------------------------------------------------------------------------------------------ lectura de identidades (GET /auth/v1/user)

    /** Transporte que responde según la ruta: una respuesta para el inicio de sesión y otra para la consulta del usuario. */
    private class PorRuta(val alToken: () -> RespuestaHttp, val alUsuario: () -> RespuestaHttp) : TransporteHttp {
        val solicitudes = mutableListOf<SolicitudHttp>()
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
            solicitudes += solicitud
            return if (solicitud.url.contains("/auth/v1/user")) alUsuario() else alToken()
        }
    }

    // La respuesta del inicio de sesión puede traer `identities` SIN actualizar tras vincular Google (solo «email») y `app_metadata.providers` completa.
    private val loginDesactualizado = """{"access_token":"$tokenFicticio","refresh_token":"R","user":{"id":"3f2a9c1e-1111-4222-8333-444455556666","email":"ana@ejemplo.test","app_metadata":{"providers":["email","google"]},"identities":[{"provider":"email"}]}}"""
    private val usuarioReal = """{"id":"3f2a9c1e-1111-4222-8333-444455556666","email":"ana@ejemplo.test","identities":[{"provider":"email"},{"provider":"google"}]}"""

    @Test
    fun `tras iniciar sesion se consultan las identidades REALES con el token del usuario, no con la clave publishable`() {
        val t = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { RespuestaHttp(200, usuarioReal) })
        val r = cliente(t).iniciarSesionConGoogle(idTokenFicticio, "n") as ResultadoAcceso.Exito
        assertEquals(2, t.solicitudes.size)
        val consulta = t.solicitudes[1]
        assertEquals("GET", consulta.metodo)
        assertEquals("$url/auth/v1/user", consulta.url)
        assertEquals(clave, consulta.cabeceras["apikey"])
        assertEquals("Bearer $tokenFicticio", consulta.cabeceras["Authorization"])
        assertNotEquals("la publishable no se usa como JWT", "Bearer $clave", consulta.cabeceras["Authorization"])
        assertNull(consulta.cuerpo)
        assertTrue("las identidades de la consulta están confirmadas por el servidor", r.identidades.confirmadas)
        assertEquals(listOf("email", "google"), r.identidades.proveedores)
        val m = MensajesPrueba.acceso(r, viaGoogle = true)
        assertTrue(m.contains("Métodos vinculados (confirmados por el servidor): email, google"))
        assertFalse(m.contains("no confirmada"))
    }

    @Test
    fun `el inicio con contrasena tambien confirma las identidades`() {
        val t = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { RespuestaHttp(200, usuarioReal) })
        val r = cliente(t).iniciarSesion("ana@ejemplo.test", "x") as ResultadoAcceso.Exito
        assertTrue(r.identidades.confirmadas)
        assertEquals(listOf("email", "google"), r.identidades.proveedores)
    }

    @Test
    fun `si la consulta falla se conserva la sesion y la lista de respaldo se marca NO confirmada`() {
        val fallos = listOf<() -> RespuestaHttp>(
            { RespuestaHttp(500, "") }, { RespuestaHttp(401, """{"msg":"no"}""") }, { RespuestaHttp(404, "") },
            { RespuestaHttp(200, "no es json") }, { RespuestaHttp(200, """{"identities":[]}""") }, { RespuestaHttp(200, """{"id":"x"}""") },
            { throw SocketTimeoutException() }, { throw UnknownHostException() }, { throw SSLException("x") },
        )
        for (f in fallos) {
            val t = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, f)
            val r = cliente(t).iniciarSesionConGoogle(idTokenFicticio, "n")
            r as ResultadoAcceso.Exito // la sesión ya obtenida NO se pierde
            assertEquals(tokenFicticio, r.sesion.token())
            assertFalse("la lista de respaldo no se presenta como confirmada", r.identidades.confirmadas)
            assertEquals("unión de lo que traía el inicio de sesión", listOf("email", "google"), r.identidades.proveedores)
            val m = MensajesPrueba.acceso(r, viaGoogle = true)
            assertTrue(m, m.contains("lista no confirmada") && m.contains("no se pudo consultar al servidor"))
            assertFalse(m, m.contains("confirmados por el servidor"))
            for (secreto in listOf(tokenFicticio, idTokenFicticio, clave, "no es json")) assertFalse(m, m.contains(secreto))
        }
    }

    @Test
    fun `sin ningun dato de identidades se informa que no estan disponibles, sin inventar una lista`() {
        val sinNada = """{"access_token":"$tokenFicticio","user":{"id":"3f2a9c1e-1111-4222-8333-444455556666","email":"a@b.c"}}"""
        val r = cliente(PorRuta({ RespuestaHttp(200, sinNada) }, { RespuestaHttp(500, "") })).iniciarSesion("a@b.c", "x") as ResultadoAcceso.Exito
        assertFalse(r.identidades.confirmadas)
        assertTrue(r.identidades.proveedores.isEmpty())
        assertTrue(MensajesPrueba.acceso(r).contains("Métodos vinculados: no disponibles"))
    }

    @Test
    fun `un fallo de inicio de sesion no consulta identidades`() {
        val t = PorRuta({ RespuestaHttp(422, """{"error_code":"signup_disabled"}""") }, { RespuestaHttp(200, usuarioReal) })
        assertTrue(cliente(t).iniciarSesionConGoogle(idTokenFicticio, "n") is ResultadoAcceso.Rechazado)
        assertEquals("sin sesión no hay consulta de usuario", 1, t.solicitudes.size)
    }

    @Test
    fun `los metodos solo admiten nombres cortos en minusculas y se ignora el resto del objeto`() {
        val raro = """{"identities":[{"provider":"google","identity_data":{"email":"secreto@x.y","avatar":"https://x"}},{"provider":"EVIL<script>"},{"provider":"email"}]}"""
        val r = cliente(PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { RespuestaHttp(200, raro) })).iniciarSesion("a@b.c", "x") as ResultadoAcceso.Exito
        assertEquals(listOf("google", "email"), r.identidades.proveedores)
        assertTrue(r.identidades.confirmadas)
        val m = MensajesPrueba.acceso(r)
        assertFalse(m.contains("secreto@x.y") || m.contains("avatar"))
    }

    // ------------------------------------------------------------------------------------------------ textos del cierre (con el estado de Credential Manager)

    @Test
    fun `los textos del cierre no prometen mas de lo que se sabe`() {
        fun v(pendiente: Boolean, remoto: ResultadoCierre?, l: EstadoLimpieza) = MensajesPrueba.cierreCompleto(VistaCierre(pendiente, remoto, l))
        assertTrue(v(false, ResultadoCierre.Confirmado, EstadoLimpieza.LIMPIA).contains("confirmada por el servicio"))
        assertTrue(v(false, ResultadoCierre.Confirmado, EstadoLimpieza.LIMPIA).contains("Podrás elegir otra cuenta de Google."))
        assertTrue(v(true, null, EstadoLimpieza.EN_CURSO).startsWith("Cerrando sesión…"))
        assertTrue(v(true, null, EstadoLimpieza.EN_CURSO).contains("Limpiando el estado de Credential Manager…"))
        assertTrue(v(false, null, EstadoLimpieza.NO_INICIADA) == "Sesión cerrada aquí.")
        val fallo = v(false, ResultadoCierre.Confirmado, EstadoLimpieza.FALLIDA)
        assertTrue(fallo.contains("No se pudo limpiar") && fallo.contains("cuenta anterior"))
        val tiempo = v(false, ResultadoCierre.Confirmado, EstadoLimpieza.SIN_CONFIRMAR)
        assertTrue(tiempo.contains("No se pudo confirmar la limpieza de Credential Manager en 5 segundos") && tiempo.contains("cuenta anterior"))
        assertFalse("sin confirmar no promete poder elegir otra cuenta", tiempo.contains("Podrás elegir"))
        assertTrue(v(false, ResultadoCierre.NoConfirmado(DetalleConexion.TIEMPO, null), EstadoLimpieza.LIMPIA).contains("no se pudo confirmar el cierre remoto"))
    }

    // ------------------------------------------------------------------------------------------------ secretos fuera de textos y objetos

    @Test
    fun `ni los textos ni los toString de resultados y solicitudes contienen contrasena, token ni cuerpos`() {
        val t = responde(200, exitoJson)
        val resultado = cliente(t).iniciarSesion("ana@ejemplo.test", contrasena)
        val solicitud = t.solicitudes.first()
        val visibles = listOf(
            resultado.toString(), (resultado as ResultadoAcceso.Exito).sesion.toString(), solicitud.toString(), RespuestaHttp(200, exitoJson).toString(),
            MensajesPrueba.acceso(resultado),
        )
        for (v in visibles) {
            assertFalse(v, v.contains(tokenFicticio))
            assertFalse(v, v.contains("REFRESH_FICTICIO"))
            assertFalse(v, v.contains(contrasena))
            assertFalse(v, v.contains(clave))
        }
    }

    // ------------------------------------------------------------------------------------------------ UID confirmado (etapa 3)

    @Test
    fun `la consulta de usuario devuelve el UID confirmado para contrastarlo con el del login`() {
        val t = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { RespuestaHttp(200, usuarioReal) })
        val r = cliente(t).iniciarSesion("ana@ejemplo.test", "x") as ResultadoAcceso.Exito
        assertEquals("3f2a9c1e-1111-4222-8333-444455556666", r.uid)
        assertEquals(r.uid, r.identidades.uidConfirmado)
        assertFalse("el UID no se imprime", r.identidades.toString().contains("3f2a9c1e"))
    }

    @Test
    fun `si la consulta de usuario falla por red no hay UID confirmado y el inicio de sesion sigue siendo valido`() {
        val t = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { throw UnknownHostException("sin red") })
        val r = cliente(t).iniciarSesion("ana@ejemplo.test", "x") as ResultadoAcceso.Exito
        assertNull(r.identidades.uidConfirmado)
        assertFalse(r.identidades.confirmadas)
        assertEquals("3f2a9c1e-1111-4222-8333-444455556666", r.uid)
    }

    @Test
    fun `una consulta sin identidades pero con id confirma el UID sin confirmar los metodos`() {
        val t = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { RespuestaHttp(200, """{"id":"3f2a9c1e-1111-4222-8333-444455556666","email":"ana@ejemplo.test"}""") })
        val r = cliente(t).iniciarSesion("ana@ejemplo.test", "x") as ResultadoAcceso.Exito
        assertEquals("3f2a9c1e-1111-4222-8333-444455556666", r.identidades.uidConfirmado)
        assertFalse(r.identidades.confirmadas)
    }

    @Test
    fun `un id que no parece un UID, o un estado distinto de 200, no confirma ningun UID`() {
        val malo = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { RespuestaHttp(200, """{"id":"no es un uid!","identities":[{"provider":"email"}]}""") })
        assertNull((cliente(malo).iniciarSesion("a@b.c", "x") as ResultadoAcceso.Exito).identidades.uidConfirmado)
        val error = PorRuta({ RespuestaHttp(200, loginDesactualizado) }, { RespuestaHttp(401, """{"id":"3f2a9c1e-1111-4222-8333-444455556666"}""") })
        assertNull((cliente(error).iniciarSesion("a@b.c", "x") as ResultadoAcceso.Exito).identidades.uidConfirmado)
    }
}
