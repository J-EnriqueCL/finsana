package com.finsana.app.cuentas

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.Solicitud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.MessageDigest
import java.util.UUID

/** Ciclo de vida de las cuentas con recursos SIMULADOS (sin Android): la lógica de cierre, fallo y referencias muertas. */
class GestorCuentasTest {

    private val a = "aaaaaaaa-0000-4000-8000-00000000000a"
    private val b = "bbbbbbbb-0000-4000-8000-00000000000b"

    private val eventos = mutableListOf<String>()
    private val creados = mutableListOf<Fake>()
    private val fallanAlAbrir = mutableSetOf<String>()
    private val fallanAlCerrar = mutableSetOf<String>()
    private val fallosDeCierre = mutableListOf<Throwable>()

    private inner class Fake(val id: CuentaId, val guardia: GuardiaDeCuenta) : RecursosDeCuenta {
        var cerrado = false
        override fun cerrar() {
            eventos += "cerrar ${id.uid.take(1)}"
            cerrado = true
            if (id.uid in fallanAlCerrar) throw IllegalStateException("fallo al cerrar")
        }
    }

    private fun gestor(verificar: () -> Unit = {}) = GestorCuentas<Fake>(
        fabrica = { id, guardia ->
            eventos += "abrir ${id.uid.take(1)}"
            if (id.uid in fallanAlAbrir) throw IllegalStateException("fallo al abrir")
            Fake(id, guardia).also { creados += it }
        },
        verificarHilo = verificar,
        alFallarCierre = { fallosDeCierre += it },
    )

    // ------------------------------------------------------------------------------------------------ abrir, cambiar y cerrar

    @Test
    fun `abrir una cuenta la deja activa y sus recursos funcionan`() {
        val g = gestor()
        val cuenta = g.abrir(a)
        assertSame(cuenta, g.actual())
        assertTrue(cuenta.estaAbierta)
        assertSame(creados.single(), cuenta.recursos())
    }

    @Test
    fun `cambiar de cuenta cierra SIEMPRE la anterior antes de abrir la siguiente`() {
        val g = gestor()
        val cuentaA = g.abrir(a)
        val cuentaB = g.abrir(b)
        assertEquals(listOf("abrir a", "cerrar a", "abrir b"), eventos)
        assertFalse(cuentaA.estaAbierta)
        assertTrue(cuentaB.estaAbierta)
        assertSame(cuentaB, g.actual())
        assertTrue("el recurso de A se cerró de verdad", creados[0].cerrado)
        try { cuentaA.recursos(); fail("la referencia a A debe estar muerta") } catch (e: CuentaCerradaException) { /* esperado */ }
    }

    @Test
    fun `abrir la cuenta ya abierta no la reabre`() {
        val g = gestor()
        val primera = g.abrir(a)
        val segunda = g.abrir(a)
        assertSame(primera, segunda)
        assertEquals(listOf("abrir a"), eventos)
    }

    @Test
    fun `cerrar es idempotente y sin cuenta no hace nada`() {
        val g = gestor()
        g.cerrarActual()
        assertTrue(eventos.isEmpty())
        val cuenta = g.abrir(a)
        g.cerrarActual()
        g.cerrarActual()
        assertEquals(listOf("abrir a", "cerrar a"), eventos)
        assertNull(g.actual())
        assertFalse(cuenta.estaAbierta)
    }

    @Test
    fun `reabrir la misma cuenta da una referencia NUEVA y las viejas siguen muertas`() {
        val g = gestor()
        val vieja = g.abrir(a)
        g.cerrarActual()
        val nueva = g.abrir(a)
        assertNotSame(vieja, nueva)
        assertFalse(vieja.estaAbierta)
        assertTrue(nueva.estaAbierta)
        try { vieja.recursos(); fail("la referencia vieja no debe resucitar") } catch (e: CuentaCerradaException) { /* esperado */ }
        assertNotSame("recursos distintos", creados[0], creados[1])
        assertFalse("la guardia vieja sigue cerrada", creados[0].guardia.estaAbierta)
        assertTrue(creados[1].guardia.estaAbierta)
    }

    // ------------------------------------------------------------------------------------------------ fallos

    @Test
    fun `un fallo al abrir la siguiente cuenta no deja NINGUNA cuenta activa ni reutiliza la anterior`() {
        val g = gestor()
        val cuentaA = g.abrir(a)
        fallanAlAbrir += b
        try { g.abrir(b); fail("debía fallar") } catch (e: AperturaDeCuentaFallida) { assertTrue(e.cause is IllegalStateException) }
        assertNull("sin cuenta activa tras el fallo", g.actual())
        assertFalse("A no se conserva", cuentaA.estaAbierta)
        assertEquals("A se cerró ANTES de intentar abrir B", listOf("abrir a", "cerrar a", "abrir b"), eventos)
        assertTrue(creados.single().cerrado)
        // Quitada la causa, B se abre con recursos NUEVOS, no los de A.
        fallanAlAbrir.clear()
        val cuentaB = g.abrir(b)
        assertEquals(2, creados.size)
        assertSame(creados[1], cuentaB.recursos())
        assertNotSame(creados[0], cuentaB.recursos())
    }

    @Test
    fun `un fallo al cerrar la cuenta anterior no la deja operar y no impide abrir la siguiente`() {
        val g = gestor()
        val cuentaA = g.abrir(a)
        fallanAlCerrar += a
        val cuentaB = g.abrir(b)
        assertEquals("el fallo de cierre se informa", 1, fallosDeCierre.size)
        assertFalse("aunque su cierre falló, A no puede operar", cuentaA.estaAbierta)
        try { cuentaA.recursos(); fail() } catch (e: CuentaCerradaException) { /* esperado */ }
        assertTrue(cuentaB.estaAbierta)
        assertSame(cuentaB, g.actual())
    }

