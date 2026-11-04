package com.finsana.api

import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MvcResult
import org.testcontainers.junit.jupiter.Testcontainers
import java.text.Normalizer
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Registro, inicio y cierre de sesión y comportamiento de la cadena de filtros, recorriendo la cadena REAL de Spring
 * Security (sin atajos de autenticación) con cookies y token CSRF de verdad, sobre MockMvc y PostgreSQL de Testcontainers.
 * Los atributos de la cookie de sesión (que fija Tomcat) se prueban en [AutenticacionServidorRealTest].
 */
@Testcontainers(disabledWithoutDocker = true)
class SeguridadSesionApiTest : ApiBase() {

    @AfterEach
    fun restaurarReloj() = fijarReloj()

    private fun correo() = "u-${UUID.randomUUID()}@finsana.test"
    private val clave = "una-clave-segura-1"

    private fun navegador() = Navegador(mvc)

    private fun MvcResult.estado() = response.status
    private fun MvcResult.cuerpo() = response.contentAsString
    private fun MvcResult.codigo(): String = JsonPath.read(cuerpo(), "$.codigo")

    /** Registra una cuenta y devuelve el navegador con su token CSRF listo, sin sesión iniciada. */
    private fun conCuenta(email: String = correo(), password: String = clave): Pair<Navegador, String> {
        val n = navegador()
        n.obtenerToken()
        n.registrar(email, password).let { assertEquals(201, it.estado(), "registro: ${it.cuerpo()}") }
        return n to email
    }

    /** Cuenta registrada y sesión iniciada, con el token renovado tras iniciar sesión. */
    private fun conSesion(email: String = correo(), password: String = clave): Pair<Navegador, String> {
        val (n, e) = conCuenta(email, password)
        assertEquals(200, n.iniciarSesion(e, password).estado())
        n.obtenerToken()
        return n to e
    }

    private fun idDe(email: String): Long = jdbc.queryForObject("SELECT id FROM usuario WHERE lower(email) = ?", Long::class.javaObjectType, email)!!

    // --- Token CSRF

    @Test
    fun `GET csrf entrega el token y fija la cookie sin crear sesion`() {
        val n = navegador()

        val r = n.get("/api/v1/auth/csrf", csrf = null)

        assertEquals(200, r.estado())
        assertEquals("X-XSRF-TOKEN", JsonPath.read<String>(r.cuerpo(), "$.headerName"))
        val token = JsonPath.read<String>(r.cuerpo(), "$.token")
        assertEquals(token, n.galleta("XSRF-TOKEN"), "el token del cuerpo coincide con la cookie (doble envio)")
        assertNull(r.request.getSession(false), "pedir el token no crea sesion")
        val cookie = n.ultimasCabecerasSetCookie.single { it.startsWith("XSRF-TOKEN=") }
        assertTrue("Path=/" in cookie && "Secure" in cookie, cookie)
        assertEquals("Strict", r.response.getCookie("XSRF-TOKEN")!!.getAttribute("SameSite"), "SameSite como atributo de la cookie; el encabezado real se verifica en AutenticacionServidorRealTest")
        assertFalse("HttpOnly" in cookie, "la cookie CSRF debe poder leerla JavaScript; no es la cookie secreta de sesion: $cookie")
        assertEquals(token, n.also { it.obtenerToken() }.token, "con la cookie ya presente se devuelve el mismo token")
    }

    @Test
    fun `una operacion que modifica datos sin token CSRF valido es 403 CSRF_INVALIDO`() {
        val (n, e) = conCuenta()
        val cuerpoLogin = Navegador.cuerpoJson("email" to e, "password" to clave)

        // Sin cabecera, con cabecera equivocada, y con cabecera pero sin cookie.
        assertEquals("CSRF_INVALIDO", n.post("/api/v1/auth/login", cuerpoLogin, csrf = null).also { assertEquals(403, it.estado()) }.codigo())
        assertEquals(403, n.post("/api/v1/auth/login", cuerpoLogin, csrf = "otro-valor").estado())
        val valido = n.token!!
        n.olvidarGalleta("XSRF-TOKEN")
        assertEquals(403, n.post("/api/v1/auth/login", cuerpoLogin, csrf = valido).estado())
        // El rechazo no inicia sesion.
        assertNull(n.sesion)
    }

