package com.finsana.app.cuentas

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * PRUEBAS SIMULADAS (sin SQLite ni sistema de archivos real): el orden de la apertura segura, la reserva exclusiva y su autorización local, la
 * reevaluación ante EEXIST, los restos heredados y los cortes simulados. La conducta real (SQLite y `O_EXCL` reales) se prueba en el emulador.
 */
class AperturaSeguraTest {

    private val a = CuentaId.de("aaaaaaaa-0000-4000-8000-00000000000a")
    private val b = CuentaId.de("bbbbbbbb-0000-4000-8000-00000000000b")
    private val dir = File("/bases")

    /** Muerte simulada del proceso. Error: ningún catch de Exception la absorbe, como una muerte real. */
    private class Muerte : Error("proceso muerto (simulado)")

    private inner class ArchivosFalsos : SistemaDeArchivos {
        val contenido = LinkedHashMap<String, ByteArray>()
        val operaciones = ArrayList<String>()
        @Volatile var intentosDeReserva = 0
        var antesDeReservar: (() -> Unit)? = null
        var despuesDeReservar: (() -> Unit)? = null

        fun marca(op: String) { synchronized(operaciones) { operaciones += op } }

        override fun asegurarDirectorio(directorio: File) { marca("dir") }
        override fun listar(directorio: File): List<String> = synchronized(contenido) { contenido.keys.toList() }
        override fun reservarExclusivo(archivo: File) {
            intentosDeReserva++
            antesDeReservar?.invoke()
            synchronized(contenido) {
                if (contenido.containsKey(archivo.name)) throw NombreYaExiste()
                contenido[archivo.name] = ByteArray(0)
            }
            marca("reservar")
            despuesDeReservar?.invoke()
        }
        override fun sincronizar(ruta: File) { marca("sync") }

        fun foto(): Map<String, List<Byte>> = synchronized(contenido) { contenido.mapValues { it.value.toList() } }
        fun escribir(nombre: String, texto: String) { synchronized(contenido) { contenido[nombre] = texto.toByteArray() } }
    }

    private inner class BaseFalsa(private val archivos: ArchivosFalsos) : BaseDeCuenta {
        @Volatile var abiertas = 0
        @Volatile var inicializaciones = 0
        @Volatile var validaciones = 0
        var auxiliarTrasInicializar: String? = null
        var retrasoAlInicializar: (() -> Unit)? = null
        var despuesDeInicializar: (() -> Unit)? = null
        var autorizacionRecibida: AutorizacionDeInicializacion? = null
        var conexionesFantasma = 0
        override fun conexionesAbiertas() = abiertas + conexionesFantasma

        override fun inicializarMarca(archivo: File, id: CuentaId, autorizacion: AutorizacionDeInicializacion) {
            autorizacion.consumir(archivo, id)
            autorizacionRecibida = autorizacion
            abiertas++
            try {
                retrasoAlInicializar?.invoke()
                inicializaciones++
                archivos.escribir(archivo.name, "MARCA:${id.huella}")
                archivos.marca("inicializar")
                auxiliarTrasInicializar?.let { archivos.escribir(archivo.name + it, "x") }
            } finally { abiertas-- }
            despuesDeInicializar?.invoke()
        }

        override fun validarSoloLectura(archivo: File, id: CuentaId) {
            abiertas++
            try {
                validaciones++
                archivos.marca("validar")
                val bytes = synchronized(archivos.contenido) { archivos.contenido[archivo.name] } ?: throw AperturaRechazada(MotivoRechazo.CORRUPTA)
                val texto = String(bytes)
                if (texto == "CORRUPTO") throw AperturaRechazada(MotivoRechazo.CORRUPTA)
                if (!texto.startsWith("MARCA:")) throw AperturaRechazada(MotivoRechazo.SIN_MARCA)
                if (texto != "MARCA:${id.huella}") throw AperturaRechazada(MotivoRechazo.MARCA_DISTINTA)
            } finally { abiertas-- }
        }
    }

