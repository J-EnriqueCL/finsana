package com.finsana.app.prueba

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cierre de sesión: éxito, fallo, límite de espera y respuestas tardías o de intentos anteriores. Reloj simulado, sin Android. */
class CoordinadorCierreTest {

    /** Reloj manual: las tareas se ejecutan cuando se avanza el tiempo, salvo que se hayan cancelado. */
    private class RelojManual : Programador {
        var ahora = 0L
        private class Tarea(val vence: Long, val accion: () -> Unit) : TareaProgramada {
            var cancelada = false
            var hecha = false
            override fun cancelar() { cancelada = true }
        }
        private val tareas = mutableListOf<Tarea>()
        val pendientes: Int get() = tareas.count { !it.cancelada && !it.hecha }
        override fun despues(retrasoMs: Long, tarea: () -> Unit): TareaProgramada = Tarea(ahora + retrasoMs, tarea).also { tareas += it }
        fun avanzar(ms: Long) {
            ahora += ms
            tareas.filter { !it.cancelada && !it.hecha && it.vence <= ahora }.forEach { it.hecha = true; it.accion() }
        }
    }

    private val reloj = RelojManual()
    private val vistas = mutableListOf<VistaCierre>()
    private val c = CoordinadorCierre(reloj) { vistas += it }

    private fun ultima() = vistas.last()
    private fun texto() = MensajesPrueba.cierreCompleto(ultima())

    @Test
    fun `el limite de espera es de 5 segundos`() {
        assertEquals(5_000L, CoordinadorCierre.LIMITE_LIMPIEZA_MS)
    }

    @Test
    fun `exito con el remoto primero, se muestra de inmediato y se anade la limpieza cuando llega`() {
        val t = c.iniciar(conCierreRemoto = true)
        assertTrue(c.remotoEnCurso && c.limpiando)
        assertTrue(texto().startsWith("Cerrando sesión…"))
        assertTrue(c.alRemoto(t, ResultadoCierre.Confirmado))
        assertFalse("con el resultado de Supabase ya no se espera al servidor", c.remotoEnCurso)
        assertTrue("sin esperar a Credential Manager", texto().contains("confirmada por el servicio"))
        assertTrue(texto().contains("Limpiando el estado de Credential Manager…"))
        assertTrue(c.limpiando)
        assertTrue(c.alLimpieza(t, true))
        assertFalse(c.limpiando)
        assertTrue(texto().contains("Podrás elegir otra cuenta de Google."))
        assertEquals("el límite se cancela al llegar la limpieza", 0, reloj.pendientes)
        reloj.avanzar(60_000)
        assertEquals("tres notificaciones (inicio, remoto, limpieza) y ninguna más después", 3, vistas.size)
    }

    @Test
    fun `exito, limpieza primero`() {
        val t = c.iniciar(true)
        assertTrue(c.alLimpieza(t, true))
        assertTrue(c.remotoEnCurso)
        assertTrue(texto().startsWith("Cerrando sesión…") && texto().contains("Podrás elegir otra cuenta"))
        assertTrue(c.alRemoto(t, ResultadoCierre.YaNoEraValida))
        assertFalse(c.remotoEnCurso)
        assertTrue(texto().contains("El servicio ya no la reconocía como activa"))
    }

    @Test
    fun `fallo de la limpieza se informa y no bloquea`() {
        val t = c.iniciar(true)
        c.alRemoto(t, ResultadoCierre.Confirmado)
        assertTrue(c.alLimpieza(t, false))
        assertFalse(c.limpiando)
        assertFalse(c.remotoEnCurso)
        assertTrue(texto().contains("No se pudo limpiar el estado de Credential Manager"))
        assertFalse(texto().contains("Podrás elegir"))
    }

    @Test
    fun `fallo del cierre remoto se informa sin esperar a Credential Manager`() {
        val t = c.iniciar(true)
        c.alRemoto(t, ResultadoCierre.NoConfirmado(DetalleConexion.TIEMPO, null))
        assertFalse(c.remotoEnCurso)
        assertTrue(texto().contains("no se pudo confirmar el cierre remoto (tiempo de espera agotado)"))
    }

    @Test
    fun `si Credential Manager no responde, a los 5 segundos se informa sin confirmar y se libera`() {
        val t = c.iniciar(true)
        c.alRemoto(t, ResultadoCierre.Confirmado)
        reloj.avanzar(4_999)
        assertTrue("todavía dentro del límite", c.limpiando)
        assertTrue(texto().contains("Limpiando"))
        reloj.avanzar(1)
        assertFalse("vencido el límite ya no está limpiando", c.limpiando)
        assertEquals(EstadoLimpieza.SIN_CONFIRMAR, ultima().limpieza)
        assertTrue(texto().contains("No se pudo confirmar la limpieza de Credential Manager en 5 segundos"))
        assertTrue("el resultado de Supabase se conserva", texto().contains("confirmada por el servicio"))
        assertFalse(texto().contains("Podrás elegir"))
    }