    @Test
    fun `registro, inicio y cierre de sesion exigen CSRF`() {
        val (n, e) = conSesion()
        val nuevo = Navegador.cuerpoJson("email" to correo(), "password" to clave, "nombre" to "X")

        assertEquals(403, n.post("/api/v1/auth/registro", nuevo, csrf = null).estado())
        assertEquals(403, n.post("/api/v1/auth/login", Navegador.cuerpoJson("email" to e, "password" to clave), csrf = null).estado())
        assertEquals(403, n.post("/api/v1/auth/logout", csrf = null).estado())
        // El cierre de sesion rechazado no cerro nada: la sesion sigue viva.
        assertEquals(200, n.get("/api/v1/auth/yo").estado())
    }

    // --- Registro

    @Test
    fun `el registro guarda un hash bcrypt con prefijo, no devuelve secretos y no inicia sesion`() {
        val n = navegador().also { it.obtenerToken() }
        val email = correo()

        val r = n.registrar(email, clave, "Ana")

        assertEquals(201, r.estado())
        assertEquals(email, JsonPath.read<String>(r.cuerpo(), "$.email"))
        assertEquals("Ana", JsonPath.read<String>(r.cuerpo(), "$.nombre"))
        listOf("password", "hash", "bcrypt", clave).forEach { assertFalse(it in r.cuerpo(), "la respuesta no debe contener '$it': ${r.cuerpo()}") }
        val hash = jdbc.queryForObject("SELECT password_hash FROM usuario WHERE lower(email) = ?", String::class.java, email)!!
        assertTrue(hash.startsWith("{bcrypt}\$2"), "hash con prefijo de algoritmo")
        assertNotEquals(clave, hash)
        assertFalse(clave in hash)
        assertNull(n.sesion, "registrar no inicia sesion")
        assertEquals(401, n.get("/api/v1/auth/yo").estado())
    }

    @Test
    fun `el correo se normaliza y un correo repetido es 409 sin distinguir mayusculas ni espacios`() {
        val email = correo()
        val (n, _) = conCuenta("  ${email.uppercase()} ")

        assertEquals(email, jdbc.queryForObject("SELECT email FROM usuario WHERE lower(email) = ?", String::class.java, email), "se guarda en minusculas y sin espacios")
        val repetido = n.registrar(email, clave)
        assertEquals(409, repetido.estado())
        assertEquals("CORREO_YA_REGISTRADO", repetido.codigo())
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM usuario WHERE lower(email) = ?", Int::class.javaObjectType, email))
    }

    @Test
    fun `la politica de contraseñas responde 422 sin repetir la contraseña`() {
        val n = navegador().also { it.obtenerToken() }
        val corta = "corta"

        val r = n.registrar(correo(), corta)

        assertEquals(422, r.estado())
        assertEquals("CONTRASENA_NO_VALIDA", r.codigo())
        assertEquals("password", JsonPath.read<String>(r.cuerpo(), "$.detalles[0].campo"))
        assertFalse("\"$corta\"" in r.cuerpo())
        assertEquals(422, n.registrar(correo(), "ñ".repeat(37)).estado(), "74 bytes UTF-8")
        assertEquals(201, n.registrar(correo(), "ñ".repeat(36)).estado(), "72 bytes UTF-8 exactos")
        val email = correo()
        assertEquals(422, n.registrar(email, email).estado(), "igual al correo")
    }

    @Test
    fun `los datos del registro se validan y no se acepta usuarioId ni propiedades desconocidas`() {
        val n = navegador().also { it.obtenerToken() }

        assertEquals(400, n.registrar("no-es-correo", clave).estado())
        assertEquals(400, n.post("/api/v1/auth/registro", """{"email":"${correo()}","nombre":"X"}""").estado(), "falta la contraseña")
        assertEquals(400, n.registrar(correo(), "x".repeat(257)).estado(), "cuerpo desmedido")
        val extra = n.post("/api/v1/auth/registro", """{"email":"${correo()}","password":"$clave","nombre":"X","usuarioId":1}""")
        assertEquals(400, extra.estado())
        assertEquals("CUERPO_INVALIDO", extra.codigo())
    }

