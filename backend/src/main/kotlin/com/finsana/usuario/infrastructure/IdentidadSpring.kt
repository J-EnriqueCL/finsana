package com.finsana.usuario.infrastructure

import com.finsana.shared.domain.AutenticacionRequeridaException
import com.finsana.shared.domain.UsuarioActual
import com.finsana.usuario.domain.CodificadorContrasena
import com.finsana.usuario.domain.UsuarioRepositorio
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import java.io.Serializable

/**
 * Identidad que vive en la sesión HTTP. **No contiene el hash de la contraseña** ni ningún secreto: solo lo
 * necesario para `/auth/yo` y para saber de quién es cada recurso.
 */
data class PrincipalFinSana(val id: Long, val email: String, val nombre: String) : Serializable {
    /** Solo el id: el correo y el nombre son datos personales que no deben salir en registros de depuración. */
    override fun toString() = "PrincipalFinSana(id=$id)"

    companion object {
        private const val serialVersionUID = 1L
        const val ROL_USUARIO = "ROLE_USUARIO"
        val AUTORIDADES: List<GrantedAuthority> = listOf(SimpleGrantedAuthority(ROL_USUARIO))
    }
}

/** Datos para verificar una contraseña. Existe solo durante el inicio de sesión y nunca se guarda en la sesión. */
internal class UsuarioDetalles(val principal: PrincipalFinSana, private val passwordHash: String) : UserDetails {
    override fun getAuthorities() = PrincipalFinSana.AUTORIDADES
    override fun getPassword() = passwordHash
    override fun getUsername() = principal.email
    override fun toString() = "UsuarioDetalles(id=${principal.id})"
}

/** Busca por correo normalizado. Un usuario inactivo es "no encontrado": sigue el mismo camino que un correo desconocido. */
@Component
internal class UsuarioDetallesServicio(private val usuarios: UsuarioRepositorio) : UserDetailsService {
    override fun loadUserByUsername(username: String): UserDetails {
        val encontrado = usuarios.buscarActivoConHash(username) ?: throw UsernameNotFoundException("usuario no encontrado")
        val u = encontrado.usuario
        return UsuarioDetalles(PrincipalFinSana(u.id, u.email, u.nombre), encontrado.passwordHash)
    }
}

@Component
internal class CodificadorSpring(private val encoder: PasswordEncoder) : CodificadorContrasena {
    override fun codificar(password: String): String = requireNotNull(encoder.encode(password)) { "el codificador no devolvió un hash" }
}

/**
 * Identidad de la petición actual, tomada del contexto de Spring Security. No lee cabeceras: el único origen de
 * identidad es la sesión autenticada (o, en pruebas, el contexto que fijan las utilidades de spring-security-test).
 * La comprobación de que el usuario sigue activo la hace [FiltroUsuarioActivo] una vez por petición.
 */
@Component
class UsuarioActualSpring : UsuarioActual {
    override fun id(): Long {
        val autenticacion = SecurityContextHolder.getContext().authentication
        val principal = autenticacion?.takeIf { it.isAuthenticated }?.principal as? PrincipalFinSana
        return principal?.id ?: throw AutenticacionRequeridaException()
    }
}
