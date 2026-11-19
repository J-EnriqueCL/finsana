package com.finsana.app.apariencia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** El canal de apariencia (alcance C): guarda UNA palabra, solo una de tres, y nada más. */
class AparienciaTest {

    private class AlmacenFalso(var valor: String? = null, private val falla: Boolean = false) : AlmacenDePalabra {
        var escrituras = 0
        override fun leer(): String? {
            if (falla) error("sin acceso")
            return valor
        }

        override fun guardar(valor: String) {
            if (falla) error("sin acceso")
            escrituras++
            this.valor = valor
        }
    }

    @Test
    fun `sin nada guardado la apariencia es sistema`() {
        assertEquals("sistema", PreferenciaDeApariencia(AlmacenFalso()).actual())
    }

    @Test
    fun `las tres palabras se guardan y se leen de vuelta`() {
        val almacen = AlmacenFalso()
        val p = PreferenciaDeApariencia(almacen)
        for (palabra in listOf("oscuro", "claro", "sistema", "oscuro")) {
            assertEquals(palabra, p.procesar(palabra))
            assertEquals(palabra, p.actual())
            assertEquals(palabra, PreferenciaDeApariencia(almacen).actual()) // una instancia nueva (otra apertura de la app) la ve igual
        }
    }

    @Test
    fun `leer devuelve lo guardado y no escribe nada`() {
        val almacen = AlmacenFalso("oscuro")
        assertEquals("oscuro", PreferenciaDeApariencia(almacen).procesar("leer"))
        assertEquals(0, almacen.escrituras)
    }

    @Test
    fun `cualquier otro mensaje se ignora y no cambia lo guardado`() {
        val almacen = AlmacenFalso("claro")
        val p = PreferenciaDeApariencia(almacen)
        for (raro in listOf("", " ", "OSCURO", "Oscuro", "negro", "oscuro ", "oscuro\n", "{\"tema\":\"oscuro\"}", "token-secreto-123", "a".repeat(10_000), "null", "'; drop table")) {
            assertEquals("claro", p.procesar(raro))
        }
        assertEquals("claro", almacen.valor)
        assertEquals(0, almacen.escrituras)
    }

    @Test
    fun `un valor guardado corrupto se trata como sistema`() {
        for (corrupto in listOf("", "negro", "OSCURO", "{\"x\":1}", "oscuro;alert(1)")) {
            assertEquals(corrupto, "sistema", PreferenciaDeApariencia(AlmacenFalso(corrupto)).actual())
        }
    }

    @Test
    fun `un almacen que falla no rompe nada y se sigue al sistema`() {
        val p = PreferenciaDeApariencia(AlmacenFalso(falla = true))
        assertEquals("sistema", p.actual())
        assertEquals("sistema", p.procesar("oscuro"))
    }

    @Test
    fun `lo unico que se escribe es una de las tres palabras`() {
        val escritos = mutableListOf<String>()
        val p = PreferenciaDeApariencia(object : AlmacenDePalabra {
            override fun leer(): String? = escritos.lastOrNull()
            override fun guardar(valor: String) {
                escritos += valor
            }
        })
        for (m in listOf("oscuro", "x", "leer", "claro", "token", "sistema", "{}")) p.procesar(m)
        assertEquals(listOf("oscuro", "claro", "sistema"), escritos)
        assertTrue(escritos.all { it in ValoresDeApariencia.TODOS })
    }

    @Test
    fun `el script inicial solo puede llevar una de las tres palabras`() {
        for (palabra in ValoresDeApariencia.TODOS) assertTrue(ScriptDeApariencia.script(palabra).contains("value:'$palabra'"))
        for (intento in listOf("x'});alert(1);//", "oscuro'+'", "", "OSCURO")) {
            val s = ScriptDeApariencia.script(intento)
            assertTrue(intento, s.contains("value:'sistema'"))
            assertFalse(intento, s.contains("alert"))
        }
        assertTrue(ScriptDeApariencia.script("oscuro").contains("finsanaTemaInicial"))
    }

    @Test
    fun `el canal no comparte nombre con el de datos`() {
        assertEquals("finsanaApariencia", PuenteDeApariencia.OBJETO_JS)
        assertFalse(PuenteDeApariencia.OBJETO_JS == "finsanaNativo")
    }

    @Test
    fun `el codigo del canal no toca datos, sesion, derechos ni el almacenamiento del navegador`() {
        val fuente = java.io.File("src/main/kotlin/com/finsana/app/apariencia/Apariencia.kt").readText()
        // Se quitan los comentarios: lo que cuenta es el código, no que la documentación diga «nunca guardar tokens».
        val codigo = fuente.replace(Regex("/\\*[\\s\\S]*?\\*/"), "").lines().joinToString("\n") { it.substringBefore("//") }
        for (prohibido in listOf("SQLite", "Database", "Composicion", "EjecutorDatos", "SesionPrueba", "Derecho", "token", "Token", "domStorage", "localStorage", "openFileOutput", "File(")) {
            assertFalse("el canal de apariencia no debe usar $prohibido", codigo.contains(prohibido))
        }
        assertEquals("una sola clave en las preferencias", 1, Regex("const val CLAVE\\b").findAll(codigo).count())
    }
}
