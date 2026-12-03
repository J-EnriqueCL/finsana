package com.finsana.app.cuentas

import com.finsana.app.api.Solicitud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Bloque 4.3: las rutas del chat NO cambian las que ya existían y NO llegan a otras variantes. Las 38 permitidas y las 6 denegadas siguen EXACTAMENTE como
 * estaban; el control de `prueba` permite las 38 más las 4 del asistente (y las de la sugerencia, que tienen su propia prueba); y ninguna ruta del asistente aparece en el control comercial ni en
 * `src/main`, `src/cuentas`, `src/comercial*` (se comprueba leyendo el código fuente, desde la carpeta del módulo).
 */
class ControlRestrictivoAsistenteTest {

    /** Copia LITERAL de las 38 rutas permitidas tal como estaban antes del chat. */
    private val permitidasDeSiempre: Set<Pair<String, String>> = setOf(
        "GET" to "/contexto", "GET" to "/categorias", "GET" to "/auth/csrf", "GET" to "/auth/yo",
        "GET" to "/deudas", "POST" to "/deudas", "GET" to "/deudas/{id}", "PUT" to "/deudas/{id}", "PATCH" to "/deudas/{id}/saldo",
        "GET" to "/activos", "POST" to "/activos", "GET" to "/activos/{id}", "PUT" to "/activos/{id}", "DELETE" to "/activos/{id}",
        "PUT" to "/activos/{id}/reserva-emergencia",
        "GET" to "/pasivos", "POST" to "/pasivos", "GET" to "/pasivos/{id}", "PUT" to "/pasivos/{id}", "DELETE" to "/pasivos/{id}",
        "GET" to "/perfil", "PUT" to "/perfil",
        "PUT" to RUTA_POSPUESTO,
        "GET" to "/movimientos", "POST" to "/movimientos", "GET" to "/movimientos/{id}", "PUT" to "/movimientos/{id}", "DELETE" to "/movimientos/{id}",
        "GET" to "/periodos/{mes}", "GET" to "/periodos/{mes}/resumen", "POST" to "/periodos/{mes}/cerrar", "POST" to "/periodos/{mes}/reabrir",
        "GET" to "/periodos/{mes}/saldos/sugeridos", "PUT" to "/periodos/{mes}/saldos",
        "GET" to "/periodos/{mes}/requisitos-analisis",
        "POST" to "/periodos/{mes}/analisis", "GET" to "/periodos/{mes}/analisis", "GET" to "/analisis/{id}",
    )

    /** Copia LITERAL de las 6 denegadas a propósito. */
    private val denegadasDeSiempre: Set<Pair<String, String>> = setOf(
        "POST" to "/auth/logout",
        "GET" to "/respaldo/estado", "POST" to "/respaldo/exportar", "POST" to "/respaldo/restaurar/seleccionar",
        "POST" to "/respaldo/restaurar/confirmar", "POST" to "/respaldo/restaurar/cancelar",
    )

    private val control = ControlRestrictivoPrueba.control

    /** Una solicitud concreta a partir de una plantilla (los segmentos `{x}` se rellenan con un valor cualquiera). */
    private fun concreta(metodo: String, plantilla: String) =
        Solicitud("n", metodo, plantilla.replace(Regex("\\{\\w+\\}"), "valor"), emptyMap(), null)

    @Test
    fun `las 38 rutas permitidas siguen siendo exactamente las mismas`() {
        assertEquals(38, permitidasDeSiempre.size)
        assertEquals(38, ControlRestrictivoPrueba.RUTAS_PERMITIDAS.size)
        assertEquals(permitidasDeSiempre, ControlRestrictivoPrueba.RUTAS_PERMITIDAS.toSet())
    }

    @Test
    fun `las 6 denegadas a proposito siguen denegadas, tambien con las rutas del asistente en el control`() {
        assertEquals(6, ControlRestrictivoPrueba.RUTAS_DENEGADAS_A_PROPOSITO.size)
        assertEquals(denegadasDeSiempre, ControlRestrictivoPrueba.RUTAS_DENEGADAS_A_PROPOSITO.toSet())
        for ((m, t) in denegadasDeSiempre) assertFalse("$m $t", control.permite(concreta(m, t)))
    }

    @Test
    fun `el control de prueba permite las 38 de siempre y las 4 del asistente, 42 sin contar la sugerencia`() {
        assertEquals(4, ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE.size)
        val todas = ControlRestrictivoPrueba.RUTAS_PERMITIDAS + ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE
        assertEquals(42, todas.size)
        assertEquals("sin duplicados", 42, todas.toSet().size)
        for ((m, t) in todas) assertTrue("$m $t", control.permite(concreta(m, t)))
    }

    @Test
    fun `las 4 rutas del asistente son exactamente estas, dos del chat con el servicio y dos del modo guiado`() {
        assertEquals(
            listOf("POST" to "/asistente/mensajes", "GET" to "/asistente/mensajes/{tarea}", "GET" to "/asistente/menu", "POST" to "/asistente/guiado"),
            ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE,
        )
    }

    @Test
    fun `las rutas del asistente solo valen con su lista aparte y nada cercano se permite`() {
        val soloLasDeSiempre = ControlPorLista(ControlRestrictivoPrueba.RUTAS_PERMITIDAS)
        for ((m, t) in ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE) {
            assertFalse("$m $t no debía estar en las de siempre", soloLasDeSiempre.permite(concreta(m, t)))
        }
        for ((m, t) in listOf(
            "PUT" to "/asistente/mensajes", "DELETE" to "/asistente/mensajes/x", "GET" to "/asistente/mensajes", "POST" to "/asistente/mensajes/x",
            "POST" to "/asistente/menu", "GET" to "/asistente/guiado", "PUT" to "/asistente/guiado", "DELETE" to "/asistente/menu",
            "GET" to "/asistente/menu/x", "POST" to "/asistente/guiado/x", "GET" to "/asistente", "GET" to "/asistente/mensajes/x/y",
        )) {
            assertFalse("$m $t", control.permite(Solicitud("n", m, t, emptyMap(), null)))
        }
    }

    @Test
    fun `ninguna ruta del asistente aparece en el control comercial ni en main, cuentas o las comerciales`() {
        val comercial = File("src/comercialComun/kotlin/com/finsana/app/cuentas/ControlRestrictivoComercial.kt")
        assertTrue("el archivo del control comercial debe existir (si no, esta prueba no comprueba nada): ${comercial.path}", comercial.isFile)
        assertFalse(comercial.readText().contains("asistente", ignoreCase = true))
        for (carpeta in listOf("src/main", "src/cuentas", "src/comercial", "src/comercialComun", "src/comercialDepuracion")) {
            val dir = File(carpeta)
            assertTrue("falta $carpeta", dir.isDirectory)
            val ofensores = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { f ->
                val texto = f.readText()
                texto.contains("/asistente/") || texto.contains("\"asistente\"")
            }.map { it.path }.toList()
            assertEquals("$carpeta menciona rutas o la capacidad del asistente: $ofensores", emptyList<String>(), ofensores)
        }
    }
}
