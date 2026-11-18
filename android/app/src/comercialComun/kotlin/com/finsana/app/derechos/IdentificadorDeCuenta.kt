package com.finsana.app.derechos

import com.finsana.app.cuentas.CuentaId
import java.security.MessageDigest

/**
 * El identificador OFUSCADO de la cuenta que la app pasará a Google Play al comprar (S8) y que el servicio de derechos deriva por su cuenta de la sesión de
 * Supabase (`servicio-derechos/supabase/functions/_compartido/identificador.ts`). CONTRATO compartido, fijado por un vector de prueba en los dos lados:
 * SHA-256 en hexadecimal (64 caracteres, el límite de Google) de `"finsana-derecho-v1:" + UID`. Es seudonimización, no anonimato; nunca se usa el correo.
 */
object IdentificadorDeCuenta {
    const val ETIQUETA = "finsana-derecho-v1"

    fun ofuscado(cuenta: CuentaId): String =
        MessageDigest.getInstance("SHA-256").digest("$ETIQUETA:${cuenta.uid}".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
