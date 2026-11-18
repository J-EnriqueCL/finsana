package com.finsana.app.derechos

import com.finsana.app.cuentas.CuentaId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** El contrato del identificador ofuscado con el servicio de derechos: los MISMOS vectores que `servicio-derechos/pruebas`. */
class IdentificadorDeCuentaTest {

    @Test
    fun `coincide con los vectores del servicio de derechos`() {
        assertEquals("be9feafc13828264f7fd12c7c12a407e7a1fa2279d186073263b262778d0912d", IdentificadorDeCuenta.ofuscado(CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001")))
        assertEquals("23274f42794f6b279f0680ae050d4cb259849ed1320201364353433844ec45a5", IdentificadorDeCuenta.ofuscado(CuentaId.de("cccccccc-0000-4000-8000-0000000000a1")))
    }

    @Test
    fun `son 64 hexadecimales, distintos por cuenta y sin el UID`() {
        val a = IdentificadorDeCuenta.ofuscado(CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001"))
        val b = IdentificadorDeCuenta.ofuscado(CuentaId.de("bbbbbbbb-0000-4000-8000-000000000002"))
        assertTrue(a.matches(Regex("^[0-9a-f]{64}$")))
        assertNotEquals(a, b)
        assertFalse(a.contains("aaaaaaaa"))
    }

    @Test
    fun `no es la huella del nombre de la base (esa nunca se manda fuera)`() {
        val c = CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001")
        assertNotEquals(c.huella, IdentificadorDeCuenta.ofuscado(c))
    }
}
