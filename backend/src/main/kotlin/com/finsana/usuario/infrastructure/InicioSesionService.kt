package com.finsana.usuario.infrastructure

import com.finsana.shared.domain.CredencialesInvalidasException
import com.finsana.usuario.domain.LimitadorIntentos
import com.finsana.usuario.domain.PoliticaContrasena
import com.finsana.usuario.domain.normalizarCorreo
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.AuthenticationException
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextHolderStrategy
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.security.web.csrf.CsrfToken

/**
 * Inicio de sesión con controlador propio (no `formLogin`), recorriendo **todo** el ciclo que Spring Security
 * hace en sus filtros de autenticación:
 *
 * 1. límites de intentos (cuenta y dirección) **antes** de cualquier trabajo con la contraseña;
 * 2. verificación de credenciales con el `AuthenticationManager` (bcrypt);
 * 3. estrategias de sesión de Spring: protección contra fijación (cambio del id de sesión) **y** rotación del
 *    token CSRF ([SessionAuthenticationStrategy] compuesta, ver `SeguridadConfig`);
 * 4. el `SecurityContext` se guarda explícitamente en la sesión (desde Spring Security 6 ya no es automático);
 * 5. el nuevo token CSRF se materializa en la respuesta (cookie `XSRF-TOKEN`).
 *
 * Un `UsernamePasswordAuthenticationToken` autenticado se reconstruye con [PrincipalFinSana] para que en la sesión
 * no quede el hash de la contraseña.
 */
class InicioSesionService(
    private val autenticador: AuthenticationManager,
    private val limitador: LimitadorIntentos,
    private val estrategiaSesion: SessionAuthenticationStrategy,
    private val repositorioContexto: SecurityContextRepository,
    private val estrategiaContexto: SecurityContextHolderStrategy = SecurityContextHolder.getContextHolderStrategy(),
) {
    fun iniciar(correo: String, password: String, ip: String, peticion: HttpServletRequest, respuesta: HttpServletResponse): PrincipalFinSana {
        val cuenta = normalizarCorreo(correo)
        limitador.verificarInicioSesion(cuenta, ip)

        val autenticado = try {
            // Una contraseña que la política nunca habría permitido no puede ser correcta: no se gasta bcrypt en ella.
            if (password.isEmpty() || PoliticaContrasena.bytesUtf8(password) > PoliticaContrasena.MAX_BYTES) {
                throw BadCredentialsException("contraseña fuera de política")
            }
            autenticador.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(cuenta, password))
        } catch (e: InternalAuthenticationServiceException) {
            throw e // fallo técnico (p. ej. base de datos caída): no es un intento fallido del usuario
        } catch (e: AuthenticationException) {
            limitador.registrarFallo(cuenta, ip)
            throw CredencialesInvalidasException()
        }

        val principal = (autenticado.principal as UsuarioDetalles).principal
        val token = UsernamePasswordAuthenticationToken.authenticated(principal, null, PrincipalFinSana.AUTORIDADES)
        estrategiaSesion.onAuthentication(token, peticion, respuesta)

        val contexto = estrategiaContexto.createEmptyContext().also { it.authentication = token }
        estrategiaContexto.context = contexto
        repositorioContexto.saveContext(contexto, peticion, respuesta)

        // Fuerza que el token CSRF renovado por la estrategia se escriba en esta respuesta.
        (peticion.getAttribute(CsrfToken::class.java.name) as? CsrfToken)?.token

        limitador.registrarExito(cuenta)
        return principal
    }
}
