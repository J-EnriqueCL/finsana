package com.finsana.app.derechos

import android.content.ContentResolver
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import java.time.Instant
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Firma del archivo del derecho con una clave HMAC-SHA256 del Android Keystore. La clave NO exige desbloqueo del dispositivo ni autenticación del
 * usuario (D14): quien quita el bloqueo de pantalla no se ve castigado. Si el sistema invalida o pierde la clave, la verificación falla («alterado»,
 * tratado como sin confirmar) y la siguiente escritura crea una clave nueva: nada se borra y se vuelve a confirmar con el servicio.
 *
 * Nunca lanza al verificar: cualquier fallo del Keystore es «no se puede verificar».
 */
class KeystoreHmac(private val alias: String = ALIAS) : FirmadorDeDerecho {

    override fun firmar(bytes: ByteArray): ByteArray {
        val clave = claveExistente() ?: crearClave()
        return Mac.getInstance(ALGORITMO).run { init(clave); doFinal(bytes) }
    }

    override fun verificar(bytes: ByteArray, firma: ByteArray): Boolean = try {
        val clave = claveExistente()
        if (clave == null) false else MessageDigest.isEqual(Mac.getInstance(ALGORITMO).run { init(clave); doFinal(bytes) }, firma)
    } catch (e: Exception) {
        false
    }

    /** Elimina la clave (la usan las autopruebas para simular que el sistema la invalidó). */
    fun olvidarClave() {
        runCatching { almacen().deleteEntry(alias) }
    }

    private fun almacen(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun claveExistente(): SecretKey? = try {
        almacen().getKey(alias, null) as? SecretKey
    } catch (e: Exception) {
        null
    }

    private fun crearClave(): SecretKey {
        runCatching { almacen().deleteEntry(alias) }
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
        generador.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN).build())
        return generador.generateKey()
    }

    companion object {
        const val ALIAS = "finsana-derecho-hmac-v1"
        private const val ALGORITMO = "HmacSHA256"
    }
}

/** Tiempo real del teléfono: hora de pared, reloj de arranque monótono e identificador de arranque (contador de arranques del sistema). */
class TiempoAndroid(private val resolver: ContentResolver, private val reloj: java.time.Clock = java.time.Clock.systemUTC()) : FuenteDeTiempo {
    override fun ahora(): Instant = Instant.now(reloj)
    override fun relojDeArranqueMs(): Long = SystemClock.elapsedRealtime()
    override fun idDeArranque(): Long = try {
        Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1).toLong()
    } catch (e: Exception) {
        -1L
    }
}
