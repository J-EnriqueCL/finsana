package com.finsana.app.sesion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Alcance C: la app personal (`MainActivity`) y la pantalla de datos de prueba y comercial (`FinanzasPruebaActivity`) registran el MISMO canal mínimo de
 * apariencia, antes de cargar la página, y conservan el almacenamiento del navegador apagado. Lee las fuentes, como `ParidadWebViewTest`.
 */
class ParidadDeAparienciaTest {
    private fun leer(ruta: String): String {
        val f = File(ruta)
        assertTrue("no se encontró $ruta", f.exists())
        return f.readText().replace("\r\n", "\n")
    }

    private val principal = leer("src/main/kotlin/com/finsana/app/MainActivity.kt")
    private val datos = leer("src/cuentas/kotlin/com/finsana/app/sesion/FinanzasPruebaActivity.kt")

    private fun bloque(fuente: String): String = fuente.substringAfter("private fun registrarApariencia(webView: WebView) {").substringBefore("\n    }\n")

    @Test
    fun `las dos pantallas registran el canal de apariencia con el mismo nombre y solo para el origen local`() {
        for ((nombre, fuente, origen) in listOf(Triple("MainActivity", principal, "ORIGEN"), Triple("FinanzasPruebaActivity", datos, "MainActivity.ORIGEN"))) {
            val b = bloque(fuente)
            assertTrue("$nombre registra el listener", b.contains("addWebMessageListener(webView, PuenteDeApariencia.OBJETO_JS, setOf($origen)"))
            assertTrue("$nombre inyecta el valor inicial solo si hay soporte", b.contains("WebViewFeature.DOCUMENT_START_SCRIPT") && b.contains("addDocumentStartJavaScript"))
            assertTrue("$nombre usa solo la palabra vigente", b.contains("ScriptDeApariencia.script(preferencia.actual())"))
            assertEquals("$nombre debe llamar al registro del canal una sola vez", 1, Regex("(?<!fun )registrarApariencia\\(webView\\)").findAll(fuente).count())
            val llamada = fuente.indexOf("        registrarApariencia(webView)")
            assertTrue("$nombre debe llamarlo en su arranque", llamada >= 0)
            assertTrue("$nombre lo hace antes de cargar la página", llamada < fuente.indexOf("loadUrl("))
        }
    }

    @Test
    fun `el bloque que registra el canal es el mismo en las dos pantallas salvo la constante del origen`() {
        val a = bloque(principal).replace("MainActivity.ORIGEN", "ORIGEN")
        val b = bloque(datos).replace("MainActivity.ORIGEN", "ORIGEN")
        assertEquals(a, b)
    }

    @Test
    fun `el almacenamiento del navegador sigue apagado en las dos pantallas`() {
        assertTrue(principal.contains("s.domStorageEnabled = false"))
        assertTrue(datos.contains("s.domStorageEnabled = false"))
        assertFalse(principal.contains("domStorageEnabled = true"))
        assertFalse(datos.contains("domStorageEnabled = true"))
    }

    @Test
    fun `el listener del canal solo atiende al marco principal del origen local y solo mensajes de texto`() {
        val canal = leer("src/main/kotlin/com/finsana/app/apariencia/Apariencia.kt")
        assertTrue(canal.contains("if (!isMainFrame || sourceOrigin.toString() != origenPermitido) return"))
        assertTrue(canal.contains("message.type == WebMessageCompat.TYPE_STRING"))
    }

    @Test
    fun `las preferencias guardan una sola palabra con una sola escritura`() {
        val canal = leer("src/main/kotlin/com/finsana/app/apariencia/Apariencia.kt")
        assertEquals(1, Regex("putString\\(").findAll(canal).count())
        assertTrue(canal.contains("putString(CLAVE, valor)"))
        assertTrue(canal.contains("MODE_PRIVATE"))
    }

    @Test
    fun `el canal de datos sigue siendo uno solo y no se mezcla con el de apariencia`() {
        assertTrue(principal.contains("PuenteWeb.OBJETO_JS"))
        assertTrue(datos.contains("\"finsanaNativo\""))
        assertFalse(bloque(principal).contains("finsanaNativo"))
        assertFalse(bloque(datos).contains("finsanaNativo"))
    }
}
