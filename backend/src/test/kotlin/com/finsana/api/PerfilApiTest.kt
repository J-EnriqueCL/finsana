package com.finsana.api

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.finsana.GanchosPruebas
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertEquals

/** `GET`/`PUT /perfil`: reemplazo completo, validación estricta, aislado por usuario y sin efecto sobre el análisis. */
@Testcontainers(disabledWithoutDocker = true)
class PerfilApiTest : ApiBase() {

    @BeforeEach
    fun prepararEntorno() {
        fijarReloj()
        GanchosPruebas.reiniciar()
    }

    @AfterEach
    fun limpiarEntorno() {
        fijarReloj()
        GanchosPruebas.reiniciar()
    }

    private fun cuerpo(
        enfoque: String = "\"COMPLETO\"",
        vista: String = "\"DETALLADA\"",
        explicacion: String = "\"VARIAS_OPCIONES\"",
        gastos: String = "true",
        deudas: String = "true",
        reserva: String = "true",
        inversiones: String = "false",
        analisis: String = "true",
        extra: String = "",
    ) = """{"enfoque":$enfoque,"vista":$vista,"explicacion":$explicacion,"moduloGastos":$gastos,"moduloDeudas":$deudas,
        |"moduloReserva":$reserva,"moduloInversiones":$inversiones,"moduloAnalisis":$analisis$extra}""".trimMargin()

    @Test
    fun `sin perfil la consulta dice no configurado`() {
        val u = crearUsuario()
        GET("/api/v1/perfil", u)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.configurado").value(false))
            .andExpect(jsonPath("$.perfil").doesNotExist())
    }

    @Test
    fun `sin sesion responde 401`() {
        GET("/api/v1/perfil", null).andExpect(status().isUnauthorized)
        PUT("/api/v1/perfil", null, cuerpo()).andExpect(status().isUnauthorized)
    }

    @Test
    fun `guarda y devuelve el perfil, y un segundo PUT lo reemplaza entero`() {
        val u = crearUsuario()
        PUT("/api/v1/perfil", u, cuerpo())
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.configurado").value(true))
            .andExpect(jsonPath("$.perfil.moduloAnalisis").value(true))

        PUT("/api/v1/perfil", u, cuerpo(vista = "\"SENCILLA\"", deudas = "false", reserva = "false", analisis = "false", enfoque = "\"AHORRO\""))
            .andExpect(status().isOk)

        GET("/api/v1/perfil", u)
            .andExpect(jsonPath("$.configurado").value(true))
            .andExpect(jsonPath("$.perfil.enfoque").value("AHORRO"))
            .andExpect(jsonPath("$.perfil.vista").value("SENCILLA"))
            .andExpect(jsonPath("$.perfil.moduloDeudas").value(false))
            .andExpect(jsonPath("$.perfil.moduloReserva").value(false))
            .andExpect(jsonPath("$.perfil.moduloAnalisis").value(false))
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM perfil_financiero WHERE usuario_id = ?", Int::class.javaObjectType, u))
    }

    @Test
    fun `dos usuarios no ven el perfil del otro`() {
        val a = crearUsuario()
        val b = crearUsuario()
        PUT("/api/v1/perfil", a, cuerpo(vista = "\"SENCILLA\"")).andExpect(status().isOk)

        GET("/api/v1/perfil", b).andExpect(jsonPath("$.configurado").value(false))

        PUT("/api/v1/perfil", b, cuerpo(vista = "\"DETALLADA\"", enfoque = "\"DEUDAS\"")).andExpect(status().isOk)
        GET("/api/v1/perfil", a)
            .andExpect(jsonPath("$.perfil.vista").value("SENCILLA"))
            .andExpect(jsonPath("$.perfil.enfoque").value("COMPLETO"))
        GET("/api/v1/perfil", b)
            .andExpect(jsonPath("$.perfil.vista").value("DETALLADA"))
            .andExpect(jsonPath("$.perfil.enfoque").value("DEUDAS"))
    }

    @Test
    fun `rechaza propiedades desconocidas, entre ellas usuarioId`() {
        val u = crearUsuario()
        val otro = crearUsuario()
        PUT("/api/v1/perfil", u, cuerpo(extra = ",\"usuarioId\":$otro"))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        PUT("/api/v1/perfil", u, cuerpo(extra = ",\"moduloMetas\":true"))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        GET("/api/v1/perfil", u).andExpect(jsonPath("$.configurado").value(false))
    }

