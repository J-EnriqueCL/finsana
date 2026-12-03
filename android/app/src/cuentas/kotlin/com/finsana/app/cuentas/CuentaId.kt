package com.finsana.app.cuentas

import java.security.MessageDigest

/*
 * ETAPA 2 (infraestructura interna; NO conectada a la sesión real ni a la interfaz): una base de datos distinta por cuenta.
 *
 * El nombre del archivo se deriva del UID de la cuenta (nunca del correo) con SHA-256 del UID COMPLETO, sin truncar. Esto evita mezclar
 * datos de dos cuentas por descuido; NO es cifrado ni protección frente a quien tenga acceso a los archivos del teléfono.
 */

/** UID de cuenta ya validado: un UUID canónico en minúsculas (el formato de los UID de Supabase). Un correo o cualquier otro texto se rechaza. */
class CuentaId private constructor(val uid: String) {

    /** Huella SHA-256 (64 caracteres hexadecimales) del UID completo. Es lo único de la cuenta que aparece en el nombre del archivo. */
    val huella: String = sha256Hex(uid)

    /** Archivo de la base de ESTA cuenta: `finsana-` + SHA-256 completo del UID + `.db`. Nunca coincide con `finsana.db`. */
    fun nombreDeBase(): String = PREFIJO + huella + SUFIJO

    override fun equals(other: Any?) = other is CuentaId && other.uid == uid
    override fun hashCode() = uid.hashCode()

    /** No imprime el UID: solo un prefijo de su huella. */
    override fun toString() = "CuentaId(${huella.take(8)}…)"

    companion object {
        const val PREFIJO = "finsana-"
        const val SUFIJO = ".db"

        private val UUID_CANONICO = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

        /**
         * Valida sin efectos. Se exige el formato canónico en minúsculas para que una misma cuenta nunca tenga dos archivos por una diferencia
         * de mayúsculas. El mensaje de error NO incluye el valor recibido (podría ser un correo).
         */
        fun de(uid: String): CuentaId {
            require(UUID_CANONICO.matches(uid)) { "El UID de la cuenta no es un UUID válido en minúsculas" }
            return CuentaId(uid)
        }

        fun sha256Hex(texto: String): String =
            MessageDigest.getInstance("SHA-256").digest(texto.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
