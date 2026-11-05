package com.finsana.app.json

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class JsonTest {

    @Test
    fun `lee objetos arreglos cadenas numeros exactos booleanos y nulos`() {
        val v = Json.leer("""{"a":[1,2.50,-3],"b":"x\"y\n\u00e1","c":true,"d":null,"e":{}}""") as Map<*, *>
        assertEquals(listOf(BigDecimal("1"), BigDecimal("2.50"), BigDecimal("-3")), v["a"])
        assertEquals("x\"y\n\u00e1", v["b"])
        assertEquals(true, v["c"])
        assertTrue(v.containsKey("d") && v["d"] == null)
        assertEquals(emptyMap<String, Any?>(), v["e"])
    }

    @Test
    fun `un decimal conserva todos sus digitos y su escala`() {
        assertEquals(BigDecimal("12345678901234567890.123456"), Json.leer("12345678901234567890.123456"))
    }

    @Test
    fun `rechaza texto sobrante claves repetidas y entradas incompletas`() {
        listOf("""{"a":1} x""", """{"a":1,"a":2}""", "{", """{"a"}""", "[1,]", """{"a":1,}""", "", "tru", "\"sin cerrar").forEach {
            assertThrows("debía rechazar: $it", JsonInvalido::class.java) { Json.leer(it) }
        }
    }

    @Test
    fun `rechaza numeros mal formados y la notacion cientifica`() {
        listOf("01", "-", "1.", ".5", "1e5", "1E+999999999", "+1", "0x10", "NaN", "Infinity").forEach {
            assertThrows("debía rechazar: $it", JsonInvalido::class.java) { Json.leer(it) }
        }
    }

    @Test
    fun `rechaza controles sin escapar y escapes invalidos`() {
        assertThrows(JsonInvalido::class.java) { Json.leer("\"a\u0001b\"") }
        assertThrows(JsonInvalido::class.java) { Json.leer("\"\\q\"") }
        assertThrows(JsonInvalido::class.java) { Json.leer("\"\\u12G4\"") }
    }

    @Test
    fun `limita la profundidad`() {
        val profundo = "[".repeat(40) + "]".repeat(40)
        assertThrows(JsonInvalido::class.java) { Json.leer(profundo) }
        Json.leer("[".repeat(30) + "]".repeat(30))
    }

    @Test
    fun `escribe importes como cadena con al menos dos decimales y enteros como numeros`() {
        val texto = Json.escribir(mapOf("monto" to Importe(BigDecimal("0")), "otro" to Importe(BigDecimal("12.345")), "id" to 7L, "n" to 3))
        assertEquals("""{"monto":"0.00","otro":"12.345","id":7,"n":3}""", texto)
    }

    @Test
    fun `escribe enumeraciones nulos y listas, y escapa lo peligroso`() {
        val texto = Json.escribir(mapOf("e" to Thread.State.NEW, "z" to null, "l" to listOf(true, "a\"b\\c\n\u2028</script>")))
        assertEquals("""{"e":"NEW","z":null,"l":[true,"a\"b\\c\n\u2028</script>"]}""", texto)
        // Ida y vuelta.
        val vuelta = Json.leer(texto) as Map<*, *>
        assertEquals("a\"b\\c\n\u2028</script>", (vuelta["l"] as List<*>)[1])
    }

    @Test
    fun `un tipo no soportado es un error de programacion`() {
        assertThrows(IllegalArgumentException::class.java) { Json.escribir(mapOf("x" to Any())) }
        assertThrows(IllegalArgumentException::class.java) { Json.escribir(mapOf(1 to "x")) }
    }
}