    private fun apertura(id: CuentaId, archivos: ArchivosFalsos, base: BaseDeCuenta) = AperturaSegura(dir, id, archivos, base)

    private fun motivo(bloque: () -> Unit): MotivoRechazo {
        try { bloque() } catch (e: AperturaRechazada) { return e.motivo }
        fail("debía rechazar")
        throw IllegalStateException()
    }

    // ------------------------------------------------------------------------------------------------ restos heredados

    @Test
    fun `cualquier resto heredado se rechaza y no se toca nada`() {
        val nombre = a.nombreDeBase()
        val casos = mapOf(
            "solo .nueva vacio" to mapOf("$nombre.nueva" to ByteArray(0)),
            "solo .nueva con contenido" to mapOf("$nombre.nueva" to "datos".toByteArray()),
            "solo .nueva-journal sin principal" to mapOf("$nombre.nueva-journal" to ByteArray(3)),
            "solo .nueva-wal sin principal" to mapOf("$nombre.nueva-wal" to ByteArray(3)),
            "solo .nueva-shm sin principal" to mapOf("$nombre.nueva-shm" to ByteArray(3)),
            "solo -journal del definitivo sin principal" to mapOf("$nombre-journal" to ByteArray(3)),
            "solo -wal del definitivo sin principal" to mapOf("$nombre-wal" to ByteArray(3)),
            "solo -shm del definitivo sin principal" to mapOf("$nombre-shm" to ByteArray(3)),
            ".nueva junto al definitivo" to mapOf("$nombre.nueva" to "MARCA:${a.huella}".toByteArray(), nombre to "MARCA:${a.huella}".toByteArray()),
        )
        for ((descripcion, iniciales) in casos) {
            val archivos = ArchivosFalsos().also { it.contenido.putAll(iniciales) }
            val base = BaseFalsa(archivos)
            val antes = archivos.foto()
            assertEquals(descripcion, MotivoRechazo.INICIALIZACION_INTERRUMPIDA, motivo { apertura(a, archivos, base).asegurar() })
            assertEquals("$descripcion: los archivos quedan idénticos", antes, archivos.foto())
            assertEquals("$descripcion: ni validó ni inicializó", 0, base.validaciones + base.inicializaciones)
            assertEquals("$descripcion: ni siquiera intentó reservar", 0, archivos.intentosDeReserva)
        }
    }

    @Test
    fun `los restos de la cuenta A no bloquean a la cuenta B`() {
        val archivos = ArchivosFalsos().also { it.contenido["${a.nombreDeBase()}.nueva"] = ByteArray(2) }
        apertura(b, archivos, BaseFalsa(archivos)).asegurar()
        assertTrue(archivos.contenido.containsKey(b.nombreDeBase()))
        assertEquals("el resto de A sigue ahí", 2, archivos.contenido.getValue("${a.nombreDeBase()}.nueva").size)
    }

    // ------------------------------------------------------------------------------------------------ destino preexistente: nunca se inicializa

    @Test
    fun `un destino preexistente vacio, ajeno o corrupto se rechaza sin reservar ni inicializar`() {
        val casos = mapOf(
            "vacío" to ("" to MotivoRechazo.SIN_MARCA),
            "ajeno sin marca" to ("OTRA COSA" to MotivoRechazo.SIN_MARCA),
            "marca de otra cuenta" to ("MARCA:${b.huella}" to MotivoRechazo.MARCA_DISTINTA),
            "corrupto" to ("CORRUPTO" to MotivoRechazo.CORRUPTA),
        )
        for ((descripcion, esperado) in casos) {
            val archivos = ArchivosFalsos().also { it.escribir(a.nombreDeBase(), esperado.first) }
            val base = BaseFalsa(archivos)
            val antes = archivos.foto()
            assertEquals(descripcion, esperado.second, motivo { apertura(a, archivos, base).asegurar() })
            assertEquals("$descripcion: idéntico", antes, archivos.foto())
            assertEquals("$descripcion: nunca se inicializó", 0, base.inicializaciones)
            assertEquals("$descripcion: nunca se intentó reservar", 0, archivos.intentosDeReserva)
        }
    }

