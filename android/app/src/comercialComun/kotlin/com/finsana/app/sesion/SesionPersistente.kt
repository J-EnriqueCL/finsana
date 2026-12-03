package com.finsana.app.sesion

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.finsana.app.json.Json
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/*
 * S7 (alcance B): sesión persistente de la variante comercial. Se guarda SOLO el token de renovación (y el UID de su cuenta), cifrado con una clave AES-GCM del
 * Android Keystore, en un archivo propio (`files/sesion/sesion.dat`): NUNCA en la base financiera, ni en un respaldo, ni en una exportación, ni en una copia
 * automática de Android (`allowBackup=false` y las reglas de extracción excluyen el dominio de archivos). Solo existe UNA sesión guardada: la de la última cuenta
 * activa; iniciar sesión con otra cuenta la reemplaza (los datos locales de la anterior se conservan).
 */

/** Cifra y descifra el contenido de la sesión. En la app es el Keystore; en las pruebas, una clave en memoria. */
interface CifradorDeSesion {
    fun cifrar(claro: ByteArray): ByteArray

    /** `null` ante cualquier fallo (clave perdida o invalidada, contenido alterado). Nunca lanza. */
    fun descifrar(datos: ByteArray): ByteArray?
}

/**
 * AES-256-GCM con una clave del Android Keystore que NO exige desbloqueo del dispositivo ni autenticación del usuario (D14): quien quita el bloqueo de pantalla
 * no se ve castigado. Si el sistema pierde o invalida la clave, el token no se puede leer y se vuelve a iniciar sesión (nada financiero se toca).
 */
class CifradorKeystore(private val alias: String = ALIAS) : CifradorDeSesion {

    override fun cifrar(claro: ByteArray): ByteArray {
        val cifrador = Cipher.getInstance(TRANSFORMACION)
        cifrador.init(Cipher.ENCRYPT_MODE, claveExistente() ?: crearClave())
        cifrador.updateAAD(AAD)
        return cifrador.iv + cifrador.doFinal(claro) // el IV lo elige el Keystore (aleatorio en cada cifrado)
    }

    override fun descifrar(datos: ByteArray): ByteArray? = try {
        val clave = claveExistente()
        if (clave == null || datos.size <= LONGITUD_IV) {
            null
        } else {
            val cifrador = Cipher.getInstance(TRANSFORMACION)
            cifrador.init(Cipher.DECRYPT_MODE, clave, GCMParameterSpec(128, datos, 0, LONGITUD_IV))
            cifrador.updateAAD(AAD)
            cifrador.doFinal(datos, LONGITUD_IV, datos.size - LONGITUD_IV)
        }
    } catch (e: Exception) {
        null
    }

    /** Elimina la clave (las autopruebas la usan para simular que el sistema la invalidó). */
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
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generador.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generador.generateKey()
    }

    companion object {
        const val ALIAS = "finsana-sesion-aes-v1"
        private const val TRANSFORMACION = "AES/GCM/NoPadding"
        private const val LONGITUD_IV = 12
        private val AAD = "finsana-sesion:1".toByteArray(Charsets.UTF_8)
    }
}

/**
 * El archivo de la sesión: un solo archivo, escrito de forma atómica (temporal + renombrado) para que un corte no deje la sesión a medias, y leído sin lanzar.
 * Si no se puede leer (clave perdida, contenido alterado o formato desconocido) se BORRA y se devuelve `null`: la persona inicia sesión de nuevo.
 */
class AlmacenDeSesion(private val carpeta: File, private val cifrador: CifradorDeSesion) {
    private val archivo: File get() = File(carpeta, "sesion.dat")

    fun guardar(uid: String, refresco: String) {
        require(UID.matches(uid)) { "UID no válido" }
        require(refresco.isNotEmpty()) { "token vacío" }
        carpeta.mkdirs()
        val cifrado = cifrador.cifrar(Json.escribir(linkedMapOf("v" to 1, "uid" to uid, "refresco" to refresco)).toByteArray(Charsets.UTF_8))
        val temporal = File(carpeta, "sesion.dat.tmp")
        temporal.writeBytes(cifrado)
        if (!temporal.renameTo(archivo)) {
            archivo.delete()
            if (!temporal.renameTo(archivo)) throw IOException("No se pudo guardar la sesión")
        }
    }

    fun leer(): SesionGuardada? {
        val f = archivo
        if (!f.exists()) return null
        val sesion = try {
            val claro = cifrador.descifrar(f.readBytes())
            val m = claro?.let { Json.leer(String(it, Charsets.UTF_8)) as? Map<*, *> }
            val uid = m?.get("uid") as? String
            val refresco = (m?.get("refresco") as? String)?.takeIf { it.isNotEmpty() }
            if (m == null || m["v"] != java.math.BigDecimal.ONE || uid == null || !UID.matches(uid) || refresco == null) null else SesionGuardada(uid, refresco)
        } catch (e: Exception) {
            null
        }
        if (sesion == null) borrar()
        return sesion
    }

    fun borrar() {
        archivo.delete()
        File(carpeta, "sesion.dat.tmp").delete()
    }

    companion object {
        private val UID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    }
}

/** La estrategia de la comercial: el token de renovación, cifrado con el Keystore, en `files/sesion/`. */
class SesionPersistente(private val almacen: AlmacenDeSesion) : EstrategiaDeSesion {
    constructor(contexto: Context) : this(AlmacenDeSesion(File(contexto.filesDir, "sesion"), CifradorKeystore()))

    override val persistente = true
    override fun guardar(uid: String, refresco: String) = almacen.guardar(uid, refresco)
    override fun leer(): SesionGuardada? = almacen.leer()
    override fun borrar() = almacen.borrar()
}