    // --- Inicio de sesion

    @Test
    fun `iniciar sesion devuelve el usuario, crea la sesion y yo la reconoce`() {
        val (n, email) = conCuenta()

        val r = n.iniciarSesion(email, clave)

        assertEquals(200, r.estado())
        assertEquals(idDe(email), JsonPath.read<Number>(r.cuerpo(), "$.id").toLong())
        assertEquals(email, JsonPath.read<String>(r.cuerpo(), "$.email"))
        listOf("password", "hash", "bcrypt").forEach { assertFalse(it in r.cuerpo()) }
        assertNotNull(n.sesion, "se creo la sesion")
        val yo = n.get("/api/v1/auth/yo")
        assertEquals(200, yo.estado())
        assertEquals(email, JsonPath.read<String>(yo.cuerpo(), "$.email"))
    }

    @Test
    fun `correo desconocido, contraseña erronea y usuario inactivo dan la misma respuesta y no crean sesion`() {
        val (n, email) = conCuenta()
        val (n2, inactivo) = conCuenta()
        jdbc.update("UPDATE usuario SET activo = FALSE WHERE lower(email) = ?", inactivo)

        val erronea = n.iniciarSesion(email, "otra-clave-larga-9")
        val desconocido = n.iniciarSesion(correo(), clave)
        val inactiva = n2.iniciarSesion(inactivo, clave)

        listOf(erronea, desconocido, inactiva).forEach {
            assertEquals(401, it.estado())
            assertEquals("CREDENCIALES_INVALIDAS", it.codigo())
        }
        assertEquals(erronea.cuerpo(), desconocido.cuerpo())
        assertEquals(erronea.cuerpo(), inactiva.cuerpo())
        assertNull(n.sesion)
        assertNull(n2.sesion)
        assertTrue(n.ultimasCabecerasSetCookie.none { it.startsWith("FINSANA_SESION") || it.startsWith("JSESSIONID") })
    }

    @Test
    fun `iniciar sesion rota el id de sesion y el token CSRF`() {
        val (n, email) = conCuenta()
        // Una sesion previa (p. ej. plantada por un atacante antes del inicio de sesion).
        val previa = MockHttpSession().also { it.setAttribute("plantada", "x") }
        val idPrevio = previa.id
        n.sesion = previa
        val tokenViejo = n.token!!

        assertEquals(200, n.iniciarSesion(email, clave).estado())

        assertNotNull(n.sesion)
        assertNotEquals(idPrevio, n.sesion!!.id, "el id de sesion cambia al autenticarse (fijacion de sesion)")
        assertNotEquals(tokenViejo, n.galleta("XSRF-TOKEN"), "la cookie CSRF se renueva al autenticarse")
        assertTrue(n.ultimasCabecerasSetCookie.any { it.startsWith("XSRF-TOKEN=") }, "la respuesta entrega la cookie CSRF nueva")
    }

    @Test
    fun `tras iniciar sesion el token anterior deja de servir y el nuevo permite crear un movimiento`() {
        val (n, email) = conCuenta()
        val viejo = n.token!!
        assertEquals(200, n.iniciarSesion(email, clave).estado())

        // El cliente aun no refresco su token en memoria.
        val conViejo = n.post("/api/v1/movimientos", movimientoJson(), csrf = viejo)
        assertEquals(403, conViejo.estado())
        assertEquals("CSRF_INVALIDO", conViejo.codigo())

        val nuevo = n.obtenerToken()
        assertNotEquals(viejo, nuevo)
        assertEquals(201, n.post("/api/v1/movimientos", movimientoJson(), csrf = nuevo).estado())
    }