    @Test
    fun `un destino preexistente valido se abre por la ruta normal sin reservar ni inicializar`() {
        val archivos = ArchivosFalsos().also { it.escribir(a.nombreDeBase(), "MARCA:${a.huella}") }
        val base = BaseFalsa(archivos)
        apertura(a, archivos, base).asegurar()
        assertEquals(0, base.inicializaciones)
        assertEquals(0, archivos.intentosDeReserva)
        assertEquals(1, base.validaciones)
    }

    // ------------------------------------------------------------------------------------------------ cuenta nueva

    @Test
    fun `una cuenta nueva se reserva en exclusiva, se inicializa y se valida, en ese orden`() {
        val archivos = ArchivosFalsos()
        val base = BaseFalsa(archivos)
        apertura(a, archivos, base).asegurar()
        assertEquals(listOf("dir", "reservar", "inicializar", "sync", "sync", "validar"), archivos.operaciones)
        assertEquals(setOf(a.nombreDeBase()), archivos.contenido.keys)
        assertEquals("MARCA:${a.huella}", String(archivos.contenido.getValue(a.nombreDeBase())))
        assertEquals(0, base.abiertas)
    }

    @Test
    fun `la autorizacion es de un solo uso y solo vale para su archivo y su cuenta`() {
        val archivos = ArchivosFalsos()
        val base = BaseFalsa(archivos)
        apertura(a, archivos, base).asegurar()
        val token = base.autorizacionRecibida!!
        try { token.consumir(File(dir, a.nombreDeBase()), a); fail("ya estaba usada") } catch (e: IllegalStateException) { /* esperado */ }
        // Una autorización nueva (solo la crea una reserva exitosa) no sirve para otro archivo ni otra cuenta.
        val otra = AutorizacionDeInicializacion.trasReservaExclusiva(File(dir, a.nombreDeBase()), a)
        try { otra.consumir(File(dir, b.nombreDeBase()), a); fail("archivo distinto") } catch (e: IllegalStateException) { /* esperado */ }
        try { otra.consumir(File(dir, a.nombreDeBase()), b); fail("cuenta distinta") } catch (e: IllegalStateException) { /* esperado */ }
        otra.consumir(File(dir, a.nombreDeBase()), a)
    }

    // ------------------------------------------------------------------------------------------------ EEXIST: reevaluación única

    @Test
    fun `si el destino aparece antes de reservar se reevalua una sola vez sin inicializar ni escribir`() {
        val nombre = a.nombreDeBase()
        val casos = listOf(
            Triple("aparece vacío", { f: ArchivosFalsos -> f.escribir(nombre, "") }, MotivoRechazo.SIN_MARCA),
            Triple("aparece ajeno", { f: ArchivosFalsos -> f.escribir(nombre, "AJENO") }, MotivoRechazo.SIN_MARCA),
            Triple("aparece corrupto", { f: ArchivosFalsos -> f.escribir(nombre, "CORRUPTO") }, MotivoRechazo.CORRUPTA),
            Triple("aparece con restos heredados", { f: ArchivosFalsos -> f.escribir(nombre, ""); f.escribir("$nombre.nueva", "x") }, MotivoRechazo.INICIALIZACION_INTERRUMPIDA),
        )
        for ((descripcion, plantar, esperado) in casos) {
            val archivos = ArchivosFalsos()
            val base = BaseFalsa(archivos)
            archivos.antesDeReservar = { plantar(archivos) }
            assertEquals(descripcion, esperado, motivo { apertura(a, archivos, base).asegurar() })
            val plantado = archivos.foto()
            assertEquals("$descripcion: una sola reserva, sin reintentos", 1, archivos.intentosDeReserva)
            assertEquals("$descripcion: nunca inicializó", 0, base.inicializaciones)
            // Lo plantado no se tocó: se vuelve a rechazar y sigue igual.
            val base2 = BaseFalsa(archivos)
            archivos.antesDeReservar = null
            assertTrue(runCatching { apertura(a, archivos, base2).asegurar() }.isFailure)
            assertEquals("$descripcion: idéntico tras reevaluar", plantado, archivos.foto())
            assertEquals(0, base2.inicializaciones)
        }
    }

