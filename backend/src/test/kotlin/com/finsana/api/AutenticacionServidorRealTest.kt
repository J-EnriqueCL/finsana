package com.finsana.api

import com.finsana.IntegracionBase
import jakarta.servlet.ServletContext
import jakarta.servlet.http.HttpSessionEvent
import jakarta.servlet.http.HttpSessionListener
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Autenticación con un **servidor embebido real** (Tomcat en un puerto aleatorio) y PostgreSQL de Testcontainers, con un
 * cliente HTTP de verdad y una jarra de cookies manual: aquí se ven los atributos reales de `Set-Cookie` que fija
 * Tomcat, algo que MockMvc no ejecuta.
 *
 * Configuración de producción por defecto (cookie `Secure`); el cliente envía por HTTP porque no interpreta `Secure`.
 * Todas las peticiones salen de 127.0.0.1, así que comparten los límites de intentos: esta clase registra pocas cuentas
 * y hace pocos intentos fallidos a propósito.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = ["finsana.seguridad.registro-habilitado=true"])
@Testcontainers(disabledWithoutDocker = true)
class AutenticacionServidorRealTest : IntegracionBase() {

    @LocalServerPort
    var puerto: Int = 0

    @Autowired
    lateinit var contextoServlet: ServletContext

    private val clave = "una-clave-segura-1"
    private fun cliente() = ClienteHttp("http://localhost:$puerto")
    private fun correo() = "real-${UUID.randomUUID()}@finsana.test"

    private fun credenciales(email: String, password: String = clave) = Navegador.cuerpoJson("email" to email, "password" to password)

    private fun registrarYEntrar(c: ClienteHttp = cliente(), email: String = correo()): Pair<ClienteHttp, String> {
        c.obtenerToken()
        assertEquals(201, c.post("/api/v1/auth/registro", Navegador.cuerpoJson("email" to email, "password" to clave, "nombre" to "Real")).estado)
        assertEquals(200, c.post("/api/v1/auth/login", credenciales(email)).estado)
        c.obtenerToken()
        return c to email
    }

    private val gasto = """{"tipo":"GASTO","monto":"150.50","fecha":"2026-11-03","categoria":"ALIMENTACION"}"""

