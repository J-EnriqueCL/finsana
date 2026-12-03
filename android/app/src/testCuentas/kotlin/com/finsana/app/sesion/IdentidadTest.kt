package com.finsana.app.sesion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Validación de la identidad que decide la base por UID: UID de login contrastado con GET /auth/v1/user. */
class IdentidadTest {

    private val a = "aaaaaaaa-0000-4000-8000-00000000000a"
    private val b = "bbbbbbbb-0000-4000-8000-00000000000b"

    private fun motivo(r: ResultadoIdentidad) = (r as ResultadoIdentidad.Rechazada).motivo

    @Test
    fun `un UID valido y confirmado por el servidor es una identidad valida`() {
        val r = ValidadorDeIdentidad.validar(a, a) as ResultadoIdentidad.Valida
        assertEquals(a, r.cuenta.uid)
    }

    @Test
    fun `si la consulta de usuario fallo por red se continua con el UID del login sin bloquear`() {
        val r = ValidadorDeIdentidad.validar(a, null) as ResultadoIdentidad.Valida
        assertEquals(a, r.cuenta.uid)
    }

    @Test
    fun `un UID distinto en la consulta de usuario se rechaza`() {
        assertEquals(MotivoIdentidad.UID_DISTINTO, motivo(ValidadorDeIdentidad.validar(a, b)))
    }

    @Test
    fun `sin UID o con un UID que no es un UUID canonico en minusculas se rechaza`() {
        assertEquals(MotivoIdentidad.SIN_UID, motivo(ValidadorDeIdentidad.validar(null, a)))
        assertEquals(MotivoIdentidad.SIN_UID, motivo(ValidadorDeIdentidad.validar("", null)))
        for (malo in listOf(a.uppercase(), "persona@correo.test", "no-es-uuid", a + "x", " $a", a.replace("-", ""))) {
            assertEquals(malo, MotivoIdentidad.UID_INVALIDO, motivo(ValidadorDeIdentidad.validar(malo, null)))
        }
    }

    @Test
    fun `un UID de login invalido se rechaza aunque la consulta lo repita`() {
        assertEquals(MotivoIdentidad.UID_INVALIDO, motivo(ValidadorDeIdentidad.validar(a.uppercase(), a.uppercase())))
    }

    @Test
    fun `los mensajes de identidad y de apertura no incluyen UID, huella ni rutas`() {
        for (m in MotivoIdentidad.values()) {
            val t = MensajesSesion.identidad(m)
            assertFalse(t.contains(a) || t.contains("finsana-") || t.contains(".db"))
        }
        val cuenta = com.finsana.app.cuentas.CuentaId.de(a)
        for (mr in com.finsana.app.cuentas.MotivoRechazo.values()) {
            val t = MensajesSesion.apertura(ResultadoApertura.Rechazada(mr))
            assertFalse(t.contains(a) || t.contains(cuenta.huella) || t.contains(".db"))
            assertTrue("conserva y no repara: $t", t.contains("No se modificó ni se borró nada"))
        }
        assertTrue(MensajesSesion.apertura(ResultadoApertura.Fallida).contains("error inesperado"))
    }
}
