package com.finsana.app.datos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Política de [TransaccionesLocales] con un motor falso: no prueba SQLite (eso lo hacen las autopruebas del emulador), prueba
 * las decisiones: abrir, unirse, revertir, marcar rollback-only, confirmar tras excepción comprobada y restablecer el estado.
 */
class TransaccionesLocalesTest {

    private class ConexionFalsa : ConexionTransaccional {
        val eventos = ArrayList<String>()
        var fallarAlConfirmar = false
        var fallarAlRevertir = false

        override fun comenzar(soloLectura: Boolean) {
            eventos += if (soloLectura) "comenzar:lectura" else "comenzar:escritura"
        }

        override fun confirmar() {
            eventos += "confirmar"
            if (fallarAlConfirmar) throw IllegalStateException("disco lleno")
        }

        override fun revertir() {
            eventos += "revertir"
            if (fallarAlRevertir) throw IllegalStateException("no se pudo revertir")
        }
    }

    private val conexion = ConexionFalsa()
    private val tx = TransaccionesLocales(conexion)

    @Test
    fun `una escritura sin transaccion en curso abre y confirma`() {
        val r = tx.escritura("op") { 42 }
        assertEquals(42, r)
        assertEquals(listOf("comenzar:escritura", "confirmar"), conexion.eventos)
        assertFalse(tx.enCurso)
    }

    @Test
    fun `una lectura sin transaccion en curso abre en modo de solo lectura y confirma`() {
        tx.lectura("op") { "x" }
        assertEquals(listOf("comenzar:lectura", "confirmar"), conexion.eventos)
    }

    @Test
    fun `RuntimeException y Error revierten y se relanza la misma instancia`() {
        val a = IllegalStateException("a")
        assertSame(a, assertThrows(IllegalStateException::class.java) { tx.escritura("op") { throw a } })
        val b = AssertionError("b")
        assertSame(b, assertThrows(AssertionError::class.java) { tx.escritura("op") { throw b } })
        assertEquals(listOf("comenzar:escritura", "revertir", "comenzar:escritura", "revertir"), conexion.eventos)
    }

    @Test
    fun `una excepcion comprobada confirma y se relanza la misma instancia`() {
        val e = IOException("comprobada")
        assertSame(e, assertThrows(IOException::class.java) { tx.escritura("op") { throw e } })
        assertEquals(listOf("comenzar:escritura", "confirmar"), conexion.eventos)
    }

    @Test
    fun `un bloque unido no abre otra transaccion ni confirma por su cuenta`() {
        tx.escritura("externa") {
            assertTrue(tx.enCurso)
            tx.lectura("interna-lectura") { }
            tx.escritura("interna-escritura") { tx.lectura("mas-interna") { } }
        }
        assertEquals(listOf("comenzar:escritura", "confirmar"), conexion.eventos)
        assertFalse(tx.enCurso)
    }

    @Test
    fun `una escritura unida a una lectura no cambia el modo de la transaccion en curso`() {
        // El motor real impide escribir (query_only); aquí se comprueba que no se abre una transaccion de escritura aparte.
        tx.lectura("externa") { tx.escritura("interna") { } }
        assertEquals(listOf("comenzar:lectura", "confirmar"), conexion.eventos)
    }

    @Test
    fun `un fallo en un bloque unido, aunque se capture, marca la exterior y al terminar se revierte con TransaccionRevertida`() {
        val e = assertThrows(TransaccionRevertidaException::class.java) {
            tx.escritura("externa") {
                runCatching { tx.escritura("interna") { throw IllegalStateException("falla") } }
                "la externa sigue como si nada"
            }
        }
        assertTrue(e.message!!.contains("externa"))
        assertEquals(listOf("comenzar:escritura", "revertir"), conexion.eventos)
        assertFalse(tx.enCurso)
    }

    @Test
    fun `una excepcion comprobada en un bloque unido no marca la transaccion`() {
        tx.escritura("externa") { runCatching { tx.escritura("interna") { throw IOException("comprobada") } } }
        assertEquals(listOf("comenzar:escritura", "confirmar"), conexion.eventos)
    }

    @Test
    fun `si la exterior termina con excepcion comprobada pero estaba marcada, se revierte`() {
        val e = IOException("comprobada")
        assertSame(
            e,
            assertThrows(IOException::class.java) {
                tx.escritura("externa") {
                    runCatching { tx.escritura("interna") { throw IllegalStateException("falla") } }
                    throw e
                }
            },
        )
        assertEquals(listOf("comenzar:escritura", "revertir"), conexion.eventos)
    }

    @Test
    fun `el estado se restablece tras cualquier desenlace y la siguiente operacion abre una nueva transaccion`() {
        runCatching { tx.escritura("a") { runCatching { tx.escritura("b") { error("falla") } } } }
        assertFalse(tx.enCurso)
        conexion.eventos.clear()
        tx.escritura("siguiente") { }
        assertEquals(listOf("comenzar:escritura", "confirmar"), conexion.eventos)
    }

    @Test
    fun `un fallo al confirmar se propaga y deja el estado limpio`() {
        conexion.fallarAlConfirmar = true
        assertThrows(IllegalStateException::class.java) { tx.escritura("op") { } }
        assertFalse(tx.enCurso)
        conexion.fallarAlConfirmar = false
        conexion.eventos.clear()
        tx.escritura("otra") { }
        assertEquals(listOf("comenzar:escritura", "confirmar"), conexion.eventos)
    }

    @Test
    fun `si falla el bloque y tambien revertir, se lanza el original con el segundo como suprimido`() {
        conexion.fallarAlRevertir = true
        val original = IllegalArgumentException("original")
        val lanzada = assertThrows(IllegalArgumentException::class.java) { tx.escritura("op") { throw original } }
        assertSame(original, lanzada)
        assertEquals("no se pudo revertir", lanzada.suppressed.single().message)
        assertFalse(tx.enCurso)
    }

    @Test
    fun `el verificador de hilo se invoca en cada entrada y, si falla, no se abre nada`() {
        var llamadas = 0
        val txConGuardia = TransaccionesLocales(conexion) {
            llamadas++
            if (llamadas == 3) throw IllegalStateException("hilo equivocado")
        }
        txConGuardia.escritura("a") { txConGuardia.lectura("b") { } } // 2 llamadas
        assertEquals(2, llamadas)
        conexion.eventos.clear()
        assertThrows(IllegalStateException::class.java) { txConGuardia.escritura("c") { } }
        assertTrue(conexion.eventos.isEmpty())
    }
}