    @Test
    fun `flujo completo - CSRF, registro, login, cookie, yo, movimiento con CSRF nuevo, logout y sesion muerta`() {
        val c = cliente()
        val email = correo()

        // 1. CSRF: la cookie es legible por JavaScript, no es la de sesion, y no se crea sesion.
        val csrf = c.get("/api/v1/auth/csrf", csrf = null)
        assertEquals(200, csrf.estado)
        val tokenInicial = csrf.json("$.token")
        val cookieCsrf = csrf.cookie("XSRF-TOKEN")!!
        assertTrue("Path=/" in cookieCsrf && "SameSite=Strict" in cookieCsrf && "Secure" in cookieCsrf, cookieCsrf)
        assertFalse("HttpOnly" in cookieCsrf, "XSRF-TOKEN la lee JavaScript: $cookieCsrf")
        assertTrue(csrf.setCookie.none { it.startsWith("FINSANA_SESION") || it.startsWith("JSESSIONID") }, "pedir el token no crea sesion")
        assertTrue("no-store" in csrf.cabecera("Cache-Control").orEmpty())
        c.token = tokenInicial

        // 2. Registro: no inicia sesion.
        val registro = c.post("/api/v1/auth/registro", Navegador.cuerpoJson("email" to email, "password" to clave, "nombre" to "Real"))
        assertEquals(201, registro.estado)
        assertTrue(registro.setCookie.none { it.startsWith("FINSANA_SESION") }, "registrar no inicia sesion")
        assertEquals(401, c.get("/api/v1/auth/yo").estado)

        // 3. Login: cookie de sesion con atributos reales de Tomcat.
        val login = c.post("/api/v1/auth/login", credenciales(email))
        assertEquals(200, login.estado)
        val sesion = login.cookie("FINSANA_SESION")!!
        val atributos = sesion.split(";").map { it.trim() }
        assertTrue(atributos.first().length > "FINSANA_SESION=".length + 10, "id de sesion no vacio")
        assertTrue("HttpOnly" in atributos, sesion)
        assertTrue("Secure" in atributos, sesion)
        assertTrue("SameSite=Strict" in atributos, sesion)
        assertTrue("Path=/" in atributos, sesion)
        assertTrue(atributos.drop(1).none { it.startsWith("Domain", ignoreCase = true) }, "sin Domain: $sesion")
        assertTrue(atributos.drop(1).none { it.startsWith("Max-Age", ignoreCase = true) || it.startsWith("Expires", ignoreCase = true) }, "cookie de sesion del navegador: $sesion")
        assertTrue(login.setCookie.none { it.startsWith("JSESSIONID") })
        assertTrue("no-store" in login.cabecera("Cache-Control").orEmpty())
        val idSesionViejo = c.valorCookie("FINSANA_SESION")!!
        assertNotNull(idSesionViejo)
        assertNotEquals(tokenInicial, c.valorCookie("XSRF-TOKEN"), "el login renovo la cookie CSRF")

        // 4. yo con la cookie recibida.
        val yo = c.get("/api/v1/auth/yo")
        assertEquals(200, yo.estado)
        assertEquals(email, yo.json("$.email"))

        // 5. El token anterior ya no sirve.
        val conViejo = c.post("/api/v1/movimientos", gasto, csrf = tokenInicial)
        assertEquals(403, conViejo.estado)
        assertEquals("CSRF_INVALIDO", conViejo.json("$.codigo"))

        // 6. Con el token nuevo se crea un movimiento.
        val nuevo = c.obtenerToken()
        assertNotEquals(tokenInicial, nuevo)
        val movimiento = c.post("/api/v1/movimientos", gasto, csrf = nuevo)
        assertEquals(201, movimiento.estado, movimiento.cuerpo)
        assertEquals(1, com.jayway.jsonpath.JsonPath.read<Int>(c.get("/api/v1/movimientos").cuerpo, "$.total"), "el movimiento creado con el token nuevo quedo guardado")
        assertEquals(email, c.get("/api/v1/auth/yo").json("$.email"), "la sesion sigue viva tras operar")

        // 7. Logout: 204 y expiracion de las dos cookies con atributos compatibles.
        val logout = c.post("/api/v1/auth/logout")
        assertEquals(204, logout.estado)
        val borradoSesion = logout.cookie("FINSANA_SESION")!!
        listOf("Max-Age=0", "Path=/", "HttpOnly", "Secure", "SameSite=Strict").forEach { assertTrue(it in borradoSesion, "falta '$it' en $borradoSesion") }
        assertTrue("Expires=" in borradoSesion && "1970" in borradoSesion, borradoSesion)
        assertTrue("Domain" !in borradoSesion)
        val borradoCsrf = logout.cookie("XSRF-TOKEN")!!
        assertTrue("Max-Age=0" in borradoCsrf && "Path=/" in borradoCsrf, borradoCsrf)
        assertNull(c.valorCookie("FINSANA_SESION"), "el cliente descarta la cookie de sesion")
        assertNull(c.valorCookie("XSRF-TOKEN"), "el cliente descarta la cookie CSRF")

        // 8. La sesion anterior ya no autentica aunque alguien conserve su cookie.
        val reutilizada = c.enviar("GET", "/api/v1/auth/yo", cookiesExtra = mapOf("FINSANA_SESION" to idSesionViejo))
        assertEquals(401, reutilizada.estado)
        assertEquals(401, c.enviar("GET", "/api/v1/movimientos", cookiesExtra = mapOf("FINSANA_SESION" to idSesionViejo)).estado)
        assertEquals(204, c.also { it.obtenerToken() }.enviar("POST", "/api/v1/auth/logout", cookiesExtra = mapOf("FINSANA_SESION" to idSesionViejo)).estado, "logout idempotente")
    }

    @Test
    fun `fallos de autenticacion no crean sesion ni cookie de sesion`() {
        val c = cliente().also { it.obtenerToken() }

        val r = c.post("/api/v1/auth/login", credenciales(correo()))

        assertEquals(401, r.estado)
        assertEquals("CREDENCIALES_INVALIDAS", r.json("$.codigo"))
        assertTrue(r.setCookie.none { it.startsWith("FINSANA_SESION") || it.startsWith("JSESSIONID") })
        assertTrue("no-store" in r.cabecera("Cache-Control").orEmpty())
        assertNull(r.cabecera("Location"))
    }

    @Test
    fun `una sesion plantada por un atacante no es adoptada al iniciar sesion`() {
        val c = cliente()
        val email = correo()
        c.obtenerToken()
        c.post("/api/v1/auth/registro", Navegador.cuerpoJson("email" to email, "password" to clave, "nombre" to "Real"))
        c.fijarCookie("FINSANA_SESION", "ID-ELEGIDO-POR-EL-ATACANTE")

        val login = c.post("/api/v1/auth/login", credenciales(email))

        assertEquals(200, login.estado)
        val emitida = login.cookie("FINSANA_SESION")!!
        assertFalse("ID-ELEGIDO-POR-EL-ATACANTE" in emitida, "el id lo genera el servidor: $emitida")
        assertEquals(401, cliente().enviar("GET", "/api/v1/auth/yo", cookiesExtra = mapOf("FINSANA_SESION" to "ID-ELEGIDO-POR-EL-ATACANTE")).estado)
    }

