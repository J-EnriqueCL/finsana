package com.finsana.app.datos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Formato del respaldo: la parte pura (sin base de datos). La validación contra SQLite real se prueba en el emulador. */
class RespaldoTest {

    private val ahora = Instant.parse("2026-11-03T19:00:00Z")

    private fun contenido(): Respaldo.Contenido {
        val tablas = Respaldo.TABLAS.associateWith { emptyList<Map<String, Any?>>() }.toMutableMap()
        tablas["usuario"] = listOf(mapOf("id" to 1L, "email" to "yo@este-telefono.local", "nombre" to "Yo", "creado_en" to "2026-11-03"))
        tablas["deuda"] = listOf(mapOf("id" to 7L, "nombre" to "Tarjeta «Ñandú» \"x\" \\ \n fin", "tasa_interes_anual" to null, "activa" to 1L))
        return Respaldo.Contenido(tablas, mapOf("deuda" to 9L))
    }

    private fun archivo() = Respaldo.serializar(contenido(), Migraciones.VERSION_ACTUAL, ahora)

    @Test
    fun `serializar e interpretar devuelve exactamente lo mismo, con acentos, comillas y saltos de linea`() {
        val a = Respaldo.interpretar(archivo())
        assertEquals(Migraciones.VERSION_ACTUAL, a.esquema)
        assertEquals(ahora, a.creadoEn)
        assertEquals(contenido().tablas, a.contenido.tablas)
        assertEquals(mapOf("deuda" to 9L), a.contenido.secuencias)
        assertEquals(64, a.huella.length)
    }

    @Test
    fun `el mismo contenido da siempre el mismo archivo y la huella cambia si cambia un dato`() {
        assertTrue(archivo().contentEquals(archivo()))
        val otro = Respaldo.Contenido(contenido().tablas + ("pasivo" to listOf(mapOf("id" to 1L))), contenido().secuencias)
        assertNotEquals(Respaldo.interpretar(archivo()).huella, Respaldo.interpretar(Respaldo.serializar(otro, Migraciones.VERSION_ACTUAL, ahora)).huella)
    }

    @Test
    fun `un byte alterado, un truncado o un archivo vacio o ajeno se rechazan`() {
        val b = archivo()
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(ByteArray(0)) }
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar("hola\nmundo".toByteArray()) }
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(b.copyOf(b.size - 3)) }
        val alterado = b.copyOf().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }
        val e = assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(alterado) }
        assertTrue(e.message, e.message!!.contains("huella"))
    }

    @Test
    fun `una version de datos mas nueva que la app se rechaza y una anterior a los respaldos tambien`() {
        val nuevo = Respaldo.serializar(contenido(), Migraciones.VERSION_ACTUAL + 1, ahora)
        val e = assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(nuevo) }
        assertTrue(e.message, e.message!!.contains("más nueva"))
        val viejo = Respaldo.serializar(contenido(), Respaldo.ESQUEMA_MINIMO - 1, ahora)
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(viejo) }
    }

    @Test
    fun `una tabla de mas o de menos y un valor que no es texto ni entero se rechazan`() {
        val sinTabla = Respaldo.Contenido(contenido().tablas - "recomendacion", emptyMap())
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(Respaldo.serializar(sinTabla, Migraciones.VERSION_ACTUAL, ahora)) }
        val conTablaAjena = Respaldo.Contenido(contenido().tablas + ("secretos" to emptyList()), emptyMap())
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(Respaldo.serializar(conTablaAjena, Migraciones.VERSION_ACTUAL, ahora)) }
        val decimal = Respaldo.Contenido(contenido().tablas + ("deuda" to listOf(mapOf("id" to java.math.BigDecimal("1.5")))), emptyMap())
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(Respaldo.serializar(decimal, Migraciones.VERSION_ACTUAL, ahora)) }
    }

    @Test
    fun `un contador negativo o de una tabla desconocida se rechaza`() {
        val negativo = Respaldo.Contenido(contenido().tablas, mapOf("deuda" to -1L))
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(Respaldo.serializar(negativo, Migraciones.VERSION_ACTUAL, ahora)) }
        val ajeno = Respaldo.Contenido(contenido().tablas, mapOf("otra" to 1L))
        assertThrows(Respaldo.RespaldoInvalido::class.java) { Respaldo.interpretar(Respaldo.serializar(ajeno, Migraciones.VERSION_ACTUAL, ahora)) }
    }

    @Test
    fun `RespaldoInvalido es una excepcion NO comprobada y asi la transaccion se revierte y no se confirma a medias`() {
        assertTrue(RuntimeException::class.java.isAssignableFrom(Respaldo.RespaldoInvalido::class.java))
    }
}
