package com.finsana.app.sugerencia

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.ControlPorLista
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Alcance D (P3 opción A): las rutas de los contadores a través del router REAL (`ApiLocal` con el control de `prueba`), con un repositorio FALSO. El
 * repositorio SQLite y la migración se comprueban en el emulador (guion `sugerencia-prueba.mjs` y autopruebas).
 */
class UsoDeSugerenciaTest {

    private class RepositorioFalso : UsoDeSugerenciaRepositorio {
        val sumas = mutableListOf<Triple<Long, Boolean, Boolean>>()
        var guardado = Contadores.CERO
        override fun leer(usuarioId: Long) = guardado
        override fun sumar(usuarioId: Long, mostrada: Boolean, aceptada: Boolean) {
            sumas += Triple(usuarioId, mostrada, aceptada)
        }
    }

    private val repo = RepositorioFalso()
    private val api = ApiLocal(rutasDeSugerencia(repo), ControlRestrictivoPrueba.control)

    private fun pedir(metodo: String, cuerpo: Map<String, Any?>? = null): Respuesta = api.manejar(Solicitud("n", metodo, "/sugerencias/uso", emptyMap(), cuerpo))

    @Test
    fun `GET devuelve solo los tres numeros`() {
        repo.guardado = Contadores(10, 6, 4)
        val r = pedir("GET")
        assertEquals(200, r.estado)
        assertEquals(mapOf("conConcepto" to 10L, "mostradas" to 6L, "aceptadas" to 4L), r.cuerpo)
    }

    @Test
    fun `POST suma un movimiento y responde 204`() {
        for ((mostrada, aceptada) in listOf(false to false, true to false, true to true)) {
            assertEquals(204, pedir("POST", mapOf("mostrada" to mostrada, "aceptada" to aceptada)).estado)
        }
        assertEquals(listOf(Triple(1L, false, false), Triple(1L, true, false), Triple(1L, true, true)), repo.sumas)
    }

    @Test
    fun `aceptada sin mostrada, campos de mas, faltantes o de otro tipo se rechazan sin sumar`() {
        val malos = listOf(
            mapOf("mostrada" to false, "aceptada" to true),
            mapOf("mostrada" to true),
            mapOf("mostrada" to true, "aceptada" to true, "concepto" to "texto"),
            mapOf("mostrada" to "true", "aceptada" to false),
            mapOf("mostrada" to true, "aceptada" to false, "usuarioId" to 2),
            null,
        )
        for (cuerpo in malos) assertTrue("$cuerpo", pedir("POST", cuerpo).estado in listOf(400, 422))
        assertTrue(repo.sumas.isEmpty())
    }

    @Test
    fun `las rutas de la sugerencia son dos, no estan entre las de siempre y no se permiten otros metodos`() {
        assertEquals(listOf("GET" to "/sugerencias/uso", "POST" to "/sugerencias/uso"), ControlRestrictivoPrueba.RUTAS_DE_SUGERENCIA)
        val soloLasDeAntes = ControlPorLista(ControlRestrictivoPrueba.RUTAS_PERMITIDAS + ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE)
        for ((m, t) in ControlRestrictivoPrueba.RUTAS_DE_SUGERENCIA) {
            assertFalse(soloLasDeAntes.permite(Solicitud("n", m, t, emptyMap(), null)))
            assertTrue(ControlRestrictivoPrueba.control.permite(Solicitud("n", m, t, emptyMap(), null)))
        }
        for ((m, t) in listOf("PUT" to "/sugerencias/uso", "DELETE" to "/sugerencias/uso", "GET" to "/sugerencias", "GET" to "/sugerencias/uso/x")) {
            assertFalse("$m $t", ControlRestrictivoPrueba.control.permite(Solicitud("n", m, t, emptyMap(), null)))
        }
    }

    @Test
    fun `ninguna ruta de la sugerencia aparece en main, cuentas ni en las comerciales`() {
        for (carpeta in listOf("src/main", "src/cuentas", "src/comercial", "src/comercialComun", "src/comercialDepuracion")) {
            val dir = File(carpeta)
            assertTrue("falta $carpeta", dir.isDirectory)
            val ofensores = dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.filter { it.readText().contains("/sugerencias") }.map { it.path }.toList()
            assertEquals("$carpeta menciona rutas de la sugerencia: $ofensores", emptyList<String>(), ofensores)
        }
    }
}