    @Test
    fun `un UID invalido no tiene efectos y no cierra la cuenta abierta ni abre nada`() {
        val g = gestor()
        val cuenta = g.abrir(a)
        val antes = eventos.toList()
        for (malo in listOf("persona@correo.test", "", "   ", a.uppercase(), "no-es-uuid", a + "x", "$a ")) {
            try { g.abrir(malo); fail("debía rechazar '$malo'") } catch (e: IllegalArgumentException) {
                assertFalse("el mensaje no repite el valor recibido", (e.message ?: "").contains("persona@"))
            }
        }
        assertEquals("ningún efecto", antes, eventos)
        assertTrue(cuenta.estaAbierta)
        assertSame(cuenta, g.actual())
    }

    @Test
    fun `cada operacion comprueba el hilo antes de hacer nada`() {
        var permitido = true
        val g = gestor { if (!permitido) throw IllegalStateException("hilo no permitido") }
        val cuenta = g.abrir(a)
        permitido = false
        val antes = eventos.toList()
        for (accion in listOf<() -> Unit>({ g.abrir(b) }, { g.cerrarActual() }, { g.actual() })) {
            try { accion(); fail("debía fallar por el hilo") } catch (e: IllegalStateException) { assertEquals("hilo no permitido", e.message) }
        }
        assertEquals("sin efectos", antes, eventos)
        assertTrue(cuenta.estaAbierta)
    }

    // ------------------------------------------------------------------------------------------------ control de acceso de la cuenta

    private fun solicitud(metodo: String, ruta: String) = Solicitud("n1", metodo, ruta, emptyMap(), null)

    @Test
    fun `el control de una cuenta cerrada deniega todo aunque el control base sea permisivo`() {
        val guardia = GuardiaDeCuenta()
        var invocaciones = 0
        val api = ApiLocal(listOf(Ruta("GET", "/datos") { invocaciones++; Respuesta.ok(mapOf("x" to 1)) }), ControlDeCuenta(ControlAbierto, guardia))
        assertEquals(200, api.manejar(solicitud("GET", "/datos")).estado)
        guardia.cerrar()
        for ((m, r) in listOf("GET" to "/datos", "POST" to "/datos", "GET" to "/no-existe")) assertEquals("$m $r", 401, api.manejar(solicitud(m, r)).estado)
        assertEquals("solo se ejecutó la petición hecha con la cuenta abierta", 1, invocaciones)
    }

    @Test
    fun `una excepcion del control base sigue siendo denegacion`() {
        val roto = object : ControlAcceso { override fun permite(solicitud: Solicitud): Boolean = throw IllegalStateException("x") }
        val api = ApiLocal(listOf(Ruta("GET", "/datos") { Respuesta.ok(1) }), ControlDeCuenta(roto, GuardiaDeCuenta()))
        assertEquals(401, api.manejar(solicitud("GET", "/datos")).estado)
    }

    @Test
    fun `la guardia se cierra para siempre`() {
        val g = GuardiaDeCuenta()
        g.exigirAbierta()
        g.cerrar()
        g.cerrar()
        assertFalse(g.estaAbierta)
        try { g.exigirAbierta(); fail() } catch (e: CuentaCerradaException) { /* esperado */ }
    }

    // ------------------------------------------------------------------------------------------------ nombre de la base

    private fun sha(texto: String) = MessageDigest.getInstance("SHA-256").digest(texto.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    @Test
    fun `el nombre de la base es el SHA-256 completo del UID, sin truncar y sin el correo`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", CuentaId.sha256Hex("abc"))
        val id = CuentaId.de(a)
        assertEquals("finsana-" + sha(a) + ".db", id.nombreDeBase())
        assertEquals(64, id.huella.length)
        assertEquals(8 + 64 + 3, id.nombreDeBase().length)
        assertTrue(Regex("^finsana-[0-9a-f]{64}\\.db$").matches(id.nombreDeBase()))
        assertFalse("el UID no aparece en claro", id.nombreDeBase().contains(a))
        assertFalse("toString no imprime el UID", id.toString().contains(a))
        assertTrue(id.toString().startsWith("CuentaId(" + sha(a).take(8)))
    }

    @Test
    fun `nunca coincide con finsana punto db y distingue cuentas`() {
        assertEquals(CuentaId.de(a), CuentaId.de(a))
        assertTrue(CuentaId.de(a).nombreDeBase() != CuentaId.de(b).nombreDeBase())
        val nombres = (1..2000).map { CuentaId.de(UUID.randomUUID().toString()).nombreDeBase() }
        assertEquals("sin colisiones", 2000, nombres.toSet().size)
        assertTrue(nombres.none { it == "finsana.db" })
    }

    @Test
    fun `solo se aceptan UUID canonicos en minusculas`() {
        CuentaId.de(UUID.randomUUID().toString()) // lo que entrega Supabase
        for (malo in listOf("persona@correo.test", "", " ", a.uppercase(), a.replace("-", ""), "$a\n", " $a", "gggggggg-0000-4000-8000-00000000000a")) {
            try { CuentaId.de(malo); fail("debía rechazar '$malo'") } catch (e: IllegalArgumentException) { /* esperado */ }
        }
    }
}
