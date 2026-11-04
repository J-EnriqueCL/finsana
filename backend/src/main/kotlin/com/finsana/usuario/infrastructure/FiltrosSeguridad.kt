package com.finsana.usuario.infrastructure

import com.finsana.usuario.domain.UsuarioRepositorio
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.boot.web.server.Cookie
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.logout.LogoutHandler
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Corta el acceso de un usuario que dejó de estar activo aunque conserve una sesión: comprueba su estado **una vez
 * por petición** y, si ya no está activo, invalida la sesión y deja la petición sin autenticar (la cadena responde 401).
 * No consulta nada en peticiones anónimas.
 */
class FiltroUsuarioActivo(private val usuarios: UsuarioRepositorio) : OncePerRequestFilter() {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun doFilterInternal(peticion: HttpServletRequest, respuesta: HttpServletResponse, cadena: FilterChain) {
        val principal = SecurityContextHolder.getContext().authentication?.principal as? PrincipalFinSana
        if (principal != null && !usuarios.existeActivo(principal.id)) {
            log.info("Sesión descartada: el usuario {} ya no está activo", principal.id)
            peticion.getSession(false)?.invalidate()
            SecurityContextHolder.clearContext()
        }
        cadena.doFilter(peticion, respuesta)
    }
}

/**
 * Expira la cookie de sesión al cerrar sesión con **los mismos atributos con que se crea** (nombre, ruta, HttpOnly,
 * Secure y SameSite, tomados de `server.servlet.session.cookie.*`), para que el navegador la reconozca como la misma.
 * No fija `Domain` porque la cookie original tampoco lo lleva. La cookie CSRF la expira `CsrfLogoutHandler`.
 */
class ExpirarCookieSesion(private val cookie: Cookie) : LogoutHandler {
    override fun logout(peticion: HttpServletRequest, respuesta: HttpServletResponse, autenticacion: Authentication?) {
        respuesta.addHeader(HttpHeaders.SET_COOKIE, cookieExpirada().toString())
    }

    fun cookieExpirada(): ResponseCookie = ResponseCookie.from(cookie.name ?: NOMBRE_POR_DEFECTO, "")
        .path(cookie.path ?: "/")
        .httpOnly(cookie.httpOnly ?: true)
        .secure(cookie.secure ?: true)
        .also { b -> cookie.sameSite?.let { b.sameSite(it.attributeValue()) } }
        .maxAge(0)
        .build()

    companion object {
        const val NOMBRE_POR_DEFECTO = "JSESSIONID"
    }
}
