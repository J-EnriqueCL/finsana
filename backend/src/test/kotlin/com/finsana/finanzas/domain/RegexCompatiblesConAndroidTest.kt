package com.finsana.finanzas.domain

import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Las expresiones regulares del núcleo (y del código de la variante `prueba`) también corren en Android, cuyo motor es ICU y NO la clase `java.util.regex`
 * de la JVM de estas pruebas. Diferencia que ya causó una caída real (emulador, 4.7): la JVM acepta una llave de cierre literal sin escapar
 * (`\{IMPORTE_\d{1,2}}`), ICU lanza `PatternSyntaxException`. La JVM no puede detectarlo ejecutando el patrón, así que esta prueba lo busca en el código
 * fuente: en cada literal `Regex(...)`, toda `{` o `}` debe ser escapada (`\{`, `\}`) o formar parte de un cuantificador (`{n}`, `{n,}`, `{n,m}`).
 * Limitación: solo mira llaves; otras diferencias entre ICU y la JVM no están cubiertas (la comprobación completa exige ejecutar en Android).
 */
class RegexCompatiblesConAndroidTest {

    /** Devuelve las llaves que ICU rechazaría: las que quedan tras quitar los pares escapados y los cuantificadores. */
    private fun llavesSinEscapar(patron: String): List<Char> {
        val sinEscapes = patron.replace(Regex("""\\."""), "")
        val sinCuantificadores = sinEscapes.replace(Regex("""\{\d+(,\d*)?\}"""), "")
        return sinCuantificadores.filter { it == '{' || it == '}' }.toList()
    }

    private data class Literal(val archivo: Path, val linea: Int, val patron: String)

    private val literalDeRegex = Regex("Regex\\(\\s*(\"\"\"[\\s\\S]*?\"\"\"|\"(?:[^\"\\\\]|\\\\.)*\")")

    private fun literalesDe(raiz: Path): List<Literal> {
        assertTrue(Files.isDirectory(raiz), "no existe $raiz (la prueba debe correr desde backend/)")
        val salida = mutableListOf<Literal>()
        Files.walk(raiz).use { flujo ->
            flujo.filter { it.toString().endsWith(".kt") }.forEach { archivo ->
                val texto = Files.readString(archivo)
                for (m in literalDeRegex.findAll(texto)) {
                    val crudo = m.groupValues[1]
                    val patron = if (crudo.startsWith("\"\"\"")) {
                        crudo.removeSurrounding("\"\"\"")
                    } else {
                        crudo.removeSurrounding("\"").replace("\\\\", "\\").replace("\\\"", "\"").replace("\\$", "$")
                    }
                    salida += Literal(archivo, texto.substring(0, m.range.first).count { it == '\n' } + 1, patron)
                }
            }
        }
        return salida
    }

    private val raices = listOf(
        Paths.get("..", "nucleo", "src", "main", "kotlin"),
        Paths.get("..", "android", "app", "src", "prueba", "kotlin"),
    )

    // ---- el detector detecta lo que debe (si no, la prueba de abajo no demostraría nada) ------------------------------------------------------------

    @Test
    fun `el detector marca la expresion que tumbo la app en Android`() {
        assertEquals(listOf('}'), llavesSinEscapar("""\{IMPORTE_\d{1,2}}"""))
    }

    @Test
    fun `el detector acepta la expresion corregida y los cuantificadores`() {
        for (ok in listOf("""\{IMPORTE_\d{1,2}\}""", """\d{1,3}(?: \d{3})+""", "a{2,}", "x{3}", """[0-9]{1,12}(\.[0-9]{1,2})?""", """\$?\d(?:[\d.,]*\d)?""")) {
            assertEquals(emptyList(), llavesSinEscapar(ok), ok)
        }
    }

    @Test
    fun `el detector marca llaves sueltas de cualquier forma`() {
        for (mal in listOf("{", "}", "a{", "a}", "a{x}", "[{}]", """\d{1,2}}""", """{\d}""")) {
            assertTrue(llavesSinEscapar(mal).isNotEmpty(), mal)
        }
    }

    // ---- el código real ---------------------------------------------------------------------------------------------------------------------------------

    @Test
    fun `el escaneo encuentra las expresiones del codigo (no esta vacio)`() {
        val n = raices.sumOf { literalesDe(it).size }
        assertTrue(n >= 20, "se encontraron solo $n literales Regex(...); el escaneo podria estar roto")
    }

    @Test
    fun `ninguna expresion del nucleo ni de la variante prueba tiene llaves sin escapar`() {
        val malas = raices.flatMap { literalesDe(it) }.filter { llavesSinEscapar(it.patron).isNotEmpty() }
        assertTrue(malas.isEmpty(), "llaves sin escapar (ICU/Android las rechaza): " + malas.joinToString { "${it.archivo.fileName}:${it.linea} -> ${it.patron}" })
    }
}
