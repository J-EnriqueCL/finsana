package com.finsana.usuario.domain

import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.RegistroDeshabilitadoException

/**
 * Alta de usuarios. No inicia sesión: el cliente llama a `login` después.
 *
 * Orden deliberado: registro habilitado → límite por dirección → política de contraseña → correo repetido → hash.
 * El hash (trabajo costoso) se calcula al final. El índice único sigue siendo la garantía final ante dos altas
 * simultáneas con el mismo correo.
 *
 * Responder `CORREO_YA_REGISTRADO` revela qué correos existen. Es una limitación explícita del MVP (docs/seguridad.md).
 */
class RegistroUsuarioService(
    private val usuarios: UsuarioRepositorio,
    private val codificador: CodificadorContrasena,
    private val limitador: LimitadorIntentos,
    private val registroHabilitado: Boolean,
) {
    fun registrar(correo: String, password: String, nombre: String, ip: String): Usuario {
        if (!registroHabilitado) throw RegistroDeshabilitadoException()
        limitador.intentarRegistro(ip)
        val correoNormalizado = normalizarCorreo(correo)
        PoliticaContrasena.validar(password, correoNormalizado)
        if (usuarios.existePorCorreo(correoNormalizado)) throw correoRepetido()
        return usuarios.crear(correoNormalizado, codificador.codificar(password), nombre.trim())
    }

    private fun correoRepetido() = ConflictoException("CORREO_YA_REGISTRADO", "Ya existe una cuenta con ese correo")
}
