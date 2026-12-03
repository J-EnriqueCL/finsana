package com.finsana.app.sesion

import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.MotivoRechazo
import com.finsana.app.prueba.Programador
import com.finsana.app.prueba.SesionEnMemoria
import com.finsana.app.prueba.TareaProgramada
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** La máquina de estados de la sesión con puertos y reloj SIMULADOS (sin Android, sin hilos reales). */
class ControladorDeSesionTest {

    private val a = "aaaaaaaa-0000-4000-8000-00000000000a"
    private val b = "bbbbbbbb-0000-4000-8000-00000000000b"

    private class Tarea(val retrasoMs: Long, val accion: () -> Unit) : TareaProgramada {
        var cancelada = false
        var ejecutada = false
        override fun cancelar() { cancelada = true }
    }

    private inner class Puertos : PuertosDeSesion {
        val eventos = mutableListOf<String>()
        val aperturas = mutableListOf<Pair<CuentaId, (ResultadoApertura) -> Unit>>()
        val cierres = mutableListOf<() -> Unit>()
        val remotas = mutableListOf<SesionEnMemoria?>()
        val mensajes = mutableListOf<String?>()

        override fun abrirCuenta(cuenta: CuentaId, alTerminar: (ResultadoApertura) -> Unit) { eventos += "abrir"; aperturas += cuenta to alTerminar }
        override fun bloquearCuenta() { eventos += "bloquear" }
        override fun cerrarCuenta(alTerminar: () -> Unit) { eventos += "cerrar"; cierres += alTerminar }
        override fun mostrarDatos(cuenta: CuentaId, correo: String?) { eventos += "datos"; mensajes += "datos:$correo" }
        override fun cubrirDatos() { eventos += "cubrir" }
        override fun avisarCerrando() { eventos += "avisar" }
        override fun retirarDatos() { eventos += "retirar" }
        override fun mostrarEntrada(mensaje: String?) { eventos += "entrada"; mensajes += mensaje }
        override fun entregarCierreRemoto(sesion: SesionEnMemoria?) { eventos += "remota"; remotas += sesion }
    }

    private val tareas = mutableListOf<Tarea>()
    private val programador = Programador { ms, accion -> Tarea(ms, accion).also { tareas += it } }
    private fun avanzar() { tareas.filter { !it.cancelada && !it.ejecutada }.forEach { it.ejecutada = true; it.accion() } }

    private val puertos = Puertos()
    private val c = ControladorDeSesion(puertos, programador)

    private fun remota() = SesionEnMemoria("token-ficticio")

    private fun abierta(uid: String = a, correo: String? = "ana@ejemplo.test", sesion: SesionEnMemoria = remota()): SesionEnMemoria {
        c.alAutenticar(uid, uid, correo, sesion)
        puertos.aperturas.last().second(ResultadoApertura.Abierta)
        return sesion
    }

    // ------------------------------------------------------------------------------------------------ apertura

    @Test
    fun `una autenticacion valida abre la cuenta del UID y entra a los datos`() {
        val sesion = remota()
        c.alAutenticar(a, a, "ana@ejemplo.test", sesion)
        assertEquals(EstadoSesion.ABRIENDO, c.estado)
        assertEquals(a, puertos.aperturas.single().first.uid)
        assertTrue("todavía no se muestra nada", puertos.mensajes.isEmpty())
        puertos.aperturas.single().second(ResultadoApertura.Abierta)
        assertEquals(EstadoSesion.ACTIVA, c.estado)
        assertEquals(listOf("abrir", "datos"), puertos.eventos)
        assertEquals(listOf<String?>("datos:ana@ejemplo.test"), puertos.mensajes)
        assertTrue("el token sigue en manos del controlador hasta el cierre", puertos.remotas.isEmpty())
        assertEquals(a, c.cuenta!!.uid)
        assertEquals(1L, c.generacion)
    }

