package com.finsana.usuario.domain

/** Puerto de usuarios. Los correos llegan siempre normalizados (ver [normalizarCorreo]). */
interface UsuarioRepositorio {
    fun existeActivo(id: Long): Boolean

    /** Solo usuarios activos: uno inactivo se comporta como inexistente. */
    fun buscarActivoConHash(correo: String): UsuarioConHash?

    fun existePorCorreo(correo: String): Boolean

    /** @throws com.finsana.shared.domain.ConflictoException `CORREO_YA_REGISTRADO` si otro alta ganó la carrera por el índice único. */
    fun crear(correo: String, passwordHash: String, nombre: String): Usuario
}

/** Convierte una contraseña en el hash que se guarda. La implementación usa un algoritmo estándar de Spring Security. */
interface CodificadorContrasena {
    fun codificar(password: String): String
}
