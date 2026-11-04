package com.finsana.api

import com.finsana.IntegracionBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import com.finsana.usuario.infrastructure.PrincipalFinSana
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import jakarta.servlet.http.Cookie
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * Base de las pruebas HTTP: contexto completo con la cadena de seguridad real (sesión, CSRF, filtro de usuario activo), MockMvc y
 * PostgreSQL de Testcontainers. Las peticiones llevan un usuario autenticado con las utilidades de spring-security-test
 * (`authentication(...)`) y un token CSRF en cabecera; los flujos de registro, inicio y cierre de sesión con cookies
 * reales se prueban en SeguridadSesionApiTest y AutenticacionServidorRealTest. El reloj está fijado en 2026-11-03 12:00 en Mazatlán.
 */
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
abstract class ApiBase : IntegracionBase() {

    @Autowired
    protected lateinit var mvc: MockMvc

    protected fun GET(ruta: String, usuario: Long?): ResultActions = mvc.perform(con(get(ruta), usuario))

    protected fun DELETE(ruta: String, usuario: Long?): ResultActions = mvc.perform(con(delete(ruta), usuario))

    protected fun POST(ruta: String, usuario: Long?, cuerpo: String? = null): ResultActions =
        mvc.perform(conCuerpo(post(ruta), usuario, cuerpo))

    protected fun PUT(ruta: String, usuario: Long?, cuerpo: String? = null): ResultActions =
        mvc.perform(conCuerpo(put(ruta), usuario, cuerpo))

    protected fun PATCH(ruta: String, usuario: Long?, cuerpo: String? = null): ResultActions =
        mvc.perform(conCuerpo(patch(ruta), usuario, cuerpo))

    /** Contexto de un usuario autenticado, como si tuviera una sesión válida (el principal real, sin hash). */
    protected fun sesionDe(usuario: Long) = authentication(
        UsernamePasswordAuthenticationToken.authenticated(
            PrincipalFinSana(usuario, "usuario-$usuario@finsana.test", "Test"), null, PrincipalFinSana.AUTORIDADES,
        ),
    )

    private fun con(peticion: MockHttpServletRequestBuilder, usuario: Long?): MockHttpServletRequestBuilder =
        peticion.accept(MediaType.APPLICATION_JSON).conCsrf().also { if (usuario != null) it.with(sesionDe(usuario)) }

    /**
     * Token CSRF por doble envio, como lo hace el cliente real: la misma cadena en la cookie `XSRF-TOKEN` y en la
     * cabecera `X-XSRF-TOKEN`. Se evita a proposito `csrf()` de spring-security-test: sustituye de forma permanente el
     * repositorio de tokens del filtro CSRF compartido por todo el contexto cacheado de Spring y desactivaria el
     * repositorio real (cookie) en las demas clases de prueba.
     */
    private fun MockHttpServletRequestBuilder.conCsrf(): MockHttpServletRequestBuilder =
        cookie(Cookie("XSRF-TOKEN", TOKEN_CSRF_PRUEBA)).header("X-XSRF-TOKEN", TOKEN_CSRF_PRUEBA)

    private fun conCuerpo(peticion: MockHttpServletRequestBuilder, usuario: Long?, cuerpo: String?): MockHttpServletRequestBuilder =
        con(peticion, usuario).also { if (cuerpo != null) it.contentType(MediaType.APPLICATION_JSON).content(cuerpo) }

    protected companion object {
        const val TOKEN_CSRF_PRUEBA = "token-csrf-de-prueba"
    }

    /** Cuerpo de un movimiento como JSON de texto. */
    protected fun movimientoJson(
        tipo: String = "GASTO",
        monto: String = "150.50",
        fecha: String = "2026-11-03",
        categoria: String? = "ALIMENTACION",
        deudaId: Long? = null,
        concepto: String? = null,
        extra: String = "",
    ): String = buildString {
        append("""{"tipo":"$tipo","monto":"$monto","fecha":"$fecha"""")
        categoria?.let { append(""","categoria":"$it"""") }
        deudaId?.let { append(""","deudaId":$it""") }
        concepto?.let { append(""","concepto":"$it"""") }
        append(extra)
        append("}")
    }

    /** Crea un movimiento por la API y devuelve su id. */
    protected fun crearMovimiento(usuario: Long, json: String): Long {
        val respuesta = POST("/api/v1/movimientos", usuario, json).andReturn().response
        check(respuesta.status == 201) { "No se pudo crear el movimiento (${respuesta.status}): ${respuesta.contentAsString}" }
        return Regex(""""id":(\d+)""").find(respuesta.contentAsString)!!.groupValues[1].toLong()
    }
}