    @Test
    fun `una identidad invalida no abre nada y entrega la sesion para cerrarla`() {
        for ((uid, confirmado) in listOf<Pair<String?, String?>>(null to null, a.uppercase() to null, a to b)) {
            val p = Puertos()
            val ctl = ControladorDeSesion(p, programador)
            val s = remota()
            ctl.alAutenticar(uid, confirmado, "x@y.z", s)
            assertEquals(EstadoSesion.SIN_SESION, ctl.estado)
            assertTrue("no abrió ninguna cuenta", p.aperturas.isEmpty())
            assertSame(s, p.remotas.single())
            assertEquals(1, p.mensajes.size)
            assertFalse(p.mensajes.single()!!.contains(a))
        }
    }

    @Test
    fun `una apertura rechazada no entra, muestra un mensaje generico, entrega el cierre remoto y no repara nada`() {
        val sesion = remota()
        c.alAutenticar(a, a, "ana@ejemplo.test", sesion)
        puertos.aperturas.single().second(ResultadoApertura.Rechazada(MotivoRechazo.SIN_MARCA))
        assertEquals(EstadoSesion.SIN_SESION, c.estado)
        assertEquals(listOf("abrir", "entrada", "remota"), puertos.eventos)
        assertTrue(puertos.mensajes.single()!!.contains("No se pudieron abrir tus datos"))
        assertSame(sesion, puertos.remotas.single())
        assertNull(c.cuenta)
        assertFalse("nunca se cerró ni se tocó nada", puertos.eventos.contains("cerrar"))
    }

    @Test
    fun `una apertura fallida por error inesperado tambien vuelve a la entrada`() {
        c.alAutenticar(a, null, null, remota())
        puertos.aperturas.single().second(ResultadoApertura.Fallida)
        assertEquals(EstadoSesion.SIN_SESION, c.estado)
        assertTrue(puertos.mensajes.single()!!.contains("error inesperado"))
    }

    @Test
    fun `autenticar con una sesion ya en marcha entrega la nueva para cerrarla y no cambia nada`() {
        abierta()
        val otra = remota()
        c.alAutenticar(b, b, "beto@ejemplo.test", otra)
        assertSame(otra, puertos.remotas.last())
        assertEquals(EstadoSesion.ACTIVA, c.estado)
        assertEquals(a, c.cuenta!!.uid)
        assertEquals("solo se abrió una cuenta", 1, puertos.aperturas.size)
    }

    // ------------------------------------------------------------------------------------------------ cierre

    @Test
    fun `cerrar con la cuenta activa bloquea, cubre y cierra en dos fases, y solo despues retira y entrega el cierre remoto`() {
        val sesion = abierta()
        puertos.eventos.clear()
        c.cerrarSesion()
        assertEquals(EstadoSesion.CERRANDO, c.estado)
        assertEquals("primero bloquear (inmediato), luego cubrir y pedir el cierre en el hilo de datos", listOf("bloquear", "cubrir", "cerrar"), puertos.eventos)
        assertTrue("hasta que la cuenta cierre no se retira nada", puertos.remotas.isEmpty())
        puertos.cierres.single()()
        assertEquals(EstadoSesion.SIN_SESION, c.estado)
        assertEquals(listOf("bloquear", "cubrir", "cerrar", "retirar", "entrada", "remota"), puertos.eventos)
        assertSame("el cierre remoto se entrega SIN esperar a la red", sesion, puertos.remotas.single())
        assertNull(puertos.mensajes.last())
        assertNull(c.cuenta)
    }

    @Test
    fun `cerrar es idempotente`() {
        c.cerrarSesion() // sin sesión
        assertTrue(puertos.eventos.isEmpty())
        abierta()
        c.cerrarSesion()
        c.cerrarSesion()
        assertEquals(1, puertos.cierres.size)
        puertos.cierres.single()()
        c.cerrarSesion()
        assertEquals(1, puertos.cierres.size)
        assertEquals(1, puertos.remotas.size)
    }

    @Test
    fun `si el cierre tarda mas del limite se avisa sin forzar nada y se completa cuando termina`() {
        abierta()
        c.cerrarSesion()
        assertEquals(10_000L, tareas.single().retrasoMs)
        avanzar()
        assertEquals(1, puertos.eventos.count { it == "avisar" })
        assertEquals("sigue cerrando: no se retiró ni se cambió de estado", EstadoSesion.CERRANDO, c.estado)
        assertFalse(puertos.eventos.contains("retirar"))
        puertos.cierres.single()()
        assertEquals(EstadoSesion.SIN_SESION, c.estado)
        assertTrue(puertos.eventos.contains("retirar"))
    }

