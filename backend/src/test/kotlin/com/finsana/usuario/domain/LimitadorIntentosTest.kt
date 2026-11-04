package com.finsana.usuario.domain

import com.finsana.RelojPrueba
import com.finsana.shared.domain.LimiteExcedidoException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LimitadorIntentosTest {

    private val reloj = RelojPrueba(Instant.parse("2026-11-03T19:00:00Z"), ZoneOffset.UTC)
    private val parametros = ParametrosLimite(
        fallosPorCuenta = 5, fallosPorIp = 30, ventana = Duration.ofMinutes(15),
        registrosPorIp = 3, ventanaRegistro = Duration.ofHours(1), capacidad = 50,
    )
    private val limitador = LimitadorIntentos(parametros, reloj)

    private fun avanzar(d: Duration) {
        reloj.instante = reloj.instante.plus(d)
    }

    private fun bloqueado(cuenta: String, ip: String): LimiteExcedidoException? =
        runCatching { limitador.verificarInicioSesion(cuenta, ip) }.exceptionOrNull() as? LimiteExcedidoException

    @Test
    fun `la cuenta se bloquea tras 5 fallos y no antes`() {
        repeat(4) { limitador.registrarFallo("ana@x.test", "10.0.0.${it}") }
        assertNull(bloqueado("ana@x.test", "10.9.9.9"))

        limitador.registrarFallo("ana@x.test", "10.0.0.9")

        assertNotNull(bloqueado("ana@x.test", "10.9.9.9"))
        assertNull(bloqueado("otra@x.test", "10.9.9.9"), "otra cuenta no se ve afectada")
    }

    @Test
    fun `el limite por cuenta es independiente de la IP, tambien al cambiar de IP`() {
        // Cinco fallos desde cinco IP distintas bloquean la cuenta aunque ninguna IP se acerque a su limite.
        repeat(5) { limitador.registrarFallo("ana@x.test", "10.1.1.$it") }

        assertNotNull(bloqueado("ana@x.test", "10.2.2.2"))
    }

    @Test
    fun `la IP se bloquea tras 30 fallos aunque cada cuenta tenga pocos`() {
        repeat(29) { limitador.registrarFallo("cuenta$it@x.test", "10.0.0.1") }
        assertNull(bloqueado("nueva@x.test", "10.0.0.1"))

        limitador.registrarFallo("cuenta29@x.test", "10.0.0.1")

        assertNotNull(bloqueado("nueva@x.test", "10.0.0.1"), "cuenta sin fallos, IP bloqueada")
        assertNull(bloqueado("nueva@x.test", "10.0.0.2"), "otra IP no se ve afectada")
    }

    @Test
    fun `el bloqueo informa la espera y expira con el reloj`() {
        repeat(5) { limitador.registrarFallo("ana@x.test", "10.0.0.1") }
        val espera = bloqueado("ana@x.test", "10.0.0.9")!!.reintentarEn
        assertTrue(espera > Duration.ofMinutes(14) && espera <= Duration.ofMinutes(15), "espera=$espera")

        avanzar(Duration.ofMinutes(14))
        assertNotNull(bloqueado("ana@x.test", "10.0.0.9"))

        avanzar(Duration.ofMinutes(1))
        assertNull(bloqueado("ana@x.test", "10.0.0.9"), "tras 15 minutos los fallos salen de la ventana")
    }

    @Test
    fun `un acceso correcto reinicia la cuenta pero no la IP`() {
        repeat(4) { limitador.registrarFallo("ana@x.test", "10.0.0.1") }

        limitador.registrarExito("ana@x.test")
        repeat(4) { limitador.registrarFallo("ana@x.test", "10.0.0.1") }
        assertNull(bloqueado("ana@x.test", "10.0.0.2"), "la cuenta volvio a empezar")

        // La IP conservo los 8 fallos: con 22 mas llega a 30.
        repeat(22) { limitador.registrarFallo("c$it@x.test", "10.0.0.1") }
        assertNotNull(bloqueado("ana@x.test", "10.0.0.1"))
    }

    @Test
    fun `el registro limita por IP y cuenta cada intento`() {
        repeat(3) { limitador.intentarRegistro("10.0.0.1") }

        val e = assertThrows<LimiteExcedidoException> { limitador.intentarRegistro("10.0.0.1") }
        assertTrue(e.reintentarEn > Duration.ofMinutes(59))
        limitador.intentarRegistro("10.0.0.2")

        avanzar(Duration.ofHours(1))
        limitador.intentarRegistro("10.0.0.1")
    }

    @Test
    fun `la memoria esta acotada aunque se inventen correos`() {
        repeat(10_000) { limitador.registrarFallo("inventado$it@x.test", "10.0.${it % 250}.1") }

        val (cuentas, ips, _) = limitador.tamanos()
        assertTrue(cuentas <= parametros.capacidad, "cuentas=$cuentas")
        assertTrue(ips <= parametros.capacidad, "ips=$ips")
    }

    @Test
    fun `las entradas expiradas se eliminan solas`() {
        repeat(40) { limitador.registrarFallo("c$it@x.test", "10.0.0.$it") }
        assertEquals(40, limitador.tamanos().first)

        avanzar(Duration.ofMinutes(16))
        // Cualquier operacion posterior dispara el barrido (como maximo una vez por minuto).
        limitador.verificarInicioSesion("otra@x.test", "10.9.9.9")

        assertEquals(0, limitador.tamanos().first)
        assertEquals(0, limitador.tamanos().second)
    }

    @Test
    fun `es seguro entre hilos, sin errores de concurrencia y con el bloqueo esperado`() {
        val mayor = LimitadorIntentos(ParametrosLimite(fallosPorCuenta = 1_000, fallosPorIp = 1_000_000, capacidad = 100), reloj)
        val hilos = 16
        val porHilo = 500
        val pool = Executors.newFixedThreadPool(hilos)
        val listo = CountDownLatch(hilos)
        val errores = AtomicInteger()

        repeat(hilos) { h ->
            pool.execute {
                try {
                    repeat(porHilo) { mayor.registrarFallo("compartida@x.test", "10.0.$h.${it % 200}") }
                } catch (e: Throwable) {
                    errores.incrementAndGet()
                } finally {
                    listo.countDown()
                }
            }
        }
        assertTrue(listo.await(30, TimeUnit.SECONDS))
        pool.shutdown()

        assertEquals(0, errores.get())
        // 8 000 fallos concurrentes sobre la misma cuenta con maximo 1 000: debe quedar bloqueada.
        assertNotNull(runCatching { mayor.verificarInicioSesion("compartida@x.test", "10.99.99.99") }.exceptionOrNull())
    }
}
