package com.finsana.usuario.domain

import java.util.Locale

/** Usuario ya registrado. Nunca contiene la contraseña ni su hash. */
data class Usuario(val id: Long, val email: String, val nombre: String)

/** Usuario activo junto con el hash guardado, solo para verificar una contraseña durante el inicio de sesión. */
class UsuarioConHash(val usuario: Usuario, val passwordHash: String) {
    override fun toString() = "UsuarioConHash(usuario=$usuario, passwordHash=***)"
}

/**
 * Identificador de cuenta normalizado: sin espacios en los extremos y en minúsculas. Es la clave de unicidad y de
 * los límites de intentos.
 */
fun normalizarCorreo(correo: String): String = correo.trim().lowercase(Locale.ROOT)
