package com.finsana.app.cuentas

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.Solicitud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** El control restrictivo por lista explícita de las cuentas de la variante comercial, y la guardia en dos fases. */
class ControlRestrictivoComercialTest {

    private fun s(metodo: String, ruta: String) = Solicitud("n1", metodo, ruta, emptyMap(), null)
    private val control = ControlRestrictivoComercial.control

    @Test
    fun `cada ruta de la lista se permite con su metodo y con valores reales en los segmentos`() {
        val ejemplos = mapOf("{id}" to "42", "{mes}" to "2026-10")
        for ((metodo, plantilla) in ControlRestrictivoComercial.RUTAS_PERMITIDAS) {
            var ruta = plantilla
            ejemplos.forEach { (k, v) -> ruta = ruta.replace(k, v) }
            assertTrue("$metodo $ruta", control.permite(s(metodo, ruta)))
        }
        assertEquals("54 rutas permitidas: las 38 de una cuenta, 5 de respaldo, 6 de exportación, GET /derecho, 3 de compra y oferta y 1 de borrado de cuenta", 54, ControlRestrictivoComercial.RUTAS_PERMITIDAS.size)
        assertEquals("solo el cierre de sesión del servidor", 1, ControlRestrictivoComercial.RUTAS_DENEGADAS_A_PROPOSITO.size)
    }

    @Test
    fun `el cierre de sesion del servidor se deniega siempre y el respaldo y la exportacion si estan permitidos`() {
        for ((metodo, plantilla) in ControlRestrictivoComercial.RUTAS_DENEGADAS_A_PROPOSITO) assertFalse("$metodo $plantilla", control.permite(s(metodo, plantilla)))
        assertFalse(control.permite(s("POST", "/auth/logout")))
        for ((m, r) in listOf("GET" to "/respaldo/estado", "POST" to "/respaldo/exportar", "POST" to "/respaldo/restaurar/seleccionar", "POST" to "/respaldo/restaurar/confirmar",
            "POST" to "/respaldo/restaurar/cancelar", "GET" to "/exportacion/estado", "POST" to "/exportacion/legible", "POST" to "/exportacion/descifrar", "POST" to "/exportacion/cancelar",
            "POST" to "/exportacion/respaldo-registrado", "POST" to "/exportacion/recordatorio/posponer", "GET" to "/derecho",
            "POST" to "/derecho/comprar", "POST" to "/derecho/restaurar", "POST" to "/derecho/oferta/posponer", "POST" to "/cuenta/borrar")) assertTrue("$m $r", control.permite(s(m, r)))
        assertFalse("variantes y prefijos tampoco", control.permite(s("GET", "/respaldo")) || control.permite(s("GET", "/respaldo/otra")) || control.permite(s("GET", "/exportacion")))
        assertFalse("el derecho solo se compra o se restaura con Google Play: no hay ninguna ruta para concederlo desde la interfaz", control.permite(s("POST", "/derecho")) || control.permite(s("PUT", "/derecho")) || control.permite(s("POST", "/derecho/conceder")) || control.permite(s("PUT", "/derecho/comprar")) || control.permite(s("GET", "/derecho/comprar")))
    }

    @Test
    fun `el metodo importa, y no hay prefijos ni comodines ni rutas parecidas`() {
        assertFalse(control.permite(s("DELETE", "/deudas/1"))) // el router no tiene DELETE de deudas
        assertFalse(control.permite(s("POST", "/contexto")))
        assertFalse(control.permite(s("PUT", "/categorias")))
        assertFalse(control.permite(s("get", "/contexto")))
        for (ruta in listOf("/activos/1/otra", "/activos/", "/activos//1", "/activos/1/", "/periodos/2026-10/otra", "/periodos", "/periodos/", "/analisis", "/no-existe", "", "/", "/contexto/x", "/CONTEXTO", "/../activos")) {
            assertFalse("GET $ruta", control.permite(s("GET", ruta)))
        }
    }

    @Test
    fun `un segmento no puede contener barras`() {
        assertFalse(control.permite(s("GET", "/activos/1/2")))
        assertFalse(control.permite(s("PUT", "/periodos/2026-10/saldos/x")))
    }

    @Test
    fun `una excepcion del control en el router es denegacion`() {
        val roto = object : ControlAcceso { override fun permite(solicitud: Solicitud): Boolean = throw IllegalStateException("x") }
        val api = ApiLocal(listOf(Ruta("GET", "/datos") { Respuesta.ok(1) }), ControlDeCuenta(roto, GuardiaDeCuenta()))
        assertEquals(401, api.manejar(s("GET", "/datos")).estado)
    }

    // ------------------------------------------------------------------------------------------------ guardia en dos fases

    @Test
    fun `bloquear deniega lo nuevo de inmediato sin cerrar la cuenta`() {
        val guardia = GuardiaDeCuenta()
        var ejecuciones = 0
        val api = ApiLocal(listOf(Ruta("GET", "/datos") { ejecuciones++; Respuesta.ok(1) }), ControlDeCuenta(ControlAbierto, guardia))
        assertEquals(200, api.manejar(s("GET", "/datos")).estado)
        guardia.bloquear()
        assertTrue(guardia.estaBloqueada)
        assertTrue("sigue abierta: lo que ya empezó puede terminar", guardia.estaAbierta)
        guardia.exigirAbierta() // el acceso a la base de la petición en curso NO falla
        assertEquals("lo nuevo se deniega", 401, api.manejar(s("GET", "/datos")).estado)
        assertEquals(1, ejecuciones)
        guardia.cerrar()
        assertFalse(guardia.estaAbierta)
        assertTrue(guardia.estaBloqueada)
    }

    @Test
    fun `el gestor bloquea la cuenta activa desde cualquier hilo y sin cuenta no hace nada`() {
        val guardias = mutableListOf<GuardiaDeCuenta>()
        val gestor = GestorCuentas<RecursosDeCuenta>(
            fabrica = { _, g -> guardias += g; object : RecursosDeCuenta { override fun cerrar() {} } },
            verificarHilo = { check(Thread.currentThread().name == "datos") { "hilo no permitido" } },
        )
        gestor.bloquearActual() // sin cuenta: nada
        var cuenta: CuentaAbierta<RecursosDeCuenta>? = null
        Thread({ cuenta = gestor.abrir("aaaaaaaa-0000-4000-8000-00000000000a") }, "datos").also { it.start(); it.join() }
        gestor.bloquearActual() // desde otro hilo (el de pruebas): no exige el hilo de datos
        assertTrue(guardias.single().estaBloqueada)
        assertTrue(cuenta!!.estaAbierta)
    }
}
