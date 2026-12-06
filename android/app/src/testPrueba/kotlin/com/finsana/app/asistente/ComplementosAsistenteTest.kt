package com.finsana.app.asistente

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.ArchivosRechazados
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.app.json.Json
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import com.finsana.finanzas.domain.PosicionActual
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Bloque 4.3: las rutas del chat a través del router REAL (`ApiLocal` con el control restrictivo de `prueba`), con un transporte y un repositorio
 * FALSOS y hilos reales. Comprueba el contrato de `docs/asistente-chat-etapa4.md` §3.A, que `completar` (la base) corre en el hilo de quien consulta y
 * nunca en el de red, y el descarte por cuenta cerrada o generación distinta.
 */
class ComplementosAsistenteTest {

    private val reloj = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC)
    private val posicion = PosicionPatrimonial(
        BigDecimal("100000"), BigDecimal("40000"), BigDecimal("20000"), BigDecimal("30000"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
    )
    private val propuestaOk = """{"herramienta":"simular_gasto","parametros":{"importe":"{IMPORTE_1}","meses":"2"},"consultasRestantes":19,"fallosRestantes":5}"""

    private class RepositorioFalso(private val posicion: PosicionPatrimonial) : PosicionPatrimonialRepositorio {
        val hilos: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun actual(usuarioId: Long): PosicionActual {
            hilos += Thread.currentThread().name
            return PosicionActual(posicion, Instant.parse("2026-11-01T00:00:00Z"))
        }
    }

    /** Transporte falso que anota cada solicitud y el hilo; puede esperar a que la prueba lo libere. */
    private class TransporteFalso(var cuerpo: String, val retener: CountDownLatch? = null) : TransporteHttp {
        val solicitudes: MutableList<SolicitudHttp> = Collections.synchronizedList(mutableListOf())
        val hilos: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val llego = CountDownLatch(1)
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
            solicitudes += solicitud
            hilos += Thread.currentThread().name
            llego.countDown()
            retener?.await(10, TimeUnit.SECONDS)
            return RespuestaHttp(200, cuerpo)
        }
    }

    private val abiertos = mutableListOf<ComplementosAsistente>()

    @After
    fun cerrar() {
        abiertos.forEach { it.cerrar() }
    }

    private fun complemento(t: TransporteHttp, repo: RepositorioFalso, generacion: () -> Long = { 1L }): ComplementosAsistente =
        ComplementosAsistente.crear(
            transporte = t, urlBase = "https://proyecto-ficticio.supabase.co", claveApi = "sb_publishable_CLAVE_FICTICIA_DE_PRUEBA",
            token = { "TOKEN_FICTICIO" }, renovarSesion = { false }, posicion = repo, historial = { error("sin historial") }, reloj = reloj, generacion = generacion,
        ).also { abiertos += it }

    private fun api(c: ComplementosAsistente) = ApiLocal(c.rutas, ControlRestrictivoPrueba.control)

    private fun s(metodo: String, ruta: String, cuerpo: Map<String, Any?>? = null) = Solicitud("n1", metodo, ruta, emptyMap(), cuerpo)

    @Suppress("UNCHECKED_CAST")
    private fun mapa(r: Respuesta) = r.cuerpo as Map<String, Any?>

    /** Pregunta por la tarea hasta que deja de estar pendiente (máximo unos segundos). */
    private fun esperarLista(api: ApiLocal, tarea: String): Respuesta {
        val limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < limite) {
            val r = api.manejar(s("GET", "/asistente/mensajes/$tarea"))
            if (r.estado != 200 || mapa(r)["estado"] != "PENDIENTE") return r
            Thread.sleep(5)
        }
        error("la tarea no terminó a tiempo")
    }

    private fun crear(api: ApiLocal, texto: String): Respuesta = api.manejar(s("POST", "/asistente/mensajes", mapOf("texto" to texto)))

    // ---- el contrato -------------------------------------------------------------------------------------------------------

    @Test
    fun `las rutas del complemento son exactamente las de la lista de rutas del asistente`() {
        val c = complemento(TransporteFalso(propuestaOk), RepositorioFalso(posicion))
        assertEquals(ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE, c.rutas.map { it.metodo to it.plantilla })
    }

    @Test
    fun `lo demas del complemento es lo de siempre`() {
        val c = complemento(TransporteFalso(propuestaOk), RepositorioFalso(posicion))
        assertSame(ArchivosRechazados, c.archivos)
        assertSame(com.finsana.app.api.PuertaDeAnalisis.SIEMPRE_ABIERTA, c.puerta)
        assertTrue(ComplementosDeCuenta.NINGUNO.rutas.isEmpty())
    }

    @Test
    fun `una pregunta con importe sale como 202, se consulta y llega la respuesta con la forma acordada`() {
        val repo = RepositorioFalso(posicion)
        val t = TransporteFalso(propuestaOk)
        val api = api(complemento(t, repo))
        val creada = crear(api, "¿Puedo gastar 5,000 dentro de 2 meses?")
        assertEquals(202, creada.estado)
        assertEquals(setOf("tarea"), mapa(creada).keys)
        val lista = esperarLista(api, mapa(creada)["tarea"] as String)
        assertEquals(200, lista.estado)
        val cuerpo = mapa(lista)
        assertEquals(setOf("estado", "modo", "aviso", "respuesta", "consultasRestantes", "fallosRestantes", "entendido"), cuerpo.keys)
        assertEquals("LISTA", cuerpo["estado"])
        assertEquals("MODELO", cuerpo["modo"])
        assertNull(cuerpo["aviso"])
        assertEquals(19, cuerpo["consultasRestantes"])
        assertEquals(5, cuerpo["fallosRestantes"])
        val respuesta = cuerpo["respuesta"] as Map<*, *>
        assertEquals(setOf("lineas", "supuestos", "descargo"), respuesta.keys)
        assertTrue((respuesta["lineas"] as List<*>).isNotEmpty())
        // El cuerpo es JSON serializable por el puente real.
        assertTrue(Json.escribir(cuerpo).contains("\"estado\":\"LISTA\""))
    }

    @Test
    fun `la peticion al proxy lleva el token y solo el marcador, y la red y la base corren en hilos distintos`() {
        val repo = RepositorioFalso(posicion)
        val t = TransporteFalso(propuestaOk)
        val api = api(complemento(t, repo))
        val tarea = mapa(crear(api, "¿Puedo gastar 5,000 dentro de 2 meses?"))["tarea"] as String
        esperarLista(api, tarea)
        val enviada = t.solicitudes.single()
        assertEquals("Bearer TOKEN_FICTICIO", enviada.cabeceras["Authorization"])
        val pregunta = (Json.leer(enviada.cuerpo!!) as Map<*, *>)["pregunta"] as String
        assertEquals("¿Puedo gastar {IMPORTE_1} dentro de 2 meses?", pregunta)
        val hiloDeDatos = Thread.currentThread().name
        assertEquals(listOf("finsana-asistente-red"), t.hilos)
        assertEquals("completar (la base) corre en el hilo que consulta, no en la red", listOf(hiloDeDatos), repo.hilos.distinct())
    }

    @Test
    fun `un mensaje que no se puede enviar se responde ya con 200 y no sale a la red`() {
        val t = TransporteFalso(propuestaOk)
        val api = api(complemento(t, RepositorioFalso(posicion)))
        val r = crear(api, "Quiero gastar cinco mil pesos")
        assertEquals(200, r.estado)
        assertEquals("LISTA", mapa(r)["estado"])
        assertEquals("LOCAL", mapa(r)["modo"])
        assertEquals("MENSAJE_RECHAZADO", mapa(r)["aviso"])
        assertTrue(t.solicitudes.isEmpty())
    }

    @Test
    fun `una consulta mientras hay otra en la red es 409 y despues de terminar se acepta otra`() {
        val latch = CountDownLatch(1)
        val t = TransporteFalso(propuestaOk, retener = latch)
        val api = api(complemento(t, RepositorioFalso(posicion)))
        val primera = mapa(crear(api, "¿Qué mes es dentro de 3 meses?"))["tarea"] as String
        assertTrue(t.llego.await(5, TimeUnit.SECONDS))
        val segunda = crear(api, "¿Qué mes es dentro de 4 meses?")
        assertEquals(409, segunda.estado)
        assertEquals("ASISTENTE_OCUPADO", mapa(segunda)["codigo"])
        assertEquals("sigue pendiente", "PENDIENTE", mapa(api.manejar(s("GET", "/asistente/mensajes/$primera")))["estado"])
        latch.countDown()
        esperarLista(api, primera)
        assertEquals(202, crear(api, "¿Qué mes es dentro de 5 meses?").estado)
    }

    @Test
    fun `los cuerpos mal formados dan 400 y no crean tarea`() {
        val t = TransporteFalso(propuestaOk)
        val api = api(complemento(t, RepositorioFalso(posicion)))
        for (cuerpo in listOf<Map<String, Any?>?>(null, emptyMap(), mapOf("texto" to 1), mapOf("texto" to null), mapOf("texto" to "x", "extra" to 1), mapOf("otra" to "x"))) {
            val r = api.manejar(s("POST", "/asistente/mensajes", cuerpo))
            assertEquals("$cuerpo", 400, r.estado)
            assertEquals("CUERPO_INVALIDO", mapa(r)["codigo"])
        }
        assertTrue(t.solicitudes.isEmpty())
    }

    @Test
    fun `una tarea inexistente es 404 y los metodos o rutas no permitidos se deniegan`() {
        val api = api(complemento(TransporteFalso(propuestaOk), RepositorioFalso(posicion)))
        val r = api.manejar(s("GET", "/asistente/mensajes/inventada"))
        assertEquals(404, r.estado)
        assertEquals("TAREA_NO_ENCONTRADA", mapa(r)["codigo"])
        for ((m, ruta) in listOf("PUT" to "/asistente/mensajes", "DELETE" to "/asistente/mensajes/x", "GET" to "/asistente/mensajes", "POST" to "/asistente/mensajes/x", "POST" to "/asistente/menu", "GET" to "/asistente/guiado")) {
            assertEquals("$m $ruta", 401, api.manejar(s(m, ruta)).estado)
        }
    }

    // ---- descarte por cuenta cerrada y por generación ----------------------------------------------------------------------------

    @Test
    fun `si la cuenta se cierra mientras la red responde, la respuesta se descarta y no se toca la base`() {
        val latch = CountDownLatch(1)
        val repo = RepositorioFalso(posicion)
        val t = TransporteFalso(propuestaOk, retener = latch)
        val c = complemento(t, repo)
        val api = api(c)
        val tarea = mapa(crear(api, "¿Puedo gastar 5,000 dentro de 2 meses?"))["tarea"] as String
        assertTrue(t.llego.await(5, TimeUnit.SECONDS))
        c.cerrar() // se cierra la cuenta con la consulta en la red
        latch.countDown()
        Thread.sleep(100) // margen para que el hilo de red termine (o sea interrumpido)
        assertEquals(404, api.manejar(s("GET", "/asistente/mensajes/$tarea")).estado)
        assertTrue("completar no debía ejecutarse: la base no se tocó", repo.hilos.isEmpty())
    }

    @Test
    fun `si la sesion cambia de generacion mientras la red responde, la respuesta se descarta`() {
        val latch = CountDownLatch(1)
        val repo = RepositorioFalso(posicion)
        val t = TransporteFalso(propuestaOk, retener = latch)
        var generacion = 1L
        val api = api(complemento(t, repo) { generacion })
        val tarea = mapa(crear(api, "¿Puedo gastar 5,000 dentro de 2 meses?"))["tarea"] as String
        assertTrue(t.llego.await(5, TimeUnit.SECONDS))
        generacion = 2L
        latch.countDown()
        Thread.sleep(100)
        assertEquals(404, api.manejar(s("GET", "/asistente/mensajes/$tarea")).estado)
        assertTrue(repo.hilos.isEmpty())
    }

    @Test
    fun `tras cerrar la cuenta una consulta nueva no sale a la red`() {
        val t = TransporteFalso(propuestaOk)
        val c = complemento(t, RepositorioFalso(posicion))
        val api = api(c)
        c.cerrar()
        val r = crear(api, "¿Qué mes es dentro de 3 meses?")
        assertEquals(200, r.estado)
        assertEquals("SERVICIO_NO_DISPONIBLE", mapa(r)["aviso"])
        assertTrue(t.solicitudes.isEmpty())
    }

    // ---- privacidad sobre el flujo completo por las rutas ---------------------------------------------------------------------------

    @Test
    fun `ningun cuerpo enviado al proxy lleva un importe real en 30 preguntas por las rutas`() {
        val repo = RepositorioFalso(posicion)
        val t = TransporteFalso(propuestaOk)
        val api = api(complemento(t, repo))
        val formatos = listOf("5000", "5,000", "\$5000", "\$5,000", "5k")
        val plantillas = listOf(
            "¿Puedo gastar %s dentro de 2 meses?", "Quiero gastar %s este mes, ¿qué pasa?", "¿Qué pasa si gasto %s en marzo de 2027?",
            "Si gasto %s dentro de 6 meses, ¿cómo quedo?", "¿Me alcanza para %s dentro de 3 meses?", "Simula un gasto de %s para diciembre de 2026",
        )
        var n = 0
        for (formato in formatos) for (plantilla in plantillas) {
            val tarea = mapa(crear(api, plantilla.format(formato)))["tarea"] as String
            assertEquals(200, esperarLista(api, tarea).estado)
            n++
        }
        assertEquals(30, n)
        assertEquals(30, t.solicitudes.size)
        for (sol in t.solicitudes) {
            val cuerpo = sol.cuerpo!!
            assertTrue(cuerpo, cuerpo.contains("{IMPORTE_1}"))
            assertFalse(cuerpo, cuerpo.contains("5000") || cuerpo.contains("5,000") || cuerpo.contains('$') || cuerpo.contains("5k"))
        }
        assertNotEquals(0, repo.hilos.size)
    }
}
