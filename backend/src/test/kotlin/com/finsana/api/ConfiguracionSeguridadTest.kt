package com.finsana.api

import com.finsana.IntegracionBase
import com.finsana.usuario.infrastructure.SeguridadProperties
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.web.ServerProperties
import org.springframework.boot.web.server.Cookie
import org.springframework.boot.web.servlet.server.Session
import org.springframework.core.env.Environment
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Configuración de producción (perfil por defecto): atributos de la cookie de sesión, inactividad y valores por
 * defecto. Verifica la configuración efectiva; la expiración real se prueba en SesionExpiraServidorRealTest.
 */
@Testcontainers(disabledWithoutDocker = true)
class ConfiguracionSeguridadTest : IntegracionBase() {

    @Autowired
    lateinit var servidor: ServerProperties

    @Autowired
    lateinit var seguridad: SeguridadProperties

    @Autowired
    lateinit var entorno: Environment

    @Test
    fun `la cookie de sesion por defecto es HttpOnly, Secure, SameSite Strict, con ruta y sin dominio ni caducidad fija`() {
        val c = servidor.servlet.session.cookie

        assertEquals("FINSANA_SESION", c.name)
        assertEquals(true, c.httpOnly)
        assertEquals(true, c.secure, "Secure por defecto: solo el perfil dev lo desactiva")
        assertEquals(Cookie.SameSite.STRICT, c.sameSite)
        assertEquals("/", c.path)
        assertNull(c.domain, "sin Domain: la cookie queda ligada al host exacto")
        assertNull(c.maxAge, "sin Max-Age: cookie de sesion del navegador")
    }

    @Test
    fun `la sesion expira por 2 horas de inactividad, vive en memoria y no usa la URL`() {
        val s = servidor.servlet.session

        assertEquals(Duration.ofHours(2), s.timeout)
        assertEquals(false, s.isPersistent, "no se guardan sesiones a disco al apagar")
        assertEquals(setOf(Session.SessionTrackingMode.COOKIE), s.trackingModes?.toSet())
    }

    @Test
    fun `el registro esta cerrado por defecto y los limites son los acordados`() {
        // El contexto de pruebas lo abre explicitamente; el valor por defecto se lee del YAML de la aplicacion.
        val yaml = org.springframework.core.io.ClassPathResource("application.yml").inputStream.bufferedReader().readText()
        assertTrue("registro-habilitado: \${FINSANA_REGISTRO_HABILITADO:false}" in yaml, "el registro debe estar cerrado por defecto")
        assertTrue(entorno.activeProfiles.none { it == "dev" })
        val i = seguridad.intentos
        assertEquals(5, i.fallosPorCuenta)
        assertEquals(30, i.fallosPorIp)
        assertEquals(Duration.ofMinutes(15), i.ventana)
    }
}

/** Con el registro cerrado por configuración (`FINSANA_REGISTRO_HABILITADO=false`), registrar es 403 y no crea nada. */
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@org.springframework.boot.test.context.SpringBootTest(properties = ["finsana.seguridad.registro-habilitado=false"])
class RegistroCerradoApiTest : IntegracionBase() {

    @Autowired
    lateinit var mvc: MockMvc

    @Test
    fun `el registro cerrado responde 403 REGISTRO_DESHABILITADO y no crea usuarios`() {
        val n = Navegador(mvc).also { it.obtenerToken() }
        val antes = jdbc.queryForObject("SELECT count(*) FROM usuario", Int::class.javaObjectType)

        val r = n.registrar("cerrado-${System.nanoTime()}@finsana.test", "una-clave-segura-1")

        assertEquals(403, r.response.status)
        assertTrue("REGISTRO_DESHABILITADO" in r.response.contentAsString)
        assertEquals(antes, jdbc.queryForObject("SELECT count(*) FROM usuario", Int::class.javaObjectType))
    }

    @Test
    fun `iniciar sesion con una cuenta existente sigue funcionando con el registro cerrado`() {
        val email = "existente-${System.nanoTime()}@finsana.test"
        val hash = org.springframework.security.crypto.factory.PasswordEncoderFactories.createDelegatingPasswordEncoder().encode("una-clave-segura-1")
        jdbc.update("INSERT INTO usuario (email, password_hash, nombre) VALUES (?, ?, 'X')", email, hash)
        val n = Navegador(mvc).also { it.obtenerToken() }

        assertEquals(200, n.iniciarSesion(email, "una-clave-segura-1").response.status)
    }
}

/**
 * Perfil `dev`: sirve para probar en local por HTTP. Cambia solo la cookie (sin Secure), la dirección de escucha y la
 * apertura del registro; no concede identidad alguna.
 */
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers(disabledWithoutDocker = true)
class PerfilDevSeguridadTest : IntegracionBase() {

    @Autowired
    lateinit var mvc: MockMvc

    @Autowired
    lateinit var servidor: ServerProperties

    @Autowired
    lateinit var entorno: Environment

    @Test
    fun `el perfil dev desactiva Secure solo en local, abre el registro y no cambia lo demas`() {
        assertEquals("127.0.0.1", entorno.getProperty("server.address"))
        assertEquals(false, servidor.servlet.session.cookie.secure)
        assertEquals(Cookie.SameSite.STRICT, servidor.servlet.session.cookie.sameSite)
        assertEquals(true, servidor.servlet.session.cookie.httpOnly)
        assertEquals(Duration.ofHours(2), servidor.servlet.session.timeout)
        assertEquals("true", entorno.getProperty("finsana.seguridad.registro-habilitado"))
    }

    @Test
    fun `el perfil dev no concede identidad y X-Usuario-Id se ignora`() {
        val u = crearUsuario()

        listOf("/api/v1/contexto", "/api/v1/movimientos", "/api/v1/auth/yo").forEach { ruta ->
            mvc.perform(get(ruta).accept(MediaType.APPLICATION_JSON).header("X-Usuario-Id", u.toString()))
                .andExpect(status().isUnauthorized)
        }
    }

    @Test
    fun `la cookie CSRF de dev tampoco lleva Secure`() {
        val n = Navegador(mvc)
        n.obtenerToken()
        val cookie = n.ultimasCabecerasSetCookie.single { it.startsWith("XSRF-TOKEN=") }

        assertTrue("Secure" !in cookie, cookie)
        assertEquals("Strict", n.ultimaRespuesta!!.response.getCookie("XSRF-TOKEN")!!.getAttribute("SameSite"))
    }
}
