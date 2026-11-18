package com.finsana.app.exportacion

import com.finsana.app.json.Json
import java.math.BigDecimal
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cifrado OPCIONAL y REVERSIBLE de la exportación legible, con una contraseña propia de la persona (S2). Solo se aplica al JSON legible: el respaldo
 * interno no se cifra (así sigue siendo compatible con la app personal).
 *
 * Formato (JSON, para que cualquier herramienta pueda descifrarlo sabiendo la contraseña):
 * `{"formato":"finsana-exportacion-cifrada","version":1,"kdf":"PBKDF2WithHmacSHA256","iteraciones":N,"sal":"<b64>","cifrado":"AES-256-GCM","nonce":"<b64>","datos":"<b64>"}`.
 * La clave sale de la contraseña con PBKDF2-HMAC-SHA256 (sal aleatoria de 16 bytes); AES-256-GCM con nonce aleatorio de 12 bytes autentica el contenido y
 * detecta una contraseña incorrecta o un archivo alterado. **No hay forma de recuperar los datos si se olvida la contraseña**; la app no la guarda.
 */
object CifradoExportacion {
    const val FORMATO = "finsana-exportacion-cifrada"
    const val VERSION = 1
    const val ITERACIONES = 210_000
    const val MIN_CONTRASENA = 8
    const val MAX_CONTRASENA = 128
    private const val AAD = "finsana-exportacion-cifrada:1"

    /** La contraseña no abre el archivo, o el archivo está alterado (AES-GCM no distingue las dos cosas, y es lo correcto). */
    class ContrasenaIncorrecta : RuntimeException("Contraseña incorrecta o archivo alterado")

    /** No es una exportación cifrada de FinSana. */
    class ArchivoNoValido : RuntimeException("El archivo no es una exportación cifrada de FinSana")

    private val aleatorio = SecureRandom()

    fun contrasenaValida(contrasena: String): Boolean = contrasena.length in MIN_CONTRASENA..MAX_CONTRASENA

    fun cifrar(claro: ByteArray, contrasena: String, iteraciones: Int = ITERACIONES): ByteArray {
        require(contrasenaValida(contrasena)) { "La contraseña debe tener entre $MIN_CONTRASENA y $MAX_CONTRASENA caracteres" }
        val sal = ByteArray(16).also(aleatorio::nextBytes)
        val nonce = ByteArray(12).also(aleatorio::nextBytes)
        val cifrador = Cipher.getInstance("AES/GCM/NoPadding")
        cifrador.init(Cipher.ENCRYPT_MODE, clave(contrasena, sal, iteraciones), GCMParameterSpec(128, nonce))
        cifrador.updateAAD(AAD.toByteArray(Charsets.UTF_8))
        val datos = cifrador.doFinal(claro)
        val b64 = Base64.getEncoder()
        return Json.escribir(
            linkedMapOf(
                "formato" to FORMATO, "version" to VERSION, "kdf" to "PBKDF2WithHmacSHA256", "iteraciones" to iteraciones,
                "sal" to b64.encodeToString(sal), "cifrado" to "AES-256-GCM", "nonce" to b64.encodeToString(nonce), "datos" to b64.encodeToString(datos),
            ),
        ).toByteArray(Charsets.UTF_8)
    }

    /** ¿Tiene la forma de una exportación cifrada? No prueba ninguna contraseña. */
    fun esCifrado(bytes: ByteArray): Boolean = try {
        (Json.leer(String(bytes, Charsets.UTF_8)) as? Map<*, *>)?.get("formato") == FORMATO
    } catch (e: Exception) {
        false
    }

    fun descifrar(cifrado: ByteArray, contrasena: String): ByteArray {
        val m = (try { Json.leer(String(cifrado, Charsets.UTF_8)) } catch (e: Exception) { null }) as? Map<*, *> ?: throw ArchivoNoValido()
        if (m["formato"] != FORMATO || m["version"] != BigDecimal.ONE || m["kdf"] != "PBKDF2WithHmacSHA256" || m["cifrado"] != "AES-256-GCM") throw ArchivoNoValido()
        try {
            val iteraciones = (m["iteraciones"] as BigDecimal).toInt()
            if (iteraciones !in 1_000..5_000_000) throw ArchivoNoValido()
            val b64 = Base64.getDecoder()
            val sal = b64.decode(m["sal"] as String)
            val nonce = b64.decode(m["nonce"] as String)
            val datos = b64.decode(m["datos"] as String)
            val cifrador = Cipher.getInstance("AES/GCM/NoPadding")
            cifrador.init(Cipher.DECRYPT_MODE, clave(contrasena, sal, iteraciones), GCMParameterSpec(128, nonce))
            cifrador.updateAAD(AAD.toByteArray(Charsets.UTF_8))
            return cifrador.doFinal(datos)
        } catch (e: GeneralSecurityException) {
            throw ContrasenaIncorrecta()
        } catch (e: ClassCastException) {
            throw ArchivoNoValido()
        } catch (e: NullPointerException) {
            throw ArchivoNoValido()
        } catch (e: IllegalArgumentException) {
            throw ArchivoNoValido()
        }
    }

    private fun clave(contrasena: String, sal: ByteArray, iteraciones: Int): SecretKeySpec {
        val especificacion = PBEKeySpec(contrasena.toCharArray(), sal, iteraciones, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(especificacion).encoded, "AES")
        } finally {
            especificacion.clearPassword()
        }
    }
}