    @Test
    fun `si el destino aparece valido antes de reservar se continua por la ruta de archivo existente sin inicializar`() {
        val archivos = ArchivosFalsos()
        val base = BaseFalsa(archivos)
        archivos.antesDeReservar = { archivos.escribir(a.nombreDeBase(), "MARCA:${a.huella}") }
        apertura(a, archivos, base).asegurar()
        assertEquals(1, archivos.intentosDeReserva)
        assertEquals(0, base.inicializaciones)
        assertEquals(1, base.validaciones)
    }

    // ------------------------------------------------------------------------------------------------ estado tras inicializar

    @Test
    fun `una conexion abierta tras inicializar impide seguir`() {
        val archivos = ArchivosFalsos()
        val base = BaseFalsa(archivos).also { it.conexionesFantasma = 1 }
        try { apertura(a, archivos, base).asegurar(); fail("debía fallar") } catch (e: IllegalStateException) { /* esperado */ }
        assertEquals("no se validó", 0, base.validaciones)
    }

    @Test
    fun `auxiliares tras inicializar se conservan y se rechaza sin validar`() {
        val archivos = ArchivosFalsos()
        val base = BaseFalsa(archivos).also { it.auxiliarTrasInicializar = "-journal" }
        assertEquals(MotivoRechazo.INICIALIZACION_INTERRUMPIDA, motivo { apertura(a, archivos, base).asegurar() })
        assertTrue(archivos.contenido.containsKey(a.nombreDeBase() + "-journal"))
        assertEquals(0, base.validaciones)
    }

    // ------------------------------------------------------------------------------------------------ muerte simulada

    @Test
    fun `muerte simulada tras reservar deja el archivo vacio y la siguiente apertura lo rechaza como SIN_MARCA`() {
        val archivos = ArchivosFalsos()
        archivos.despuesDeReservar = { throw Muerte() }
        try { apertura(a, archivos, BaseFalsa(archivos)).asegurar(); fail("debía morir") } catch (e: Muerte) { /* esperado */ }
        assertEquals(0, archivos.contenido.getValue(a.nombreDeBase()).size)
        val vacio = archivos.foto()
        archivos.despuesDeReservar = null
        val base = BaseFalsa(archivos)
        assertEquals(MotivoRechazo.SIN_MARCA, motivo { apertura(a, archivos, base).asegurar() })
        assertEquals("se conserva idéntico", vacio, archivos.foto())
        assertEquals("no se adopta ni se marca a posteriori", 0, base.inicializaciones)
    }

    @Test
    fun `muerte simulada tras confirmar la marca permite continuar por la ruta normal`() {
        val archivos = ArchivosFalsos()
        val base = BaseFalsa(archivos).also { it.despuesDeInicializar = { throw Muerte() } }
        try { apertura(a, archivos, base).asegurar(); fail("debía morir") } catch (e: Muerte) { /* esperado */ }
        val base2 = BaseFalsa(archivos)
        apertura(a, archivos, base2).asegurar()
        assertEquals("solo valida: no reserva ni inicializa", 0, base2.inicializaciones)
        assertEquals(1, base2.validaciones)
        assertEquals(1, archivos.intentosDeReserva)
    }

    // ------------------------------------------------------------------------------------------------ concurrencia

