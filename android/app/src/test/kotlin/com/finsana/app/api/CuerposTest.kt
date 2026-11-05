package com.finsana.app.api

import com.finsana.finanzas.domain.TipoDeuda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CuerposTest {

    private fun lector(cuerpo: Map<String, Any?>?, vararg permitidos: String) = LectorCuerpo(cuerpo, permitidos.toSet())

    private fun detalles(bloque: () -> Unit): List<Pair<String, String>> =
        assertThrows(ValidacionFallida::class.java, bloque).detalles.map { it.campo to it.mensaje }

    @Test
    fun `un cuerpo ausente o con propiedades desconocidas es CUERPO_INVALIDO`() {
        assertThrows(CuerpoInvalido::class.java) { lector(null, "a") }
        val e = assertThrows(CuerpoInvalido::class.java) { lector(mapOf("a" to 1, "usuarioId" to 7), "a") }
        assertEquals("usuarioId", e.detalles.single().campo)
        assertEquals("propiedad no permitida", e.detalles.single().mensaje)
    }

    @Test
    fun `los textos exigen contenido y respetan el maximo, con los mensajes del backend`() {
        val l = lector(mapOf("nombre" to "   ", "largo" to "x".repeat(121)), "nombre", "largo", "falta")
        l.texto("nombre", max = 120)
        l.texto("largo", max = 120)
        l.texto("falta", max = 120)
        assertEquals(
            listOf("nombre" to "es obligatorio", "largo" to "no puede exceder 120 caracteres", "falta" to "es obligatorio"),
            detalles { l.cerrar() },
        )
    }

    @Test
    fun `un texto que no es cadena es un error de forma inmediato`() {
        val e = assertThrows(CuerpoInvalido::class.java) { lector(mapOf("nombre" to 5), "nombre").texto("nombre") }
        assertEquals("valor con formato no válido", e.detalles.single().mensaje)
    }

    @Test
    fun `los decimales aceptan cadena o numero y validan signo y digitos como Bean Validation`() {
        val l = lector(mapOf("a" to "150.50", "b" to BigDecimal("12.500"), "c" to "-1", "d" to "1.234", "e" to "1234567890123"), "a", "b", "c", "d", "e")
        assertEquals(BigDecimal("150.50"), l.decimal("a", enteros = 12))
        assertEquals(BigDecimal("12.500"), l.decimal("b", enteros = 12)) // 12.500 tiene 1 decimal significativo
        l.decimal("c", enteros = 12)
        l.decimal("d", enteros = 12)
        l.decimal("e", enteros = 12)
        assertEquals(
            listOf(
                "c" to "no puede ser negativo",
                "d" to "admite hasta 12 enteros y 2 decimales",
                "e" to "admite hasta 12 enteros y 2 decimales",
            ),
            detalles { l.cerrar() },
        )
    }

    @Test
    fun `un decimal ilegible o de otro tipo es un error de forma`() {
        assertThrows(CuerpoInvalido::class.java) { lector(mapOf("a" to "abc"), "a").decimal("a", enteros = 12) }
        assertThrows(CuerpoInvalido::class.java) { lector(mapOf("a" to true), "a").decimal("a", enteros = 12) }
    }

    @Test
    fun `un exponente enorme es un decimal valido para BigDecimal pero la validacion de digitos lo rechaza antes de usarlo`() {
        // No llega nunca al dominio ni a la base (setScale(2) de 1E+999999999 agotaria memoria).
        listOf("1e999999999", "1e-999999999", "9e12", "0.0000001").forEach { texto ->
            val l = lector(mapOf("a" to texto), "a")
            l.decimal("a", enteros = 12)
            assertEquals(listOf("a" to "admite hasta 12 enteros y 2 decimales"), detalles { l.cerrar() })
        }
    }

    @Test
    fun `un decimal opcional ausente es nulo y no es error`() {
        val l = lector(mapOf(), "tasa")
        assertNull(l.decimal("tasa", obligatorio = false, enteros = 4))
        l.cerrar()
    }

    @Test
    fun `una enumeracion invalida es error de forma y una ausente es obligatoria`() {
        val e = assertThrows(CuerpoInvalido::class.java) { lector(mapOf("tipo" to "NO_EXISTE"), "tipo").enumeracion("tipo", TipoDeuda.entries) }
        assertEquals("tipo", e.detalles.single().campo)
        assertEquals(TipoDeuda.HIPOTECARIA, lector(mapOf("tipo" to "HIPOTECARIA"), "tipo").enumeracion("tipo", TipoDeuda.entries))
        val l = lector(mapOf(), "tipo")
        l.enumeracion("tipo", TipoDeuda.entries)
        assertEquals(listOf("tipo" to "es obligatorio"), detalles { l.cerrar() })
    }

    @Test
    fun `los booleanos usan el valor por defecto cuando faltan y rechazan otros tipos`() {
        assertEquals(true, lector(mapOf(), "activa").booleano("activa", obligatorio = false, porDefecto = true))
        assertEquals(false, lector(mapOf("activa" to false), "activa").booleano("activa", porDefecto = true))
        assertThrows(CuerpoInvalido::class.java) { lector(mapOf("activa" to "si"), "activa").booleano("activa") }
        val l = lector(mapOf(), "activa")
        l.booleano("activa")
        assertEquals(listOf("activa" to "es obligatorio"), detalles { l.cerrar() })
    }

    @Test
    fun `todas las restricciones se acumulan y se lanzan juntas`() {
        val l = lector(mapOf("nombre" to "", "monto" to "-5"), "nombre", "monto")
        l.texto("nombre", max = 120)
        l.decimal("monto", enteros = 12)
        val d = detalles { l.cerrar() }
        assertEquals(2, d.size)
        assertTrue("nombre" to "es obligatorio" in d && "monto" to "no puede ser negativo" in d)
    }
}
