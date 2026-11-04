package com.finsana.api

import com.finsana.IntegracionBase
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ni contraseñas, hashes, identificadores de sesión ni tokens CSRF deben aparecer en los registros, ni siquiera con el
 * nivel DEBUG de la aplicación, de Spring Security y de Spring Web (el más detallado que se usaría al diagnosticar).
 * Se usa un servidor real porque solo Tomcat genera identificadores de sesión verdaderos (los de MockMvc son enteros
 * pequeños que aparecerían por casualidad en cualquier línea).
 */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension::class)
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "finsana.seguridad.registro-habilitado=true",
        "logging.level.com.finsana=DEBUG",
        "logging.level.org.springframework.security=DEBUG",
        "logging.level.org.springframework.web=DEBUG",
    ],
)
class SeguridadLogsTest : IntegracionBase() {

    @LocalServerPort
    var puerto: Int = 0

    @Autowired
    lateinit var mvc: MockMvc

    @Test
    fun `los registros no contienen secretos durante registro, login, fallos, operacion y logout`(salida: CapturedOutput) {
        val c = ClienteHttp("http://localhost:$puerto")
        val email = "logs-${UUID.randomUUID()}@finsana.test"
        val claveSecreta = "Cl4ve-Sup3r-Secreta-9"
        val claveErronea = "Intento-Erroneo-Muy-Distinto-7"
        val tokenEquivocado = "token-equivocado-1234567890"

        val tokenInicial = c.obtenerToken()
        assertEquals(201, c.post("/api/v1/auth/registro", Navegador.cuerpoJson("email" to email, "password" to claveSecreta, "nombre" to "Ana Logs")).estado)
        assertEquals(401, c.post("/api/v1/auth/login", Navegador.cuerpoJson("email" to email, "password" to claveErronea)).estado)
        assertEquals(422, c.post("/api/v1/auth/registro", Navegador.cuerpoJson("email" to "otro-${UUID.randomUUID()}@finsana.test", "password" to "corta", "nombre" to "X")).estado)
        assertEquals(200, c.post("/api/v1/auth/login", Navegador.cuerpoJson("email" to email, "password" to claveSecreta)).estado)
        val idSesion = c.valorCookie("FINSANA_SESION")!!
        val tokenNuevo = c.obtenerToken()
        assertEquals(201, c.post("/api/v1/movimientos", """{"tipo":"GASTO","monto":"987.65","fecha":"2026-11-03","categoria":"ALIMENTACION"}""").estado)
        assertEquals(403, c.post("/api/v1/movimientos", "{}", csrf = tokenEquivocado).estado)
        val hash = jdbc.queryForObject("SELECT password_hash FROM usuario WHERE lower(email) = ?", String::class.java, email)!!
        assertEquals(204, c.post("/api/v1/auth/logout").estado)

        val log = salida.all
        assertTrue(log.isNotBlank(), "la captura debe contener algo (si no, la prueba no demuestra nada)")
        assertTrue("DEBUG" in log, "el nivel DEBUG debe estar activo para que la prueba tenga valor")
        assertTrue(idSesion.length >= 16 && tokenNuevo.length >= 16, "identificadores reales, no valores triviales")
        listOf(
            "contraseña" to claveSecreta, "contraseña errónea" to claveErronea, "hash completo" to hash,
            "cuerpo del hash" to hash.substringAfterLast('$'), "id de sesion" to idSesion,
            "token CSRF inicial" to tokenInicial, "token CSRF nuevo" to tokenNuevo, "token equivocado" to tokenEquivocado,
        ).forEach { (que, valor) ->
            assertFalse(valor in log, "el registro contiene $que: " + log.lines().filter { valor in it }.take(3).joinToString(" || ") { it.take(300) })
        }
        assertFalse("\$2a\$" in log, "ningun hash bcrypt en el registro")
        assertFalse("987.65" in log, "ningun dato financiero del cuerpo en el registro: " + log.lines().filter { "987.65" in it }.take(4).joinToString(" || ") { it.take(400) })
    }

    @Test
    fun `el id de una sesion previa tampoco aparece en el registro al rotarlo`(salida: CapturedOutput) {
        val n = Navegador(mvc).also { it.obtenerToken() }
        val email = "logs2-${UUID.randomUUID()}@finsana.test"
        assertEquals(201, n.registrar(email, "Cl4ve-Sup3r-Secreta-9").response.status)
        val plantada = "SESION-PLANTADA-${UUID.randomUUID()}"
        n.sesion = MockHttpSession(null, plantada)

        assertEquals(200, n.iniciarSesion(email, "Cl4ve-Sup3r-Secreta-9").response.status)

        assertTrue("DEBUG" in salida.all)
        assertFalse(plantada in salida.all, "el id de la sesion anterior aparece en el registro")
    }
}
