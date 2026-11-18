package com.finsana.app.sesion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * La pantalla de datos de la variante prueba COPIA la configuración de seguridad del WebView de `MainActivity` (que no se toca). Esta prueba lee los
 * dos archivos fuente y exige que los ajustes sean idénticos, para que la copia no se desfase en silencio.
 */
class ParidadWebViewTest {

    private fun leer(ruta: String): String {
        val f = File(ruta)
        assertTrue("no se encontró $ruta (las pruebas corren con el módulo app como directorio de trabajo)", f.exists())
        // Los saltos de línea dependen de core.autocrlf (CRLF en un checkout de Windows): se normalizan para que la búsqueda no dependa de ellos.
        return f.readText().replace("\r\n", "\n")
    }

    private fun bloqueConfigurar(fuente: String): List<String> {
        val inicio = fuente.indexOf("private fun configurar(s: WebSettings) {")
        assertTrue("no se encontró configurar()", inicio >= 0)
        val fin = fuente.indexOf("\n    }\n", inicio)
        return fuente.substring(inicio, fin).lines().drop(1)
            .map { it.substringBefore("//").trim() }
            .filter { it.isNotEmpty() && it != "@Suppress(\"DEPRECATION\")" }
    }

    private val principal = leer("src/main/kotlin/com/finsana/app/MainActivity.kt")
    private val datos = leer("src/cuentas/kotlin/com/finsana/app/sesion/FinanzasPruebaActivity.kt")

    @Test
    fun `los ajustes del WebView son identicos a los de la app personal`() {
        val a = bloqueConfigurar(principal)
        val b = bloqueConfigurar(datos)
        assertTrue("debe haber ajustes", a.size >= 9)
        assertEquals(a, b)
    }

    @Test
    fun `los ajustes de seguridad clave siguen en su valor seguro`() {
        val b = bloqueConfigurar(datos).joinToString("\n")
        for (esperado in listOf(
            "s.domStorageEnabled = false", "s.allowFileAccess = false", "s.allowContentAccess = false", "s.allowFileAccessFromFileURLs = false",
            "s.allowUniversalAccessFromFileURLs = false", "s.javaScriptCanOpenWindowsAutomatically = false",
            "s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW", "s.cacheMode = WebSettings.LOAD_NO_CACHE", "s.setGeolocationEnabled(false)",
        )) assertTrue(esperado, b.contains(esperado))
    }

    @Test
    fun `la pantalla de datos usa el mismo cliente, el mismo origen unico y el mismo puente de mensajes`() {
        assertTrue(datos.contains("ClienteWeb(cargador, MainActivity.DOMINIO)"))
        assertTrue(datos.contains("DialogosWeb(this, MainActivity.ORIGEN, depurable)"))
        assertTrue(datos.contains("setOf(MainActivity.ORIGEN)"))
        assertTrue(datos.contains("WebViewCompat.addWebMessageListener("))
        assertTrue("el puente se registra antes de cargar la página", datos.indexOf("addWebMessageListener") < datos.indexOf("loadUrl("))
        assertFalse("no importa ni usa el singleton de la finsana.db heredada", datos.contains("import com.finsana.app.Composicion"))
        assertTrue(datos.contains("FLAG_SECURE"))
    }

    @Test
    fun `el WebView se destruye y se limpia al cerrar y nunca se reutiliza`() {
        for (llamada in listOf("stopLoading()", "loadUrl(\"about:blank\")", "clearHistory()", "clearCache(true)", "clearFormData()", "destroy()", "removeAllCookies(null)", "deleteAllData()")) {
            assertTrue(llamada, datos.contains(llamada))
        }
        assertTrue("la limpieza también corre si el sistema destruye la pantalla", datos.contains("override fun onDestroy()") && datos.substringAfter("override fun onDestroy()").contains("limpiarWebView()"))
    }
}
