package com.finsana.app.api

import com.finsana.app.respaldo.ServicioRespaldo
import com.finsana.finanzas.domain.ActivoService
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.DeudaService
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.MovimientoService
import com.finsana.finanzas.domain.PasivoService
import com.finsana.finanzas.domain.PerfilService
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.RequisitosAnalisisService
import com.finsana.finanzas.domain.ResumenPeriodoService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * Control de no regresión 4.C.3 (`docs/asistente-chat-etapa4.md`): la lista de rutas del router de la app PERSONAL no contiene `/asistente`.
 *
 * `Servicios` necesita clases de Android y no se puede construir en una prueba de la JVM. Las funciones `rutas*` solo capturan sus servicios en los
 * manejadores, así que aquí se arma la lista REAL con las mismas funciones y en el mismo orden que `Servicios.kt`, con servicios sin inicializar que
 * nunca se invocan. Para que la copia no se quede atrás, otra prueba compara las funciones usadas con las que aparecen en `Servicios.kt`.
 */
class RutasPersonalSinAsistenteTest {

    private val reloj = Clock.fixed(Instant.parse("2026-11-03T19:00:00Z"), ZoneId.of("America/Mazatlan"))

    /** Instancia sin ejecutar el constructor. Solo sirve para armar la lista de rutas: ningún manejador de las rutas que la usan se ejecuta aquí. */
    private inline fun <reified T : Any> sinInicializar(): T {
        val clase = Class.forName("sun.misc.Unsafe")
        val campo = clase.getDeclaredField("theUnsafe").apply { isAccessible = true }
        return clase.getMethod("allocateInstance", Class::class.java).invoke(campo.get(null), T::class.java) as T
    }

    private fun rutasDeLaPersonal(): List<Ruta> =
        rutasBasicas(reloj, "token-de-prueba") +
            rutasPatrimonio(sinInicializar<DeudaService>(), sinInicializar<ActivoService>(), sinInicializar<PasivoService>()) +
            rutasMovimientos(sinInicializar<MovimientoService>()) +
            rutasPeriodos(sinInicializar<PeriodoService>(), sinInicializar<ResumenPeriodoService>(), IndicadorFinancieroService(), reloj) +
            rutasAnalisis(sinInicializar<AnalisisService>()) +
            rutasRequisitos(sinInicializar<RequisitosAnalisisService>()) +
            rutasPerfil(sinInicializar<PerfilService>()) +
            rutasRespaldo(sinInicializar<ServicioRespaldo>())

    private val funcionesUsadas = setOf(
        "rutasBasicas", "rutasPatrimonio", "rutasMovimientos", "rutasPeriodos", "rutasAnalisis", "rutasRequisitos", "rutasPerfil", "rutasRespaldo",
    )

    private fun fuente(ruta: String): String {
        val f = File(ruta)
        assertTrue("no existe $ruta (la prueba debe correr desde el modulo app)", f.isFile)
        return f.readText()
    }

    @Test
    fun `ninguna plantilla del router personal menciona el asistente`() {
        val rutas = rutasDeLaPersonal()
        // La lista no está vacía ni recortada: si lo estuviera, la comprobación siguiente no demostraría nada.
        assertTrue("solo ${rutas.size} rutas", rutas.size >= 30)
        assertTrue(rutas.any { it.plantilla == "/perfil" })
        assertTrue(rutas.any { it.plantilla == "/periodos/{mes}/analisis" })
        val delAsistente = rutas.filter { it.plantilla.contains("asistente", ignoreCase = true) }.map { "${it.metodo} ${it.plantilla}" }
        assertEquals(emptyList<String>(), delAsistente)
    }

    @Test
    fun `las rutas del asistente responden 404 en el router personal`() {
        val api = ApiLocal(rutasDeLaPersonal(), ControlAbierto)
        val peticiones = listOf(
            "POST" to "/asistente/mensajes", "GET" to "/asistente/mensajes/abc", "GET" to "/asistente/menu", "POST" to "/asistente/guiado",
        )
        for ((metodo, ruta) in peticiones) {
            assertEquals("$metodo $ruta", 404, api.manejar(Solicitud("n1", metodo, ruta, emptyMap(), null)).estado)
        }
    }

    @Test
    fun `esta prueba arma las mismas funciones de rutas que Servicios mas las adicionales`() {
        val texto = fuente("src/main/kotlin/com/finsana/app/Servicios.kt")
        val bloque = texto.substringAfter("val api = ApiLocal(").substringBefore("val procesador")
        assertEquals(funcionesUsadas, Regex("""\b(rutas[A-Z]\w*)\(""").findAll(bloque).map { it.groupValues[1] }.toSet())
        assertTrue("Servicios debe sumar rutasAdicionales", bloque.contains("rutasAdicionales"))
    }

    @Test
    fun `el codigo de la app personal no registra rutas adicionales ni usa el paquete del asistente`() {
        val raiz = File("src/main/kotlin")
        assertTrue(raiz.isDirectory)
        val archivos = raiz.walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("solo ${archivos.size} archivos", archivos.size >= 20)
        // `Servicios.kt` la declara como `rutasAdicionales: List<Ruta> = emptyList()` (con tipo); lo que se busca es que alguien la PASE: `rutasAdicionales = ...`.
        val conAdicionales = archivos.filter { Regex("""rutasAdicionales\s*=""").containsMatchIn(it.readText()) }.map { it.name }
        assertEquals(emptyList<String>(), conAdicionales)
        val conPaquete = archivos.filter { it.readText().contains("com.finsana.app.asistente") }.map { it.name }
        assertFalse("usan el paquete del asistente: $conPaquete", conPaquete.isNotEmpty())
    }
}
