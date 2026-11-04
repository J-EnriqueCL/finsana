package com.finsana.usuario.infrastructure

import com.fasterxml.jackson.databind.ObjectMapper
import com.finsana.shared.api.ErrorResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.security.web.csrf.CsrfException

/*
 * Respuestas JSON de los rechazos que ocurren en la cadena de filtros, antes de llegar a un controlador (por eso
 * el @RestControllerAdvice no los ve). Mismo formato `{codigo, mensaje, detalles}`; nunca una redirección ni HTML.
 * Los mensajes son constantes: no repiten nada de la petición.
 */

private fun escribir(respuesta: HttpServletResponse, mapper: ObjectMapper, estado: HttpStatus, error: ErrorResponse) {
    respuesta.status = estado.value()
    respuesta.contentType = MediaType.APPLICATION_JSON_VALUE
    respuesta.characterEncoding = Charsets.UTF_8.name()
    mapper.writeValue(respuesta.outputStream, error)
}

/** 401: no hay sesión válida. No envía `WWW-Authenticate`, para que el navegador no abra un diálogo de Basic. */
class EntradaNoAutenticada(private val mapper: ObjectMapper) : AuthenticationEntryPoint {
    override fun commence(peticion: HttpServletRequest, respuesta: HttpServletResponse, e: AuthenticationException) =
        escribir(respuesta, mapper, HttpStatus.UNAUTHORIZED, ErrorResponse("NO_AUTENTICADO", "Se requiere iniciar sesión"))
}

/** 403: rechazo del filtro CSRF (`CSRF_INVALIDO`) o de la autorización (`ACCESO_DENEGADO`). */
class AccesoDenegadoJson(private val mapper: ObjectMapper) : AccessDeniedHandler {
    override fun handle(peticion: HttpServletRequest, respuesta: HttpServletResponse, e: AccessDeniedException) {
        val error = if (e is CsrfException) {
            ErrorResponse("CSRF_INVALIDO", "Falta el token CSRF o no es válido. Solicita uno en GET /api/v1/auth/csrf y repite la petición")
        } else {
            ErrorResponse("ACCESO_DENEGADO", "No tienes permiso para esta operación")
        }
        escribir(respuesta, mapper, HttpStatus.FORBIDDEN, error)
    }
}