    @Test
    fun `si el cierre termina a tiempo el aviso de limite se cancela`() {
        abierta()
        c.cerrarSesion()
        puertos.cierres.single()()
        assertTrue(tareas.single().cancelada)
        avanzar()
        assertFalse(puertos.eventos.contains("avisar"))
    }

    @Test
    fun `un aviso de cierre tardio o repetido no cambia nada`() {
        abierta()
        c.cerrarSesion()
        val cierre = puertos.cierres.single()
        cierre()
        val antes = puertos.eventos.toList()
        cierre() // devolución repetida
        assertEquals(antes, puertos.eventos)
    }

    // ------------------------------------------------------------------------------------------------ cierre durante la apertura

    @Test
    fun `cerrar mientras se abre bloquea y, al abrirse, cierra la cuenta sin mostrar nunca los datos`() {
        val sesion = remota()
        c.alAutenticar(a, a, "ana@ejemplo.test", sesion)
        c.cerrarSesion()
        assertEquals(EstadoSesion.CERRANDO, c.estado)
        assertEquals(listOf("abrir", "bloquear"), puertos.eventos)
        puertos.aperturas.single().second(ResultadoApertura.Abierta)
        assertFalse("los datos nunca se muestran", puertos.eventos.contains("datos"))
        assertEquals(listOf("abrir", "bloquear", "bloquear", "cubrir", "cerrar"), puertos.eventos)
        puertos.cierres.single()()
        assertEquals(EstadoSesion.SIN_SESION, c.estado)
        assertSame(sesion, puertos.remotas.single())
    }

    @Test
    fun `cerrar mientras se abre y la apertura se rechaza termina sin tocar nada mas`() {
        val sesion = remota()
        c.alAutenticar(a, a, null, sesion)
        c.cerrarSesion()
        puertos.aperturas.single().second(ResultadoApertura.Rechazada(MotivoRechazo.CORRUPTA))
        assertEquals(EstadoSesion.SIN_SESION, c.estado)
        assertFalse(puertos.eventos.contains("cerrar"))
        assertFalse(puertos.eventos.contains("datos"))
        assertSame(sesion, puertos.remotas.single())
        assertNull("sin mensaje de rechazo: el usuario pidió cerrar", puertos.mensajes.last())
    }

    // ------------------------------------------------------------------------------------------------ resultados tardíos y sesiones nuevas

    @Test
    fun `el resultado tardio de una apertura anterior se ignora`() {
        c.alAutenticar(a, a, null, remota())
        val viejo = puertos.aperturas.single().second
        c.cerrarSesion()
        viejo(ResultadoApertura.Rechazada(MotivoRechazo.CORRUPTA)) // termina el cierre
        c.alAutenticar(b, b, "beto@ejemplo.test", remota())
        assertEquals(EstadoSesion.ABRIENDO, c.estado)
        val eventos = puertos.eventos.toList()
        viejo(ResultadoApertura.Abierta) // devolución repetida de la apertura de A
        assertEquals("no cambia nada", eventos, puertos.eventos)
        assertEquals(EstadoSesion.ABRIENDO, c.estado)
        assertEquals(b, c.cuenta!!.uid)
    }

    @Test
    fun `una sesion nueva despues de cerrar cambia la generacion y no se mezcla con la anterior`() {
        abierta(a)
        val g1 = c.generacion
        val cierreA = run { c.cerrarSesion(); puertos.cierres.single() }
        cierreA()
        abierta(b)
        assertNotEquals(g1, c.generacion)
        assertEquals(b, c.cuenta!!.uid)
        val eventos = puertos.eventos.toList()
        cierreA() // devolución tardía del cierre de A: no puede cerrar la sesión de B
        assertEquals(eventos, puertos.eventos)
        assertEquals(EstadoSesion.ACTIVA, c.estado)
    }
}
