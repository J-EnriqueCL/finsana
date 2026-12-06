package com.finsana.app.asistente

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.app.json.Json
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import com.finsana.finanzas.domain.AsistenteGuiado
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import com.finsana.finanzas.domain.FuenteDeHistorial
import com.finsana.finanzas.domain.HerramientasDeLectura
import com.finsana.finanzas.domain.HistorialParaProyeccion
import com.finsana.finanzas.domain.MesDeHistorial
import com.finsana.finanzas.domain.PlantillasDeRespuesta
import com.finsana.finanzas.domain.PosicionActual
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import com.finsana.finanzas.domain.ResolutorDeFechas
import com.finsana.finanzas.domain.SimuladorDeGasto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Bloque 4.5a: el modo guiado (`GET /asistente/menu` y `POST /asistente/guiado`) a través del router REAL con el control restrictivo de `prueba`.
 * Comprueba que NUNCA usa la red ni las tareas, que solo lee, que una entrada sin la forma exacta es 400 sin cambiar nada, y los resultados que sí son 200.
 */
class GuiadoDelAsistenteTest {

    private val reloj = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC) // hoy = noviembre de 2026
    private val posicion = PosicionPatrimonial(
        BigDecimal("100000"), BigDecimal("40000"), BigDecimal("20000"), BigDecimal("30000"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
    )

    /** Repositorio de SOLO LECTURA (la interfaz no tiene escritura) que cuenta las lecturas y el hilo. */
    private class RepositorioFalso(private val posicion: PosicionPatrimonial, private val conDatos: Boolean = true) : PosicionPatrimonialRepositorio {
        val hilos: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun actual(usuarioId: Long): PosicionActual {
            hilos += Thread.currentThread().name
            return PosicionActual(posicion, if (conDatos) Instant.parse("2026-11-01T00:00:00Z") else null)
        }
    }

    /** Un transporte que HACE FALLAR la prueba si alguien lo usa: el modo guiado no puede tocar la red. */
    private class TransporteProhibido : TransporteHttp {
        val llamadas: MutableList<SolicitudHttp> = Collections.synchronizedList(mutableListOf())
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
            llamadas += solicitud
            throw IOException("el modo guiado no debe usar la red")
        }
    }

    /** Cuenta los trabajos que se le encargan al hilo de red (debe ser 0). */
    private class RedesContadas(private val real: ExecutorService = Executors.newSingleThreadExecutor()) : ExecutorService by real {
        @Volatile var trabajos = 0
        override fun execute(command: Runnable) {
            trabajos++
            real.execute(command)
        }
    }

    private class Entorno(val repo: RepositorioFalso, val transporte: TransporteProhibido, val redes: RedesContadas, val api: ApiLocal, val complemento: ComplementosAsistente)

    private val abiertos = mutableListOf<ComplementosAsistente>()

    @After
    fun cerrar() {
        abiertos.forEach { it.cerrar() }
    }

    /** Historial en memoria: [meses] meses cerrados iguales antes de noviembre de 2026 (ingresos 10000, vivienda 6000), con la posición de la prueba. */
    private class HistorialFalso(private val posicion: PosicionPatrimonial, private val meses: Int) : FuenteDeHistorial {
        val pedidos: MutableList<YearMonth> = Collections.synchronizedList(mutableListOf())
        override fun leer(mesActual: YearMonth): HistorialParaProyeccion {
            pedidos += mesActual
            fun mes(m: YearMonth) = MesDeHistorial(m, BigDecimal("10000"), mapOf(CategoriaMovimiento.VIVIENDA to BigDecimal("6000")), BigDecimal.ZERO)
            return HistorialParaProyeccion(
                posicion, LocalDate.of(2026, 11, 1), (meses downTo 1).map { mes(mesActual.minusMonths(it.toLong())) },
                if (meses < 3) listOf(mesActual.minusMonths(meses + 1L)) else emptyList(),
                MesDeHistorial(mesActual, BigDecimal.ZERO, emptyMap(), BigDecimal.ZERO),
            )
        }
    }

    private fun entorno(conDatos: Boolean = true, historial: FuenteDeHistorial = HistorialFalso(posicion, 3)): Entorno {
        val repo = RepositorioFalso(posicion, conDatos)
        val transporte = TransporteProhibido()
        val redes = RedesContadas()
        val c = ComplementosAsistente.crear(
            transporte = transporte, urlBase = "https://proyecto-ficticio.supabase.co", claveApi = "sb_publishable_CLAVE_FICTICIA_DE_PRUEBA",
            token = { "TOKEN_FICTICIO" }, renovarSesion = { false }, posicion = repo, historial = historial, reloj = reloj, generacion = { 1L }, redes = redes,
        ).also { abiertos += it }
        return Entorno(repo, transporte, redes, ApiLocal(c.rutas, ControlRestrictivoPrueba.control), c)
    }

    /** El asistente con las mismas piezas reales, para comparar el texto que sale por la ruta. */
    private fun esperado(conDatos: Boolean = true, meses: Int = 3) = AsistenteGuiado(
        HerramientasDeLectura(
            ResolutorDeFechas(reloj, ComplementosAsistente.ZONA_DE_NEGOCIO), SimuladorDeGasto(), HistorialFalso(posicion, meses),
            FuentePosicionDeCuenta(RepositorioFalso(posicion, conDatos)),
        ),
        PlantillasDeRespuesta(),
    )

    private fun s(metodo: String, ruta: String, cuerpo: Map<String, Any?>? = null, consulta: Map<String, String> = emptyMap()) = Solicitud("n1", metodo, ruta, consulta, cuerpo)

    @Suppress("UNCHECKED_CAST")
    private fun mapa(r: Respuesta) = r.cuerpo as Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    private fun lineasDe(r: Respuesta) = ((mapa(r)["respuesta"] as Map<String, Any?>)["lineas"] as List<String>)

    private fun guiado(e: Entorno, cuerpo: Map<String, Any?>?) = e.api.manejar(s("POST", "/asistente/guiado", cuerpo))

    private fun simular(importe: Any?, fecha: Any?) = mapOf("opcion" to "SIMULAR_GASTO", "importe" to importe, "fecha" to fecha)
    private fun resolver(fecha: Any?) = mapOf("opcion" to "RESOLVER_FECHA", "fecha" to fecha)
    private fun meses(n: Int) = mapOf("meses" to BigDecimal(n))
    private fun calendario(anio: Int, mes: Int) = mapOf("anio" to BigDecimal(anio), "mes" to BigDecimal(mes))

    // ---- el menú -------------------------------------------------------------------------------------------------------------------

    @Test
    fun `el menu lista las tres opciones del asistente guiado`() {
        val e = entorno()
        val r = e.api.manejar(s("GET", "/asistente/menu"))
        assertEquals(200, r.estado)
        assertEquals(
            mapOf("opciones" to listOf(mapOf("codigo" to "SIMULAR_GASTO", "titulo" to "Simular un gasto"), mapOf("codigo" to "RESOLVER_FECHA", "titulo" to "Resolver una fecha"), mapOf("codigo" to "VIABILIDAD_GASTO", "titulo" to "¿Cabe un gasto?"))),
            mapa(r),
        )
        assertTrue(Json.escribir(mapa(r)).contains("SIMULAR_GASTO"))
    }

    @Test
    fun `el menu no admite parametros de consulta`() {
        val e = entorno()
        val r = e.api.manejar(s("GET", "/asistente/menu", consulta = mapOf("x" to "1")))
        assertEquals(400, r.estado)
        assertEquals("PARAMETRO_INVALIDO", mapa(r)["codigo"])
    }

    // ---- las dos herramientas ---------------------------------------------------------------------------------------------------------------

    @Test
    fun `simular un gasto responde 200 con la forma del chat y el mismo texto que el nucleo`() {
        val e = entorno()
        val r = guiado(e, simular("5000.00", meses(4)))
        assertEquals(200, r.estado)
        assertEquals(setOf("estado", "modo", "aviso", "respuesta", "consultasRestantes", "fallosRestantes"), mapa(r).keys)
        assertEquals("LISTA", mapa(r)["estado"])
        assertEquals("LOCAL", mapa(r)["modo"])
        assertNull(mapa(r)["aviso"])
        assertNull(mapa(r)["consultasRestantes"])
        assertNull(mapa(r)["fallosRestantes"])
        assertEquals(esperado().simularGasto(BigDecimal("5000.00"), EnMeses(4)).lineas, lineasDe(r))
    }

    @Test
    fun `simular con un mes de calendario y resolver una fecha dan el texto del nucleo`() {
        val e = entorno()
        assertEquals(esperado().simularGasto(BigDecimal("5000"), MesCalendario(2027, 3)).lineas, lineasDe(guiado(e, simular("5000", calendario(2027, 3)))))
        assertEquals(esperado().resolverFecha(EnMeses(3)).lineas, lineasDe(guiado(e, resolver(meses(3)))))
        assertEquals(esperado().resolverFecha(MesCalendario(2027, 3)).lineas, lineasDe(guiado(e, resolver(calendario(2027, 3)))))
    }

    @Test
    fun `lo que el asistente no puede resolver es un 200 con su texto y no un error`() {
        val e = entorno()
        val pasado = guiado(e, simular("100.00", calendario(2026, 10))) // octubre de 2026 ya pasó
        val lejano = guiado(e, resolver(meses(25))) // más allá del horizonte de 24 meses
        for (r in listOf(pasado, lejano)) {
            assertEquals(200, r.estado)
            assertNull(mapa(r)["aviso"])
        }
        assertEquals(esperado().simularGasto(BigDecimal("100.00"), MesCalendario(2026, 10)).lineas, lineasDe(pasado))
        assertEquals(esperado().resolverFecha(EnMeses(25)).lineas, lineasDe(lejano))
        val sinSaldos = entorno(conDatos = false)
        val r = guiado(sinSaldos, simular("100.00", meses(2)))
        assertEquals(200, r.estado)
        assertEquals(esperado(conDatos = false).simularGasto(BigDecimal("100.00"), EnMeses(2)).lineas, lineasDe(r))
    }

    @Test
    fun `los limites validos se aceptan`() {
        val e = entorno()
        for (importe in listOf("0.01", "5000", "5000.5", "999999999999.99")) assertEquals(importe, 200, guiado(e, simular(importe, meses(0))).estado)
        for (n in listOf(0, 9999)) assertEquals("meses $n", 200, guiado(e, resolver(meses(n))).estado)
        for ((a, m) in listOf(1 to 1, 9999 to 12, 2027 to 3)) assertEquals("$a-$m", 200, guiado(e, resolver(calendario(a, m))).estado)
    }

    // ---- viabilidad de un gasto --------------------------------------------------------------------------------------------------------------------------

    private fun viabilidad(fecha: Any?, importe: String? = null) =
        mapOf<String, Any?>("opcion" to "VIABILIDAD_GASTO", "fecha" to fecha) + (importe?.let { mapOf("importe" to it) } ?: emptyMap())

    @Test
    fun `sin costo informa lo disponible y pide el costo con el mes ya resuelto`() {
        val e = entorno()
        val r = guiado(e, viabilidad(meses(1)))
        assertEquals(200, r.estado)
        assertEquals(setOf("estado", "modo", "aviso", "respuesta", "consultasRestantes", "fallosRestantes", "pideCosto"), mapa(r).keys)
        assertEquals(mapOf("anio" to 2026, "mes" to 12), mapa(r)["pideCosto"])
        assertEquals(esperado().viabilidadDeGasto(null, EnMeses(1)).lineas, lineasDe(r))
        assertTrue(e.transporte.llamadas.isEmpty())
        assertEquals(0, e.redes.trabajos)
    }

    @Test
    fun `con costo da el veredicto con el texto del nucleo y ya no pide nada`() {
        val e = entorno()
        val r = guiado(e, viabilidad(calendario(2026, 12), "5000.00"))
        assertEquals(200, r.estado)
        assertFalse("pideCosto" in mapa(r).keys)
        assertEquals(esperado().viabilidadDeGasto(BigDecimal("5000.00"), MesCalendario(2026, 12)).lineas, lineasDe(r))
        assertTrue(lineasDe(r)[0].startsWith("Con tus datos, este gasto"))
    }

    @Test
    fun `con menos de tres meses cerrados no hay veredicto ni se pide el costo`() {
        val e = entorno(historial = HistorialFalso(posicion, 2))
        for (cuerpo in listOf(viabilidad(meses(1)), viabilidad(meses(1), "10.00"))) {
            val r = guiado(e, cuerpo)
            assertEquals(200, r.estado)
            assertFalse("pideCosto" in mapa(r).keys)
            assertEquals(esperado(meses = 2).viabilidadDeGasto(null, EnMeses(1)).lineas, lineasDe(r))
            assertTrue(lineasDe(r)[0].startsWith("Todavía no puedo proyectar"))
        }
    }

    @Test
    fun `el costo mal escrito o una fecha mal formada son 400 y no leen el historial`() {
        val h = HistorialFalso(posicion, 3)
        val e = entorno(historial = h)
        val malos = listOf(
            viabilidad(meses(1), "0"), viabilidad(meses(1), "-5"), viabilidad(meses(1), "5,000"), viabilidad(meses(1), ""),
            viabilidad(meses(1)) + mapOf("importe" to null), viabilidad(meses(1)) + mapOf("importe" to BigDecimal(5)),
            viabilidad(meses(1)) + mapOf("destino" to "x"), viabilidad(null),
        )
        for (cuerpo in malos) assertEquals(cuerpo.toString(), 400, guiado(e, cuerpo).estado)
        assertTrue(h.pedidos.isEmpty())
        assertEquals(200, guiado(e, viabilidad(meses(25))).estado) // fuera de horizonte: texto del resolutor, sin leer
        assertTrue(h.pedidos.isEmpty())
    }

    // ---- (a) nunca usa la red ni las tareas, y solo lee -------------------------------------------------------------------------------------------

    @Test
    fun `el modo guiado nunca usa la red ni las tareas y solo lee en el hilo de datos`() {
        val e = entorno()
        e.api.manejar(s("GET", "/asistente/menu"))
        guiado(e, simular("5000.00", meses(4)))
        guiado(e, simular("5000.00", calendario(2027, 3)))
        guiado(e, resolver(meses(3)))
        guiado(e, resolver(calendario(2027, 3)))
        assertTrue("el transporte no debe usarse", e.transporte.llamadas.isEmpty())
        assertEquals("no se encargo nada al hilo de red", 0, e.redes.trabajos)
        assertEquals("no hay tareas", 404, e.api.manejar(s("GET", "/asistente/mensajes/cualquiera")).estado)
        // Solo las 2 simulaciones leen la base (resolver una fecha y el menu no la leen), y solo en el hilo que llama (el de datos).
        assertEquals(2, e.repo.hilos.size)
        assertEquals(listOf(Thread.currentThread().name), e.repo.hilos.distinct())
    }

    @Test
    fun `funciona aunque la red este caida porque ni la intenta`() {
        val e = entorno()
        val r = guiado(e, resolver(meses(1)))
        assertEquals(200, r.estado)
        assertTrue(e.transporte.llamadas.isEmpty())
    }

    @Test
    fun `dos llamadas iguales dan lo mismo y cada una lee otra vez, sin guardar nada`() {
        val e = entorno()
        val a = guiado(e, simular("5000.00", meses(4)))
        val b = guiado(e, simular("5000.00", meses(4)))
        assertEquals(mapa(a), mapa(b))
        assertEquals("cada simulacion leyo la posicion de nuevo", 2, e.repo.hilos.size)
    }

    @Test
    fun `el codigo del modo guiado no usa red, hilos, tareas ni almacenamiento`() {
        val fuente = File("src/prueba/kotlin/com/finsana/app/asistente/GuiadoDelAsistente.kt")
        assertTrue("falta el archivo: ${fuente.path}", fuente.isFile)
        val sinComentarios = fuente.readText().replace(Regex("/\\*[\\s\\S]*?\\*/"), "").lines().joinToString("\n") { it.substringBefore("//") }
        assertTrue(sinComentarios.length > 500)
        val prohibidos = listOf(
            "TransporteHttp", "ClienteDelProxy", "TareasDelAsistente", "Executor", "Thread", "HttpURLConnection", "URL(", "SharedPreferences", "openFileOutput",
            "FileOutputStream", "FileWriter", "writeText", "execSQL", "insert(", "Almacen", "Context",
        )
        for (p in prohibidos) assertFalse("GuiadoDelAsistente.kt usa «$p»", sinComentarios.contains(p))
    }

    // ---- (c) entradas inválidas: 400 y nada cambia --------------------------------------------------------------------------------------------------

    private val entradasInvalidas: List<Pair<String, Map<String, Any?>?>> = listOf(
        "sin cuerpo" to null,
        "cuerpo vacio" to emptyMap<String, Any?>(),
        "clave de mas" to (resolver(meses(1)) + mapOf("extra" to BigDecimal.ONE)),
        "usuarioId" to (resolver(meses(1)) + mapOf("usuarioId" to "1")),
        "sin opcion" to mapOf("fecha" to meses(1)),
        "opcion nula" to mapOf("opcion" to null, "fecha" to meses(1)),
        "opcion numerica" to mapOf("opcion" to BigDecimal.ONE, "fecha" to meses(1)),
        "opcion desconocida" to mapOf("opcion" to "OTRA", "fecha" to meses(1)),
        "opcion en minusculas" to mapOf("opcion" to "simular_gasto", "importe" to "5.00", "fecha" to meses(1)),
        "simular sin importe" to mapOf("opcion" to "SIMULAR_GASTO", "fecha" to meses(1)),
        "simular con importe nulo" to simular(null, meses(1)),
        "resolver con importe" to (resolver(meses(1)) + mapOf("importe" to "5.00")),
        "importe numerico" to simular(BigDecimal("5000"), meses(1)),
        "importe negativo" to simular("-5.00", meses(1)),
        "importe cero" to simular("0", meses(1)),
        "importe cero con decimales" to simular("0.00", meses(1)),
        "importe con signo mas" to simular("+5", meses(1)),
        "importe con coma" to simular("5,000", meses(1)),
        "importe con k" to simular("5k", meses(1)),
        "importe con espacio" to simular(" 5", meses(1)),
        "importe con 3 decimales" to simular("5.123", meses(1)),
        "importe con exponente" to simular("1e3", meses(1)),
        "importe vacio" to simular("", meses(1)),
        "importe con 13 enteros" to simular("1".repeat(13), meses(1)),
        "importe con punto final" to simular("5.", meses(1)),
        "sin fecha" to mapOf("opcion" to "RESOLVER_FECHA"),
        "fecha nula" to resolver(null),
        "fecha en texto" to resolver("2027-03"),
        "fecha vacia" to resolver(emptyMap<String, Any?>()),
        "meses negativos" to resolver(mapOf("meses" to BigDecimal(-1))),
        "meses en texto" to resolver(mapOf("meses" to "3")),
        "meses decimales" to resolver(mapOf("meses" to BigDecimal("1.5"))),
        "meses con exponente" to resolver(mapOf("meses" to BigDecimal("1E+1"))),
        "meses de mas" to resolver(mapOf("meses" to BigDecimal(10000))),
        "meses nulos" to resolver(mapOf("meses" to null)),
        "solo anio" to resolver(mapOf("anio" to BigDecimal(2027))),
        "solo mes" to resolver(mapOf("mes" to BigDecimal(3))),
        "mes 13" to resolver(calendario(2027, 13)),
        "mes 0" to resolver(calendario(2027, 0)),
        "mes negativo" to resolver(calendario(2027, -1)),
        "anio 0" to resolver(calendario(0, 3)),
        "anio 10000" to resolver(calendario(10000, 3)),
        "mes en texto" to resolver(mapOf("anio" to BigDecimal(2027), "mes" to "3")),
        "mes decimal" to resolver(mapOf("anio" to BigDecimal(2027), "mes" to BigDecimal("3.5"))),
        "las dos formas de fecha" to resolver(mapOf("meses" to BigDecimal(1), "anio" to BigDecimal(2027), "mes" to BigDecimal(3))),
        "clave de mas en la fecha" to resolver(mapOf("meses" to BigDecimal(1), "extra" to BigDecimal(1))),
        "simular con fecha imposible" to simular("5.00", calendario(2027, 13)),
    )

    @Test
    fun `cada entrada invalida da 400 CUERPO_INVALIDO y no cambia ningun estado`() {
        assertTrue("faltan casos", entradasInvalidas.size >= 40)
        for ((nombre, cuerpo) in entradasInvalidas) {
            val e = entorno()
            val r = guiado(e, cuerpo)
            assertEquals(nombre, 400, r.estado)
            assertEquals(nombre, "CUERPO_INVALIDO", mapa(r)["codigo"])
            assertTrue("$nombre no debe llegar a las herramientas (no lee la base)", e.repo.hilos.isEmpty())
            assertTrue("$nombre no debe tocar la red", e.transporte.llamadas.isEmpty())
            assertEquals("$nombre no debe encargar trabajo a la red", 0, e.redes.trabajos)
            assertEquals("$nombre no debe crear tareas", 404, e.api.manejar(s("GET", "/asistente/mensajes/x")).estado)
        }
    }

    @Test
    fun `una entrada invalida en medio de las validas no altera las siguientes`() {
        val e = entorno()
        val antes = mapa(guiado(e, simular("5000.00", meses(4))))
        assertEquals(400, guiado(e, simular("-5.00", meses(4))).estado)
        assertEquals(400, guiado(e, resolver(calendario(2027, 13))).estado)
        assertEquals(antes, mapa(guiado(e, simular("5000.00", meses(4)))))
        assertEquals("solo las 2 validas leyeron la base", 2, e.repo.hilos.size)
    }

    // ---- métodos y rutas vecinas ---------------------------------------------------------------------------------------------------------------------

    @Test
    fun `solo se permiten GET al menu y POST al modo guiado`() {
        val e = entorno()
        for ((m, ruta) in listOf("POST" to "/asistente/menu", "GET" to "/asistente/guiado", "PUT" to "/asistente/guiado", "DELETE" to "/asistente/menu", "GET" to "/asistente/guiado/x")) {
            assertEquals("$m $ruta", 401, e.api.manejar(s(m, ruta)).estado)
        }
    }
}
