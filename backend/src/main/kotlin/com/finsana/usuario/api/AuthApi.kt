package com.finsana.usuario.api

import com.finsana.usuario.domain.RegistroUsuarioService
import com.finsana.usuario.domain.Usuario
import com.finsana.usuario.infrastructure.InicioSesionService
import com.finsana.usuario.infrastructure.PrincipalFinSana
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.fasterxml.jackson.databind.util.StdConverter
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/*
 * Los DTOs con contraseña ocultan sus datos en toString para que no lleguen a un registro por accidente.
 * Bean Validation solo acota el tamaño de la contraseña (evita cuerpos enormes); la política (longitud mínima,
 * límite de 72 bytes, distinta del correo) la aplica el dominio y responde 422.
 */

/** Quita los espacios de los extremos del correo antes de validarlo (los teclados móviles los añaden). La contraseña NUNCA se recorta. */
class RecortarCorreo : StdConverter<String, String>() {
    override fun convert(valor: String): String = valor.trim()
}

data class RegistroRequest(
    @param:JsonDeserialize(converter = RecortarCorreo::class)
    @field:NotBlank(message = "es obligatorio")
    @field:Email(message = "no es un correo válido")
    @field:Size(max = 254, message = "no puede exceder 254 caracteres")
    val email: String?,
    @field:NotNull(message = "es obligatoria")
    @field:Size(max = 256, message = "no puede exceder 256 caracteres")
    val password: String?,
    @field:NotBlank(message = "es obligatorio")
    @field:Size(max = 120, message = "no puede exceder 120 caracteres")
    val nombre: String?,
) {
    override fun toString() = "RegistroRequest(***)"
}

data class LoginRequest(
    @param:JsonDeserialize(converter = RecortarCorreo::class)
    @field:NotBlank(message = "es obligatorio")
    @field:Size(max = 254, message = "no puede exceder 254 caracteres")
    val email: String?,
    @field:NotNull(message = "es obligatoria")
    @field:Size(max = 256, message = "no puede exceder 256 caracteres")
    val password: String?,
) {
    override fun toString() = "LoginRequest(***)"
}

data class UsuarioResponse(val id: Long, val email: String, val nombre: String) {
    companion object {
        fun de(u: Usuario) = UsuarioResponse(u.id, u.email, u.nombre)
        fun de(p: PrincipalFinSana) = UsuarioResponse(p.id, p.email, p.nombre)
    }
}

/** Token CSRF para el cliente: va en la cabecera `headerName` de toda petición que modifique datos. No es la cookie de sesión. */
data class CsrfResponse(val headerName: String, val token: String) {
    override fun toString() = "CsrfResponse(headerName=$headerName, token=***)"
}

/** Registro, inicio y cierre de sesión. Flujo y limitaciones: docs/seguridad.md. */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val registro: RegistroUsuarioService,
    private val inicioSesion: InicioSesionService,
) {
    /** Entrega el token CSRF vigente (y fija la cookie `XSRF-TOKEN` si el cliente aún no la tiene). No crea sesión. */
    @GetMapping("/csrf")
    fun csrf(token: CsrfToken) = CsrfResponse(token.headerName, token.token)

    /** Crea la cuenta. **No inicia sesión**: el cliente llama después a `login`. */
    @PostMapping("/registro")
    fun registrar(@Valid @RequestBody cuerpo: RegistroRequest, peticion: HttpServletRequest): ResponseEntity<UsuarioResponse> {
        val usuario = registro.registrar(cuerpo.email!!, cuerpo.password!!, cuerpo.nombre!!, peticion.remoteAddr)
        return ResponseEntity.status(HttpStatus.CREATED).body(UsuarioResponse.de(usuario))
    }

    /** Inicia sesión: fija la cookie de sesión y renueva el token CSRF. El cliente debe pedir el token nuevo con `GET /csrf`. */
    @PostMapping("/login")
    fun iniciarSesion(
        @Valid @RequestBody cuerpo: LoginRequest,
        peticion: HttpServletRequest,
        respuesta: HttpServletResponse,
    ): UsuarioResponse =
        UsuarioResponse.de(inicioSesion.iniciar(cuerpo.email!!, cuerpo.password!!, peticion.remoteAddr, peticion, respuesta))

    /** Quién soy. El cierre de sesión (`POST /logout`) lo atiende el filtro de logout de Spring Security. */
    @GetMapping("/yo")
    fun yo(@AuthenticationPrincipal principal: PrincipalFinSana) = UsuarioResponse.de(principal)
}