    @Test
    fun `dos solicitudes simultaneas inicializan una sola vez y sin sobrescritura`() {
        val archivos = ArchivosFalsos()
        val base = BaseFalsa(archivos).also { it.retrasoAlInicializar = { Thread.sleep(80) } }
        val pool = Executors.newFixedThreadPool(2)
        val listos = CountDownLatch(2)
        val resultados = java.util.concurrent.ConcurrentLinkedQueue<String>()
        repeat(2) {
            pool.execute {
                listos.countDown(); listos.await()
                resultados += try { apertura(a, archivos, base).asegurar(); "OK" } catch (t: Throwable) { t.toString() }
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(listOf("OK", "OK"), resultados.toList())
        assertEquals("una sola inicialización", 1, base.inicializaciones)
        assertEquals("una sola reserva", 1, archivos.intentosDeReserva)
    }

    @Test
    fun `si la primera solicitud muere tras reservar, la segunda rechaza el archivo vacio sin inicializarlo`() {
        val archivos = ArchivosFalsos()
        val primera = AtomicBoolean(true)
        archivos.despuesDeReservar = { if (primera.getAndSet(false)) { Thread.sleep(80); throw Muerte() } }
        val base = BaseFalsa(archivos)
        val pool = Executors.newFixedThreadPool(2)
        val listos = CountDownLatch(2)
        val resultados = java.util.concurrent.ConcurrentLinkedQueue<String>()
        repeat(2) {
            pool.execute {
                listos.countDown(); listos.await()
                resultados += try { apertura(a, archivos, base).asegurar(); "OK" } catch (t: Throwable) { if (t is AperturaRechazada) t.motivo.name else t.javaClass.simpleName }
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(listOf("Muerte", "SIN_MARCA"), resultados.sorted())
        assertEquals(0, base.inicializaciones)
        assertEquals(0, archivos.contenido.getValue(a.nombreDeBase()).size)
    }

    // ------------------------------------------------------------------------------------------------ clasificador y motivos

    @Test
    fun `el clasificador distingue nueva, existente e interrumpida`() {
        fun clase(vararg nombres: String): EstadoArchivos {
            val f = ArchivosFalsos().also { fa -> nombres.forEach { fa.contenido[it] = ByteArray(0) } }
            return EstadoArchivos.clasificar(f, dir, "x.db")
        }
        assertEquals(EstadoArchivos.NUEVA, clase())
        assertEquals(EstadoArchivos.NUEVA, clase("otra.db", "y.db-journal"))
        assertEquals(EstadoArchivos.EXISTENTE, clase("x.db"))
        assertEquals("un -journal o -wal con el definitivo presente lo decide SQLite en solo lectura", EstadoArchivos.EXISTENTE, clase("x.db", "x.db-journal", "x.db-wal"))
        assertEquals(EstadoArchivos.INTERRUMPIDA, clase("x.db.nueva"))
        assertEquals(EstadoArchivos.INTERRUMPIDA, clase("x.db.nueva-wal"))
        assertEquals(EstadoArchivos.INTERRUMPIDA, clase("x.db-shm"))
        assertEquals(EstadoArchivos.INTERRUMPIDA, clase("x.db", "x.db.nueva"))
    }

    @Test
    fun `los motivos de rechazo no incluyen el UID ni la huella`() {
        for (m in MotivoRechazo.values()) {
            val msg = AperturaRechazada(m).message.orEmpty()
            assertFalse(msg.contains(a.uid) || msg.contains(a.huella))
            assertTrue(msg.contains(m.name))
        }
        assertArrayEquals(
            arrayOf("CORRUPTA", "SIN_MARCA", "MARCA_DISTINTA", "VERSION_MAS_NUEVA", "INICIALIZACION_INTERRUMPIDA", "RECUPERACION_REQUERIDA"),
            MotivoRechazo.values().map { it.name }.toTypedArray(),
        )
    }
}
