package com.finsana.usuario.domain

import com.finsana.shared.domain.ContrasenaNoValidaException
import com.finsana.shared.domain.MotivoDato

/**
 * Política mínima de contraseñas del MVP (ver docs/seguridad.md):
 * - al menos [MIN_CARACTERES] caracteres (puntos de código Unicode, no unidades UTF-16);
 * - como máximo [MAX_BYTES] bytes en UTF-8: es el límite de bcrypt, que ignora lo que sobre. Se **rechaza**, no se trunca;
 * - distinta del correo.
 *
 * No hay reglas de composición ni consulta de contraseñas filtradas (limitación documentada). La contraseña no se
 * recorta ni se normaliza: lo que se valida es exactamente lo que se codifica.
 */
object PoliticaContrasena {
    const val MIN_CARACTERES = 10
    const val MAX_BYTES = 72

    fun bytesUtf8(password: String): Int = password.toByteArray(Charsets.UTF_8).size

    fun validar(password: String, correoNormalizado: String) {
        val motivos = buildList {
            if (password.isBlank()) {
                add(MotivoDato("CONTRASENA_VACIA", "No puede estar vacía ni contener solo espacios"))
            } else if (password.codePointCount(0, password.length) < MIN_CARACTERES) {
                add(MotivoDato("CONTRASENA_CORTA", "Debe tener al menos $MIN_CARACTERES caracteres"))
            }
            if (bytesUtf8(password) > MAX_BYTES) {
                add(MotivoDato("CONTRASENA_LARGA", "No puede exceder $MAX_BYTES bytes en UTF-8 (los caracteres no ASCII ocupan más de un byte)"))
            }
            if (normalizarCorreo(password) == correoNormalizado) {
                add(MotivoDato("CONTRASENA_IGUAL_AL_CORREO", "No puede ser igual al correo"))
            }
        }
        if (motivos.isNotEmpty()) throw ContrasenaNoValidaException(motivos)
    }
}