    @Test
    fun `una limpieza tardia, despues del limite, se ignora`() {
        val t = c.iniciar(true)
        c.alRemoto(t, ResultadoCierre.Confirmado)
        reloj.avanzar(5_000)
        val vistasAntes = vistas.size
        assertFalse("tardía: no se aplica", c.alLimpieza(t, true))
        assertEquals("no cambia la vista", vistasAntes, vistas.size)
        assertEquals(EstadoLimpieza.SIN_CONFIRMAR, c.vista().limpieza)
        assertFalse(c.alLimpieza(t, false))
    }

    @Test
    fun `una respuesta remota duplicada o tardia no cambia lo ya mostrado`() {
        val t = c.iniciar(true)
        assertTrue(c.alRemoto(t, ResultadoCierre.Confirmado))
        val n = vistas.size
        assertFalse(c.alRemoto(t, ResultadoCierre.NoConfirmado(null, 500)))
        assertEquals(n, vistas.size)
        assertTrue(texto().contains("confirmada por el servicio"))
    }

    @Test
    fun `las respuestas de un cierre anterior no alteran el cierre nuevo`() {
        val viejo = c.iniciar(true)
        val nuevo = c.iniciar(true)
        assertTrue(nuevo > viejo)
        val n = vistas.size
        assertFalse(c.alRemoto(viejo, ResultadoCierre.Confirmado))
        assertFalse(c.alLimpieza(viejo, true))
        assertEquals("nada cambió", n, vistas.size)
        assertTrue(c.remotoEnCurso && c.limpiando)
        assertTrue(c.alRemoto(nuevo, ResultadoCierre.Confirmado))
        assertTrue(c.alLimpieza(nuevo, true))
        assertFalse(c.remotoEnCurso || c.limpiando)
    }

    @Test
    fun `el limite de un cierre anterior no afecta al cierre nuevo`() {
        c.iniciar(true)
        reloj.avanzar(3_000)
        val nuevo = c.iniciar(true) // reinicia: el temporizador anterior se cancela
        reloj.avanzar(3_000) // el temporizador viejo habría vencido aquí
        assertTrue("el cierre nuevo sigue dentro de SU límite", c.limpiando)
        reloj.avanzar(2_000)
        assertEquals(EstadoLimpieza.SIN_CONFIRMAR, c.vista().limpieza)
        assertTrue(c.vista().remotoPendiente)
        assertTrue(c.alRemoto(nuevo, ResultadoCierre.Confirmado))
    }

    @Test
    fun `invalidar (un acceso nuevo o destruir la pantalla) ignora todo lo que llegue despues y no notifica`() {
        val t = c.iniciar(true)
        val n = vistas.size
        c.invalidar()
        assertEquals("invalidar no notifica", n, vistas.size)
        assertFalse(c.remotoEnCurso || c.limpiando)
        assertEquals(0, reloj.pendientes)
        assertFalse(c.alRemoto(t, ResultadoCierre.Confirmado))
        assertFalse(c.alLimpieza(t, true))
        reloj.avanzar(60_000)
        assertEquals("ni siquiera el límite cambia nada", n, vistas.size)
    }

    @Test
    fun `una sesion nueva no se ve afectada por callbacks tardios del cierre anterior`() {
        val t = c.iniciar(true)
        c.invalidar() // empieza un acceso nuevo
        val n = vistas.size
        // el usuario inicia otra sesión; después llegan respuestas del cierre viejo
        assertFalse(c.alRemoto(t, ResultadoCierre.Confirmado))
        assertFalse(c.alLimpieza(t, false))
        reloj.avanzar(10_000)
        assertEquals(n, vistas.size)
        assertFalse("los botones no quedan bloqueados por el cierre viejo", c.remotoEnCurso || c.limpiando)
    }

    @Test
    fun `sin cierre remoto (no habia token) solo queda la limpieza`() {
        val t = c.iniciar(conCierreRemoto = false)
        assertFalse(c.remotoEnCurso)
        assertTrue(texto().startsWith("Sesión cerrada aquí."))
        assertNull(ultima().remoto)
        assertFalse("no hay respuesta remota que aplicar", c.alRemoto(t, ResultadoCierre.Confirmado))
        assertTrue(c.alLimpieza(t, true))
        assertTrue(texto().contains("Podrás elegir otra cuenta"))
    }

    @Test
    fun `mientras se limpia no se puede abrir otro selector, y al vencer el limite si`() {
        val t = c.iniciar(true)
        c.alRemoto(t, ResultadoCierre.Confirmado)
        assertTrue("la pantalla bloquea «Continuar con Google» mientras limpiando", c.limpiando)
        reloj.avanzar(5_000)
        assertFalse(c.limpiando)
    }
}