    @Test
    fun `la contraseña no se recorta ni se normaliza`() {
        val email = correo()
        val conEspacio = "clave con espacio al final "
        val (n, _) = conCuenta(email, conEspacio)

        assertEquals(401, n.iniciarSesion(email, conEspacio.trim()).estado(), "sin el espacio final no es la misma contraseña")
        assertEquals(200, n.iniciarSesion(email, conEspacio).estado())

        val nfc = Normalizer.normalize("contraseña-ñandú-é-1", Normalizer.Form.NFC)
        val nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD)
        assertNotEquals(nfc, nfd)
        val otro = correo()
        val (n2, _) = conCuenta(otro, nfc)
        assertEquals(401, n2.iniciarSesion(otro, nfd).estado(), "no se normaliza Unicode en silencio")
        assertEquals(200, n2.iniciarSesion(otro, nfc).estado())
    }

    @Test
    fun `una contraseña multibyte en el limite de 72 bytes funciona y una de 74 se rechaza sin llegar a ser valida`() {
        val email = correo()
        val limite = "ñ".repeat(36)
        val (n, _) = conCuenta(email, limite)

        assertEquals(200, n.iniciarSesion(email, limite).estado())
        n.obtenerToken() // iniciar sesion renovo el token CSRF
        val larga = n.iniciarSesion(email, "ñ".repeat(37))
        assertEquals(401, larga.estado())
        assertEquals("CREDENCIALES_INVALIDAS", larga.codigo())
    }

    @Test
    fun `el cuerpo de inicio de sesion se valida`() {
        val n = navegador().also { it.obtenerToken() }

        assertEquals(400, n.post("/api/v1/auth/login", """{"email":"${correo()}"}""").estado())
        assertEquals(400, n.post("/api/v1/auth/login", """{"password":"$clave"}""").estado())
        assertEquals(400, n.post("/api/v1/auth/login", """{"email":"","password":"$clave"}""").estado())
        assertEquals(400, n.post("/api/v1/auth/login", "no es json").estado())
    }

    // --- Cierre de sesion

    @Test
    fun `cerrar sesion invalida la sesion, el token anterior y deja a la cookie vieja sin efecto`() {
        val (n, email) = conSesion()
        val sesionVieja = n.sesion!!
        val tokenViejo = n.token!!
        assertEquals(200, n.get("/api/v1/auth/yo").estado())

        val r = n.cerrarSesion()

        assertEquals(204, r.estado())
        assertTrue(sesionVieja.isInvalid, "la sesion se destruye en el servidor")
        assertNull(n.sesion)
        assertTrue(n.ultimasCabecerasSetCookie.any { it.startsWith("XSRF-TOKEN=") && "Max-Age=0" in it }, "se expira la cookie CSRF: ${n.ultimasCabecerasSetCookie}")
        assertTrue(n.ultimasCabecerasSetCookie.any { it.startsWith("FINSANA_SESION=") && "Max-Age=0" in it && "HttpOnly" in it && "SameSite=Strict" in it && "Secure" in it && "Path=/" in it },
            "se expira la cookie de sesion con los mismos atributos: ${n.ultimasCabecerasSetCookie}")
        // Reusar la sesion vieja ya no autentica.
        n.sesion = sesionVieja
        assertEquals(401, n.get("/api/v1/auth/yo").estado())
        n.sesion = null
        // El token anterior no sirve (la cookie ya no existe) y hay que pedir uno nuevo.
        assertEquals(403, n.post("/api/v1/auth/login", Navegador.cuerpoJson("email" to email, "password" to clave), csrf = tokenViejo).estado())
        val nuevo = n.obtenerToken()
        assertNotEquals(tokenViejo, nuevo)
        assertEquals(200, n.iniciarSesion(email, clave).estado())
    }

    @Test
    fun `cerrar sesion sin sesion es idempotente`() {
        val n = navegador().also { it.obtenerToken() }

        assertEquals(204, n.cerrarSesion().estado())
        n.obtenerToken() // el cierre de sesion expiro la cookie CSRF
        assertEquals(204, n.cerrarSesion().estado())
    }

    @Test
    fun `dos sesiones del mismo usuario son independientes y las de usuarios distintos no se mezclan`() {
        val email = correo()
        val (pc, _) = conSesion(email)
        val celular = navegador().also { it.obtenerToken() }
        assertEquals(200, celular.iniciarSesion(email, clave).estado())
        celular.obtenerToken()
        assertNotEquals(pc.sesion!!.id, celular.sesion!!.id)

        assertEquals(204, celular.cerrarSesion().estado())

        assertEquals(401, celular.get("/api/v1/auth/yo").estado())
        assertEquals(200, pc.get("/api/v1/auth/yo").estado(), "cerrar sesion en un dispositivo no cierra la del otro")
        val (otroUsuario, otroEmail) = conSesion()
        assertEquals(otroEmail, JsonPath.read<String>(otroUsuario.get("/api/v1/auth/yo").cuerpo(), "$.email"))
        assertEquals(email, JsonPath.read<String>(pc.get("/api/v1/auth/yo").cuerpo(), "$.email"))
    }

    @Test
    fun `un usuario que deja de estar activo pierde el acceso aunque conserve la sesion`() {
        val (n, email) = conSesion()
        val sesion = n.sesion!!
        assertEquals(200, n.get("/api/v1/movimientos").estado())

        jdbc.update("UPDATE usuario SET activo = FALSE WHERE lower(email) = ?", email)

        assertEquals(401, n.get("/api/v1/movimientos").estado())
        assertTrue(sesion.isInvalid, "la sesion se invalida, no solo se ignora")
        jdbc.update("UPDATE usuario SET activo = TRUE WHERE lower(email) = ?", email)
        assertEquals(401, n.get("/api/v1/auth/yo").estado(), "reactivar la cuenta no revive la sesion: hay que iniciar sesion de nuevo")
        assertEquals(200, n.also { it.obtenerToken() }.iniciarSesion(email, clave).estado())
    }

    // --- Estados de la cadena de filtros

    @Test
    fun `matriz de estados de la cadena de filtros`() {
        val anonimo = navegador().also { it.obtenerToken() }
        val (sesion, _) = conSesion()
        val ruta = "/api/v1/movimientos"

        // Sin sesion: GET -> 401; mutacion con CSRF valido -> 401; mutacion sin CSRF -> 403 (el CSRF se evalua antes que la autorizacion).
        assertEquals("NO_AUTENTICADO", anonimo.get(ruta).codigo())
        assertEquals(401, anonimo.get(ruta).estado())
        assertEquals(401, anonimo.post(ruta, movimientoJson()).estado())
        assertEquals(403, anonimo.post(ruta, movimientoJson(), csrf = null).estado())
        assertEquals(401, anonimo.enviar(HttpMethod.DELETE, "$ruta/1").estado())
        assertEquals(403, anonimo.enviar(HttpMethod.DELETE, "$ruta/1", csrf = null).estado())
        // Con sesion: sin CSRF -> 403 para toda mutacion; con CSRF -> el resultado normal.
        listOf(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE).forEach { m ->
            val r = sesion.enviar(m, "$ruta/1", movimientoJson(), csrf = null)
            assertEquals(403, r.estado(), "$m sin CSRF")
            assertEquals("CSRF_INVALIDO", r.codigo())
        }
        assertEquals(201, sesion.post(ruta, movimientoJson()).estado())
        // Recurso inexistente: 404 con sesion y CSRF validos.
        assertEquals(404, sesion.get("$ruta/999999999").estado())
        // Rutas desconocidas no revelan nada sin sesion.
        assertEquals(401, anonimo.get("/api/v1/no-existe").estado())
        assertEquals(403, anonimo.post("/api/v1/no-existe", csrf = null).estado())
        assertEquals(404, sesion.get("/api/v1/no-existe").estado())
        // Los endpoints publicos no exigen sesion; el resto de /auth si.
        assertEquals(200, anonimo.get("/api/v1/auth/csrf", csrf = null).estado())
        assertEquals(401, anonimo.get("/api/v1/auth/yo").estado())
        // GET no pide CSRF.
        assertEquals(200, sesion.get(ruta, csrf = null).estado())
    }

    @Test
    fun `un recurso ajeno es 404 identico a uno inexistente, con sesiones reales`() {
        val (ana, _) = conSesion()
        val (beto, _) = conSesion()
        val creado = ana.post("/api/v1/movimientos", movimientoJson())
        assertEquals(201, creado.estado())
        val id = JsonPath.read<Number>(creado.cuerpo(), "$.id").toLong()

        val ajeno = beto.get("/api/v1/movimientos/$id")
        val inexistente = beto.get("/api/v1/movimientos/${id + 10_000_000}")

        assertEquals(404, ajeno.estado())
        assertEquals(inexistente.cuerpo().replace(Regex("\\d+"), "N"), ajeno.cuerpo().replace(Regex("\\d+"), "N"))
        assertEquals(404, beto.enviar(HttpMethod.DELETE, "/api/v1/movimientos/$id").estado())
        assertEquals(200, ana.get("/api/v1/movimientos/$id").estado(), "el borrado ajeno no tuvo efecto")
        assertEquals(0, JsonPath.read<List<Any>>(beto.get("/api/v1/movimientos").cuerpo(), "$.elementos").size)
    }

    @Test
    fun `X-Usuario-Id no concede identidad`() {
        val (_, email) = conCuenta()
        val n = navegador()

        listOf("/api/v1/contexto", "/api/v1/movimientos", "/api/v1/deudas", "/api/v1/auth/yo").forEach { ruta ->
            val r = n.enviar(HttpMethod.GET, ruta, cabeceras = mapOf("X-Usuario-Id" to idDe(email).toString()))
            assertEquals(401, r.estado(), ruta)
            assertEquals("NO_AUTENTICADO", r.codigo())
        }
        // Tampoco con una sesion real: manda la sesion, no la cabecera.
        val (a, emailA) = conSesion()
        val (_, emailB) = conCuenta()
        val yo = a.enviar(HttpMethod.GET, "/api/v1/auth/yo", cabeceras = mapOf("X-Usuario-Id" to idDe(emailB).toString()))
        assertEquals(emailA, JsonPath.read<String>(yo.cuerpo(), "$.email"))
    }

    // --- Cabeceras y formato de las respuestas

    @Test
    fun `las respuestas de autenticacion, datos y errores no se almacenan en cache`() {
        val (n, email) = conSesion()
        val anonimo = navegador()

        val respuestas = listOf(
            "csrf" to anonimo.get("/api/v1/auth/csrf", csrf = null),
            "login erroneo" to anonimo.also { it.obtenerToken() }.iniciarSesion(email, "otra-clave-larga-9"),
            "yo" to n.get("/api/v1/auth/yo"),
            "datos financieros" to n.get("/api/v1/movimientos"),
            "periodo" to n.get("/api/v1/periodos/2026-10"),
            "401" to navegador().get("/api/v1/movimientos"),
            "403" to n.post("/api/v1/movimientos", movimientoJson(), csrf = null),
            "404" to n.get("/api/v1/movimientos/999999999"),
        )

        respuestas.forEach { (nombre, r) ->
            val cc = r.response.getHeader("Cache-Control").orEmpty()
            assertTrue("no-store" in cc, "$nombre sin no-store: '$cc'")
            assertEquals("nosniff", r.response.getHeader("X-Content-Type-Options"), nombre)
        }
    }

    @Test
    fun `no hay CORS ni redirecciones HTML`() {
        val n = navegador()

        val conOrigen = n.enviar(HttpMethod.GET, "/api/v1/auth/csrf", csrf = null, cabeceras = mapOf("Origin" to "https://sitio-ajeno.example"))
        val preflight = n.enviar(
            HttpMethod.OPTIONS, "/api/v1/movimientos", csrf = null,
            cabeceras = mapOf("Origin" to "https://sitio-ajeno.example", "Access-Control-Request-Method" to "POST"),
        )
        listOf(conOrigen, preflight).forEach {
            assertNull(it.response.getHeader("Access-Control-Allow-Origin"))
            assertNull(it.response.getHeader("Access-Control-Allow-Credentials"))
        }

        val navegacion = "text/html,application/xhtml+xml,*/*;q=0.8"
        listOf(
            n.enviar(HttpMethod.GET, "/api/v1/movimientos", accept = navegacion),
            n.also { it.obtenerToken() }.enviar(HttpMethod.POST, "/api/v1/movimientos", movimientoJson(), csrf = null, accept = navegacion),
            n.enviar(HttpMethod.GET, "/login", accept = navegacion),
            n.enviar(HttpMethod.GET, "/", accept = navegacion),
        ).forEach {
            assertTrue(it.response.status in setOf(401, 403), "estado ${it.response.status}")
            assertNull(it.response.getHeader("Location"), "no hay redireccion")
            assertTrue(it.response.contentType.orEmpty().startsWith("application/json"), "JSON, no HTML: ${it.response.contentType}")
            assertFalse("<html" in it.response.contentAsString.lowercase())
        }
        assertNull(n.sesion, "ninguna de estas peticiones crea sesion")
    }

    // --- Limites de intentos

    @Test
    fun `5 fallos bloquean la cuenta incluso con la contraseña correcta y desde otra IP`() {
        val (n, email) = conCuenta()
        repeat(5) { assertEquals(401, n.iniciarSesion(email, "incorrecta-numero-$it").estado()) }

        val bloqueado = n.iniciarSesion(email, clave)

        assertEquals(429, bloqueado.estado())
        assertEquals("DEMASIADOS_INTENTOS", bloqueado.codigo())
        val espera = bloqueado.response.getHeader("Retry-After")!!.toLong()
        assertTrue(espera in 1..900, "Retry-After=$espera")
        // Otra IP (otro navegador) tampoco puede entrar a esa cuenta: el limite por cuenta es independiente de la IP.
        val otro = navegador().also { it.obtenerToken() }
        assertEquals(429, otro.iniciarSesion(email, clave).estado())
        // Otra cuenta desde la misma IP bloqueada por cuenta, no por IP, sigue funcionando.
        val (_, emailB) = conCuenta()
        assertEquals(200, n.iniciarSesion(emailB, clave).estado())
        // Pasada la ventana, la cuenta se libera.
        reloj.instante = reloj.instante.plus(Duration.ofMinutes(16))
        assertEquals(200, otro.iniciarSesion(email, clave).estado())
    }

    @Test
    fun `un correo inexistente se limita igual que uno existente`() {
        val n = navegador().also { it.obtenerToken() }
        val inventado = correo()

        repeat(5) { assertEquals(401, n.iniciarSesion(inventado, "incorrecta-numero-$it").estado()) }

        assertEquals(429, n.iniciarSesion(inventado, clave).estado())
    }

    @Test
    fun `30 fallos desde una IP la bloquean aunque cada cuenta tenga pocos, sin confiar en X-Forwarded-For`() {
        val (valido, email) = conCuenta()
        val atacante = navegador().also { it.obtenerToken() }
        repeat(30) {
            val r = atacante.enviar(
                HttpMethod.POST, "/api/v1/auth/login", Navegador.cuerpoJson("email" to correo(), "password" to "incorrecta-numero-$it"),
                cabeceras = mapOf("X-Forwarded-For" to "203.0.113.$it"),
            )
            assertEquals(401, r.estado())
        }

        // Con una cuenta distinta (sin fallos) y la contraseña correcta, la IP sigue bloqueada, diga lo que diga X-Forwarded-For.
        val r = atacante.enviar(
            HttpMethod.POST, "/api/v1/auth/login", Navegador.cuerpoJson("email" to email, "password" to clave),
            cabeceras = mapOf("X-Forwarded-For" to "198.51.100.77"),
        )
        assertEquals(429, r.estado())
        // Otra direccion real no se ve afectada.
        assertEquals(200, valido.iniciarSesion(email, clave).estado())
    }

    @Test
    fun `el registro se limita por IP y cada intento cuenta`() {
        val n = navegador().also { it.obtenerToken() }
        // 10 intentos (invalidos: baratos y tambien cuentan).
        repeat(10) { assertEquals(422, n.registrar(correo(), "corta").estado()) }

        val r = n.registrar(correo(), clave)

        assertEquals(429, r.estado())
        assertEquals("DEMASIADOS_INTENTOS", r.codigo())
        assertNotNull(r.response.getHeader("Retry-After"))
    }
}
