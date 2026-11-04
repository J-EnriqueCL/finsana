package com.finsana.api

import com.finsana.shared.infrastructure.DevProfileGuard
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * Toda ruta exige una sesión autenticada. Aquí la autenticación se fija con las utilidades de spring-security-test
 * (la cadena de filtros es la real); el flujo completo con cookies está en SeguridadSesionApiTest.
 */
@Testcontainers(disabledWithoutDocker = true)
class IdentidadApiTest : ApiBase() {

    private val rutas = listOf(
        "/api/v1/contexto", "/api/v1/categorias", "/api/v1/movimientos", "/api/v1/periodos/2026-10",
        "/api/v1/periodos/2026-10/resumen", "/api/v1/deudas", "/api/v1/activos", "/api/v1/pasivos",
        "/api/v1/periodos/2026-10/analisis", "/api/v1/analisis/1",
    )

    @Test
    fun `todos los endpoints exigen sesion, tambien contexto y categorias`() {
        rutas.forEach { ruta ->
            GET(ruta, usuario = null)
                .andExpect(status().isUnauthorized)
                .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"))
        }
    }

    @Test
    fun `con sesion los mismos endpoints responden`() {
        val u = crearUsuario()
        GET("/api/v1/contexto", u).andExpect(status().isOk)
        GET("/api/v1/categorias", u).andExpect(status().isOk)
    }

    @Test
    fun `una sesion de un usuario que no existe no es identidad`() {
        GET("/api/v1/contexto", usuario = 987654321L)
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.codigo").value("NO_AUTENTICADO"))
    }

    @Test
    fun `un usuario inactivo no es identidad`() {
        val u = crearUsuario()
        GET("/api/v1/contexto", u).andExpect(status().isOk)

        jdbc.update("UPDATE usuario SET activo = FALSE WHERE id = ?", u)

        GET("/api/v1/contexto", u).andExpect(status().isUnauthorized)
    }

    @Test
    fun `el 401 llega antes que la validacion del cuerpo`() {
        POST("/api/v1/movimientos", usuario = null, cuerpo = """{"cuerpo":"invalido"}""")
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `una ruta inexistente no revela nada sin sesion y es 404 con sesion`() {
        GET("/api/v1/no-existe", usuario = null).andExpect(status().isUnauthorized)

        val u = crearUsuario()
        GET("/api/v1/no-existe", u)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.codigo").value("RUTA_NO_ENCONTRADA"))
    }

    // --- Guardia del perfil dev

    @Test
    fun `la guardia acepta direcciones locales`() {
        listOf("127.0.0.1", "localhost", "::1").forEach { DevProfileGuard.verificarDireccion(it) }
    }

    @Test
    fun `la guardia rechaza direcciones no locales, ausentes o desconocidas`() {
        listOf("0.0.0.0", "192.168.1.20", "10.0.0.5", "::", "", "  ", null, "host-que-no-existe.invalid").forEach {
            assertThrows<IllegalStateException>("debía rechazar '$it'") { DevProfileGuard.verificarDireccion(it) }
        }
    }
}
