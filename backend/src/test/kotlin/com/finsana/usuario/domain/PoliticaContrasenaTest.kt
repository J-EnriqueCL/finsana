package com.finsana.usuario.domain

import com.finsana.shared.domain.ContrasenaNoValidaException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PoliticaContrasenaTest {

    private val correo = "ana@finsana.test"

    private fun motivos(password: String): List<String> =
        assertThrows<ContrasenaNoValidaException> { PoliticaContrasena.validar(password, correo) }.motivos.map { it.codigo }

    @Test
    fun `acepta de 10 caracteres a 72 bytes`() {
        PoliticaContrasena.validar("a".repeat(10), correo)
        PoliticaContrasena.validar("a".repeat(72), correo)
    }

    @Test
    fun `rechaza menos de 10 caracteres y mas de 72 bytes ASCII`() {
        assertEquals(listOf("CONTRASENA_CORTA"), motivos("a".repeat(9)))
        assertEquals(listOf("CONTRASENA_LARGA"), motivos("a".repeat(73)))
    }

    @Test
    fun `el limite de 72 se mide en bytes UTF-8, no en caracteres`() {
        // 'ñ' ocupa 2 bytes: 36 caracteres son exactamente 72 bytes; 37 son 74.
        PoliticaContrasena.validar("ñ".repeat(36), correo)
        assertEquals(listOf("CONTRASENA_LARGA"), motivos("ñ".repeat(37)))
        // Un emoji ocupa 4 bytes: 18 son 72 bytes; 19 son 76 aunque solo sean 19 caracteres.
        PoliticaContrasena.validar("🔑".repeat(18), correo)
        assertEquals(listOf("CONTRASENA_LARGA"), motivos("🔑".repeat(19)))
    }

    @Test
    fun `el minimo cuenta caracteres reales, no unidades UTF-16`() {
        // 5 emojis son 10 unidades UTF-16 pero solo 5 caracteres: no alcanzan el minimo.
        assertEquals("🔑🔑🔑🔑🔑".length, 10)
        assertEquals(listOf("CONTRASENA_CORTA"), motivos("🔑".repeat(5)))
        PoliticaContrasena.validar("🔑".repeat(10), correo)
    }

    @Test
    fun `no recorta espacios ni normaliza Unicode`() {
        // Diez espacios no son una contraseña; con texto, los espacios cuentan como parte de ella.
        assertEquals(listOf("CONTRASENA_VACIA"), motivos(" ".repeat(10)))
        PoliticaContrasena.validar("  abcdefgh  ", correo)
    }

    @Test
    fun `rechaza una contraseña igual al correo sin distinguir mayusculas`() {
        assertEquals(listOf("CONTRASENA_IGUAL_AL_CORREO"), motivos("ANA@finsana.test"))
        assertEquals(listOf("CONTRASENA_IGUAL_AL_CORREO"), motivos("  ana@finsana.test "))
    }

    @Test
    fun `puede acumular varios motivos y ninguno contiene la contraseña`() {
        val secreta = "x".repeat(80) + "ñ"
        val excepcion = assertThrows<ContrasenaNoValidaException> { PoliticaContrasena.validar(secreta, correo) }

        assertTrue(excepcion.motivos.isNotEmpty())
        assertTrue(excepcion.motivos.none { secreta in it.mensaje } && secreta !in (excepcion.message ?: ""))
    }
}
