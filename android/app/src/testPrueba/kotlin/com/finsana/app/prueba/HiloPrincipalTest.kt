package com.finsana.app.prueba

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Defecto de hilo: la respuesta de `clearCredentialState()` llega en un hilo de binder y no en el principal. Se simula con hilos REALES:
 * un «hilo principal» de un solo hilo con nombre propio y un hilo «de binder» distinto que invoca los callbacks.
 */
class HiloPrincipalTest {

    private val principalNombre = "principal-simulado"
    private val principalHilo = Executors.newSingleThreadExecutor { Thread(it, principalNombre) }
    private val binder = Executors.newSingleThreadExecutor { Thread(it, "binder-simulado") }

    /** Ejecuta [bloque] en el «binder» y espera a que termine; después vacía la cola del «principal». */
    private fun desdeBinder(bloque: () -> Unit) {
        binder.submit(bloque).get(5, TimeUnit.SECONDS)
        vaciarPrincipal()
    }

    private fun vaciarPrincipal() {
        val l = CountDownLatch(1)
        principalHilo.execute { l.countDown() }
        assertTrue(l.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun `la accion corre en el hilo principal aunque el callback se llame desde otro hilo`() {
        val dondeCorrio = AtomicReference<String>()
        val callback = enHiloPrincipal(principalHilo) { _: Boolean -> dondeCorrio.set(Thread.currentThread().name) }
        var hiloLlamador = ""
        desdeBinder { hiloLlamador = Thread.currentThread().name; callback(true) }
        assertEquals("binder-simulado", hiloLlamador)
        assertEquals("la acción NO corre en el hilo que llamó", principalNombre, dondeCorrio.get())
        assertNotEquals(hiloLlamador, dondeCorrio.get())
    }

    /** Ejecutor manual: guarda las tareas para ejecutarlas después, como un hilo principal ocupado. */
    private class Diferido : Executor {
        val cola = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { cola.addLast(command) }
        fun vaciar() { while (cola.isNotEmpty()) cola.removeFirst().run() }
    }

    @Test
    fun `la validez se comprueba al EJECUTARSE, no al encolar`() {
        val diferido = Diferido()
        var pantallaViva = true
        var intentoActual = 1
        val aplicadas = mutableListOf<String>()
        val intentoDeEstaRespuesta = 1
        val callback = enHiloPrincipal(diferido) { r: String ->
            if (!pantallaViva || intentoDeEstaRespuesta != intentoActual) return@enHiloPrincipal // se comprueba AQUÍ, ya en el principal
            aplicadas += r
        }
        // La respuesta llega y se encola mientras todo es válido...
        callback("tardía")
        assertTrue("al encolar todavía no se aplicó nada", aplicadas.isEmpty())
        // ...pero antes de que el hilo principal la ejecute empieza un intento nuevo:
        intentoActual = 2
        diferido.vaciar()
        assertTrue("la respuesta de un intento anterior se ignora al ejecutarse", aplicadas.isEmpty())

        // Y si la pantalla se destruye entre el encolado y la ejecución:
        intentoActual = 1
        callback("otra")
        pantallaViva = false
        diferido.vaciar()
        assertTrue(aplicadas.isEmpty())

        // Con todo vigente sí se aplica:
        pantallaViva = true
        callback("vigente")
        diferido.vaciar()
        assertEquals(listOf("vigente"), aplicadas)
    }

    // ------------------------------------------------------------------------------------------------ coordinador + hilos, ambos órdenes

    /** Reloj manual del coordinador (el límite no interviene en estas pruebas salvo donde se avanza). */
    private class Reloj : Programador {
        private val tareas = mutableListOf<Pair<Long, () -> Unit>>()
        var ahora = 0L
        override fun despues(retrasoMs: Long, tarea: () -> Unit): TareaProgramada {
            val t = ahora + retrasoMs to tarea
            tareas += t
            return object : TareaProgramada { override fun cancelar() { tareas.remove(t) } }
        }
        fun avanzar(ms: Long) { ahora += ms; tareas.filter { it.first <= ahora }.forEach { tareas.remove(it); it.second() } }
    }

    private class Escenario(principal: Executor, val reloj: Reloj = Reloj()) {
        val hilosDeNotificacion = mutableListOf<String>()
        val vistas = mutableListOf<VistaCierre>()
        val coordinador = CoordinadorCierre(reloj) { v -> hilosDeNotificacion += Thread.currentThread().name; vistas += v }
        val alLimpieza: (Boolean) -> Unit
        val alRemoto: (Int, ResultadoCierre) -> Unit
        var ticket = 0

        init {
            // Exactamente como la pantalla: los DOS callbacks se llevan al principal antes de tocar el coordinador.
            alLimpieza = enHiloPrincipal(principal) { limpio: Boolean -> coordinador.alLimpieza(ticket, limpio) }
            alRemoto = { t, r -> principal.execute { coordinador.alRemoto(t, r) } }
        }
    }

    @Test
    fun `orden 1, la limpieza llega ANTES que el cierre remoto, desde un hilo ajeno`() {
        val e = Escenario(principalHilo)
        principalHilo.submit { e.ticket = e.coordinador.iniciar(true) }.get(5, TimeUnit.SECONDS)
        desdeBinder { e.alLimpieza(true) }
        assertTrue("la limpieza ya terminó pero el remoto sigue pendiente", e.coordinador.remotoEnCurso)
        assertFalse(e.coordinador.limpiando)
        e.alRemoto(e.ticket, ResultadoCierre.Confirmado)
        vaciarPrincipal()
        assertFalse(e.coordinador.remotoEnCurso || e.coordinador.limpiando)
        assertEquals(EstadoLimpieza.LIMPIA, e.vistas.last().limpieza)
        assertTrue("todas las notificaciones (que tocan las vistas) ocurrieron en el hilo principal", e.hilosDeNotificacion.all { it == principalNombre })
    }

    @Test
    fun `orden 2, la limpieza llega DESPUES del cierre remoto, desde un hilo ajeno (el caso del defecto)`() {
        val e = Escenario(principalHilo)
        principalHilo.submit { e.ticket = e.coordinador.iniciar(true) }.get(5, TimeUnit.SECONDS)
        e.alRemoto(e.ticket, ResultadoCierre.NoConfirmado(DetalleConexion.SERVIDOR, null))
        vaciarPrincipal()
        assertFalse(e.coordinador.remotoEnCurso)
        assertTrue("el botón de Google sigue bloqueado mientras limpia", e.coordinador.limpiando)
        desdeBinder { e.alLimpieza(true) } // llega en el «binder»
        assertFalse("tras la limpieza, Google queda libre", e.coordinador.limpiando)
        assertEquals(EstadoLimpieza.LIMPIA, e.vistas.last().limpieza)
        assertTrue(
            "ninguna notificación a las vistas salió del hilo del binder: ${e.hilosDeNotificacion.distinct()}",
            e.hilosDeNotificacion.all { it == principalNombre },
        )
    }

    @Test
    fun `una limpieza que llega desde otro hilo despues del limite se ignora y no toca nada`() {
        val e = Escenario(principalHilo)
        principalHilo.submit { e.ticket = e.coordinador.iniciar(true) }.get(5, TimeUnit.SECONDS)
        principalHilo.submit { e.reloj.avanzar(CoordinadorCierre.LIMITE_LIMPIEZA_MS) }.get(5, TimeUnit.SECONDS)
        assertFalse("vencido el límite Google queda libre", e.coordinador.limpiando)
        assertEquals(EstadoLimpieza.SIN_CONFIRMAR, e.vistas.last().limpieza)
        val antes = e.vistas.size
        desdeBinder { e.alLimpieza(true) } // callback tardío
        assertEquals("el callback tardío no cambia nada", antes, e.vistas.size)
        assertEquals(EstadoLimpieza.SIN_CONFIRMAR, e.coordinador.vista().limpieza)
    }

    @Test
    fun `un callback de un cierre anterior que llega desde otro hilo no altera el cierre nuevo`() {
        val e = Escenario(principalHilo)
        principalHilo.submit { e.ticket = e.coordinador.iniciar(true) }.get(5, TimeUnit.SECONDS)
        val ticketViejo = e.ticket
        principalHilo.submit { e.ticket = e.coordinador.iniciar(true) }.get(5, TimeUnit.SECONDS)
        val antes = e.vistas.size
        // Llega, desde el binder, la respuesta del cierre VIEJO (el callback captura el ticket viejo)
        val viejo = enHiloPrincipal(principalHilo) { limpio: Boolean -> e.coordinador.alLimpieza(ticketViejo, limpio) }
        desdeBinder { viejo(true) }
        assertEquals(antes, e.vistas.size)
        assertTrue("el cierre nuevo sigue en curso", e.coordinador.limpiando && e.coordinador.remotoEnCurso)
    }
}