    @Test
    fun `rechaza valores invalidos, nulos y campos que faltan`() {
        val u = crearUsuario()
        PUT("/api/v1/perfil", u, cuerpo(enfoque = "\"TODO\"")).andExpect(status().isBadRequest)
        PUT("/api/v1/perfil", u, cuerpo(vista = "\"sencilla\"")).andExpect(status().isBadRequest)
        PUT("/api/v1/perfil", u, cuerpo(explicacion = "7")).andExpect(status().isBadRequest)
        PUT("/api/v1/perfil", u, cuerpo(inversiones = "\"si\"")).andExpect(status().isBadRequest)
        PUT("/api/v1/perfil", u, cuerpo(enfoque = "null"))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("VALIDACION_FALLIDA"))
        PUT("/api/v1/perfil", u, cuerpo(analisis = "null")).andExpect(status().isBadRequest)
        PUT("/api/v1/perfil", u, """{"enfoque":"COMPLETO"}""").andExpect(status().isBadRequest)
        PUT("/api/v1/perfil", u, "{}").andExpect(status().isBadRequest)
        PUT("/api/v1/perfil", u, "no es json").andExpect(status().isBadRequest)
        GET("/api/v1/perfil", u).andExpect(jsonPath("$.configurado").value(false))
    }

    @Test
    fun `gastos no puede desactivarse`() {
        val u = crearUsuario()
        PUT("/api/v1/perfil", u, cuerpo(gastos = "false", analisis = "false"))
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("MODULO_GASTOS_OBLIGATORIO"))
        GET("/api/v1/perfil", u).andExpect(jsonPath("$.configurado").value(false))
    }

    @Test
    fun `analisis requiere deudas y reserva activas`() {
        val u = crearUsuario()
        PUT("/api/v1/perfil", u, cuerpo(deudas = "false"))
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("ANALISIS_REQUIERE_DEUDAS_Y_RESERVA"))
        PUT("/api/v1/perfil", u, cuerpo(reserva = "false"))
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("ANALISIS_REQUIERE_DEUDAS_Y_RESERVA"))
        GET("/api/v1/perfil", u).andExpect(jsonPath("$.configurado").value(false))
    }

    /** La base tambien defiende las dos reglas (defensa adicional, no sustituye al dominio). */
    @Test
    fun `la base rechaza un perfil que incumple las reglas`() {
        val u = crearUsuario()
        val insertar = { gastos: Boolean, deudas: Boolean, analisis: Boolean ->
            jdbc.update(
                "INSERT INTO perfil_financiero (usuario_id, enfoque, vista, explicacion, mod_gastos, mod_deudas, mod_reserva, mod_inversiones, " +
                    "mod_analisis, creado_en, actualizado_en) VALUES (?, 'COMPLETO', 'DETALLADA', 'UNA_ACCION', ?, ?, true, false, ?, now(), now())",
                u, gastos, deudas, analisis,
            )
        }
        org.junit.jupiter.api.assertThrows<org.springframework.dao.DataIntegrityViolationException> { insertar(false, true, false) }
        org.junit.jupiter.api.assertThrows<org.springframework.dao.DataIntegrityViolationException> { insertar(true, false, true) }
    }

    private fun sinCamposVolatiles(nodo: JsonNode): JsonNode {
        if (nodo is ObjectNode) {
            listOf("id", "analisisId", "creadoEn").forEach { nodo.remove(it) }
            nodo.elements().forEach { sinCamposVolatiles(it) }
        } else {
            nodo.elements().forEach { sinCamposVolatiles(it) }
        }
        return nodo
    }

    @Test
    fun `el mismo analisis produce resultados identicos con distintos perfiles`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val mapeador = ObjectMapper()
        fun analizar() = mapeador.readTree(
            POST("/api/v1/periodos/2026-10/analisis", u).andExpect(status().isCreated).andReturn().response.contentAsString,
        ).let { sinCamposVolatiles(it) }

        val sinPerfil = analizar()
        PUT("/api/v1/perfil", u, cuerpo(vista = "\"SENCILLA\"", enfoque = "\"AHORRO\"", explicacion = "\"SOLO_ALERTAS\"")).andExpect(status().isOk)
        val conPerfilSencillo = analizar()
        PUT("/api/v1/perfil", u, cuerpo(deudas = "false", reserva = "false", analisis = "false", inversiones = "true"))
            .andExpect(status().isOk)
        val conModulosApagados = analizar()

        assertEquals(sinPerfil, conPerfilSencillo)
        assertEquals(sinPerfil, conModulosApagados)
    }
}