    @Test
    fun `una cookie inventada no autentica y el id de sesion en la URL tampoco`() {
        val (c, _) = registrarYEntrar()
        val id = c.valorCookie("FINSANA_SESION")!!
        val sinCookies = cliente()

        assertEquals(401, sinCookies.enviar("GET", "/api/v1/auth/yo", cookiesExtra = mapOf("FINSANA_SESION" to "inventada")).estado)
        val enUrl = sinCookies.enviar("GET", "/api/v1/auth/yo;jsessionid=$id")
        assertTrue(enUrl.estado == 400 || enUrl.estado == 401, "el id en la URL no autentica: ${enUrl.estado}")
        assertEquals(401, sinCookies.enviar("GET", "/api/v1/auth/yo?FINSANA_SESION=$id&jsessionid=$id").estado)
    }

    @Test
    fun `PC y celular tienen sesiones independientes`() {
        val (pc, email) = registrarYEntrar()
        val celular = cliente().also { it.obtenerToken() }
        assertEquals(200, celular.post("/api/v1/auth/login", credenciales(email)).estado)
        celular.obtenerToken()
        assertNotEquals(pc.valorCookie("FINSANA_SESION"), celular.valorCookie("FINSANA_SESION"))

        assertEquals(204, celular.post("/api/v1/auth/logout").estado)

        assertEquals(401, celular.get("/api/v1/auth/yo").estado)
        assertEquals(200, pc.get("/api/v1/auth/yo").estado, "cerrar sesion en el celular no cierra la del PC")
    }

    @Test
    fun `el aislamiento entre usuarios se mantiene con sesiones reales`() {
        val (ana, _) = registrarYEntrar()
        val (beto, _) = registrarYEntrar()
        val creado = ana.post("/api/v1/movimientos", gasto)
        assertEquals(201, creado.estado, creado.cuerpo)
        val id = creado.json("$.id")

        assertEquals(404, beto.get("/api/v1/movimientos/$id").estado)
        assertEquals(404, beto.enviar("DELETE", "/api/v1/movimientos/$id").estado)
        assertEquals(0, com.jayway.jsonpath.JsonPath.read<List<Any>>(beto.get("/api/v1/movimientos").cuerpo, "$.elementos").size)
        assertEquals(200, ana.get("/api/v1/movimientos/$id").estado)
    }

    @Test
    fun `la inactividad configurada es de 2 horas y se aplica al contenedor`() {
        // Comprueba el valor configurado en Tomcat; la expiracion real se verifica con un timeout breve en SesionExpiraServidorRealTest.
        assertEquals(120, contextoServlet.sessionTimeout)
    }
}

/** Sustituye el timeout de cada sesión por 2 s, SOLO en esta prueba, para observar la expiración real de Tomcat. */
@TestConfiguration
class SesionCortaConfig {
    @Bean
    fun sesionCorta(): HttpSessionListener = object : HttpSessionListener {
        override fun sessionCreated(evento: HttpSessionEvent) {
            evento.session.maxInactiveInterval = 2
        }
    }
}

/**
 * Expiración por inactividad con Tomcat real. Usa un timeout de 2 segundos exclusivo de esta prueba (el valor de
 * producción, 2 horas, no se espera: lo cubre la comprobación de configuración de [AutenticacionServidorRealTest]).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = ["finsana.seguridad.registro-habilitado=true"])
@Import(SesionCortaConfig::class)
@Testcontainers(disabledWithoutDocker = true)
class SesionExpiraServidorRealTest : IntegracionBase() {

    @LocalServerPort
    var puerto: Int = 0

    @Test
    fun `la sesion inactiva expira y la actividad la mantiene`() {
        val c = ClienteHttp("http://localhost:$puerto").also { it.obtenerToken() }
        val email = "expira-${UUID.randomUUID()}@finsana.test"
        val clave = "una-clave-segura-1"
        assertEquals(201, c.post("/api/v1/auth/registro", Navegador.cuerpoJson("email" to email, "password" to clave, "nombre" to "X")).estado)
        assertEquals(200, c.post("/api/v1/auth/login", Navegador.cuerpoJson("email" to email, "password" to clave)).estado)

        // Con actividad cada 1,2 s la sesion sigue viva mas alla de los 2 s.
        repeat(3) {
            Thread.sleep(1_200)
            assertEquals(200, c.get("/api/v1/auth/yo").estado, "la actividad renueva la inactividad")
        }
        // Sin actividad durante mas de 2 s expira.
        Thread.sleep(3_500)
        val r = c.get("/api/v1/auth/yo")

        assertEquals(401, r.estado, "sesion expirada por inactividad")
        assertEquals(401, c.get("/api/v1/movimientos").estado)
    }
}
