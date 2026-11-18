package com.finsana.app.sesion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** S7: el archivo de la sesión, con un cifrado AES-GCM en memoria (las autopruebas del emulador usan el Keystore real). */
class AlmacenDeSesionTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    private class Aes(var clave: ByteArray = ByteArray(32) { 5 }) : CifradorDeSesion {
        override fun cifrar(claro: ByteArray): ByteArray {
            val iv = ByteArray(12).also(SecureRandom()::nextBytes)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(clave, "AES"), GCMParameterSpec(128, iv))
            return iv + c.doFinal(claro)
        }

        override fun descifrar(datos: ByteArray): ByteArray? = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(clave, "AES"), GCMParameterSpec(128, datos, 0, 12))
            c.doFinal(datos, 12, datos.size - 12)
        } catch (e: Exception) {
            null
        }
    }

    private val uidA = "aaaaaaaa-0000-4000-8000-000000000001"
    private val uidB = "bbbbbbbb-0000-4000-8000-000000000002"
    private val tokenA = "refresco-secreto-AAAA-1234567890"
    private val tokenB = "refresco-secreto-BBBB-0987654321"

    private fun almacen(cifrador: CifradorDeSesion = Aes()) = AlmacenDeSesion(carpeta.root, cifrador)
    private fun archivo() = File(carpeta.root, "sesion.dat")

    @Test
    fun `sin archivo no hay sesion guardada`() {
        assertNull(almacen().leer())
    }

    @Test
    fun `lo guardado se lee igual`() {
        val a = almacen()
        a.guardar(uidA, tokenA)
        val g = a.leer()!!
        assertEquals(uidA, g.uid)
        assertEquals(tokenA, g.refresco)
        assertFalse("no deja temporales", File(carpeta.root, "sesion.dat.tmp").exists())
    }

    @Test
    fun `el archivo esta cifrado y ni descifrado trae correo ni nada mas que el UID y el token`() {
        val cifrador = Aes()
        almacen(cifrador).guardar(uidA, tokenA)
        val crudo = archivo().readBytes()
        val texto = String(crudo, Charsets.ISO_8859_1)
        // Cadenas largas: la probabilidad de que aparezcan por azar en bytes cifrados es despreciable.
        assertFalse(texto.contains(tokenA) || texto.contains(uidA) || texto.contains("secreto") || texto.contains("refresco") || texto.contains("uid"))
        assertTrue(crudo.size > 40)
        val claro = String(cifrador.descifrar(crudo)!!, Charsets.UTF_8)
        assertEquals(setOf("v", "uid", "refresco"), (com.finsana.app.json.Json.leer(claro) as Map<*, *>).keys)
        assertFalse(claro.contains("@") || claro.contains("correo") || claro.contains("email"))
    }

    @Test
    fun `solo se recuerda la ultima cuenta activa`() {
        val a = almacen()
        a.guardar(uidA, tokenA)
        a.guardar(uidB, tokenB)
        val g = a.leer()!!
        assertEquals(uidB, g.uid)
        assertEquals(tokenB, g.refresco)
        assertEquals("una sola sesion guardada", 1, carpeta.root.listFiles()!!.size)
    }

    @Test
    fun `una renovacion reemplaza el token de la misma cuenta`() {
        val a = almacen()
        a.guardar(uidA, tokenA)
        a.guardar(uidA, "refresco-nuevo-rotado-999999")
        assertEquals("refresco-nuevo-rotado-999999", a.leer()!!.refresco)
    }

    @Test
    fun `borrar elimina la sesion y es idempotente`() {
        val a = almacen()
        a.guardar(uidA, tokenA)
        a.borrar()
        assertNull(a.leer())
        assertFalse(archivo().exists())
        a.borrar()
    }

    @Test
    fun `un archivo alterado no se puede leer y se borra`() {
        val a = almacen()
        a.guardar(uidA, tokenA)
        val b = archivo().readBytes()
        b[b.size / 2] = (b[b.size / 2] + 1).toByte()
        archivo().writeBytes(b)
        assertNull(a.leer())
        assertFalse("el archivo ilegible se elimina para no reintentar en cada arranque", archivo().exists())
    }

    @Test
    fun `si la clave se pierde o cambia, la sesion no se lee y se vuelve a iniciar sesion`() {
        almacen(Aes(ByteArray(32) { 1 })).guardar(uidA, tokenA)
        assertNull(almacen(Aes(ByteArray(32) { 2 })).leer())
        assertFalse(archivo().exists())
    }

    @Test
    fun `contenido que no es de este formato no se lee`() {
        val a = almacen()
        for (basura in listOf(ByteArray(0), "hola".toByteArray(), ByteArray(200) { it.toByte() })) {
            archivo().writeBytes(basura)
            assertNull(a.leer())
        }
        // cifrado correcto pero con contenido ajeno a la sesion
        archivo().writeBytes(Aes().cifrar("{\"v\":1,\"uid\":\"no-es-uid\",\"refresco\":\"x\"}".toByteArray()))
        assertNull(a.leer())
        archivo().writeBytes(Aes().cifrar("{\"v\":2,\"uid\":\"$uidA\",\"refresco\":\"x\"}".toByteArray()))
        assertNull("version desconocida", a.leer())
    }

    @Test
    fun `no se guarda un UID invalido ni un token vacio`() {
        val a = almacen()
        for ((uid, t) in listOf("correo@ejemplo.test" to tokenA, uidA.uppercase() to tokenA, uidA to "")) {
            try {
                a.guardar(uid, t)
                fail("debia rechazar ($uid, token vacio=${t.isEmpty()})")
            } catch (e: IllegalArgumentException) {
                // esperado
            }
        }
        assertFalse(archivo().exists())
    }

    @Test
    fun `un temporal huerfano de un corte no afecta a la sesion guardada`() {
        val a = almacen()
        a.guardar(uidA, tokenA)
        File(carpeta.root, "sesion.dat.tmp").writeBytes("a medias".toByteArray())
        assertNotNull(a.leer())
        a.guardar(uidB, tokenB)
        assertEquals(uidB, a.leer()!!.uid)
    }

    @Test
    fun `SesionGuardada nunca imprime el token`() {
        assertFalse(SesionGuardada(uidA, tokenA).toString().contains("secreto") || SesionGuardada(uidA, tokenA).toString().contains(uidA))
    }

    @Test
    fun `SesionPersistente delega en el almacen y es persistente`() {
        val s = SesionPersistente(almacen())
        assertTrue(s.persistente)
        s.guardar(uidA, tokenA)
        assertEquals(tokenA, s.leer()!!.refresco)
        s.borrar()
        assertNull(s.leer())
    }
}
