package com.finsana.app.sesion

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.cuentas.ControlDeCuenta
import com.finsana.app.cuentas.ControlDenegarTodo
import com.finsana.app.cuentas.CuentaCerradaException
import com.finsana.app.cuentas.GuardiaDeCuenta
import com.finsana.app.json.Json
import com.finsana.app.transporte.ProcesadorPuente
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/** El reparto del puente a la cuenta actual y el descarte de respuestas tardías, con ejecutores manuales (sin hilos). */
class DespachadorDePuenteTest {

    private val mensaje = """{"id":"n1","metodo":"GET","url":"/api/v1/datos","cuerpo":null}"""

    private class Manual : Executor {
        val cola = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { cola.addLast(command) }
        fun correr() { while (cola.isNotEmpty()) cola.removeFirst().run() }
    }

    private val datos = Manual()
    private val principal = Manual()
    private var vigente = true
    private var invocaciones = 0
    private val guardia = GuardiaDeCuenta()
    private var alEjecutar: () -> Unit = {}
    private val procesadorDeCuenta = ProcesadorPuente(
        ApiLocal(listOf(Ruta("GET", "/datos") { invocaciones++; alEjecutar(); Respuesta.ok(mapOf("x" to 1)) }), ControlDeCuenta(ControlAbierto, guardia)),
    )
    private val sinCuenta = ProcesadorPuente(ApiLocal(emptyList(), ControlDenegarTodo))
    private var proveedor: () -> ProcesadorPuente? = { procesadorDeCuenta }
    private fun despachador(ejecutor: Executor = datos) = DespachadorDePuente({ proveedor() }, sinCuenta, ejecutor, principal) { vigente }

    private fun estado(respuesta: String) = (Json.leer(respuesta) as Map<*, *>)["estado"].toString().toInt()

    private val entregadas = mutableListOf<String>()
    private val entregar: (String) -> Unit = { entregadas += it }

    @Test
    fun `con la sesion vigente la peticion se procesa en el hilo de datos y se entrega en el principal`() {
        despachador().despachar(mensaje, entregar)
        assertTrue("nada ocurre en el hilo que llama", invocaciones == 0 && entregadas.isEmpty())
        datos.correr()
        assertEquals(1, invocaciones)
        assertTrue("todavía no se entrega: falta el hilo principal", entregadas.isEmpty())
        principal.correr()
        assertEquals(200, estado(entregadas.single()))
    }

    @Test
    fun `sin sesion vigente responde 401 de inmediato, sin encolar ni tocar datos`() {
        vigente = false
        despachador().despachar(mensaje, entregar)
        assertEquals(401, estado(entregadas.single()))
        assertTrue(datos.cola.isEmpty())
        assertEquals(0, invocaciones)
    }

    @Test
    fun `una peticion que estaba en cola cuando se cerro la sesion no se ejecuta y su respuesta se descarta`() {
        val d = despachador()
        d.despachar(mensaje, entregar)
        d.despachar(mensaje, entregar)
        vigente = false // se cerró la sesión con ambas aún sin empezar
        datos.correr()
        principal.correr()
        assertEquals("ninguna tocó los datos", 0, invocaciones)
        assertTrue("y no se entrega nada a la página", entregadas.isEmpty())
    }

    @Test
    fun `la peticion que ya esta ejecutandose termina entera y su respuesta tardia se descarta`() {
        alEjecutar = { vigente = false } // el cierre se pide mientras la ruta ya corre
        despachador().despachar(mensaje, entregar)
        datos.correr()
        assertEquals("la petición en curso se completó (atómica)", 1, invocaciones)
        principal.correr()
        assertTrue("respuesta tardía descartada", entregadas.isEmpty())
    }

    @Test
    fun `bloquear la guardia con la sesion aun vigente tambien deniega por el control de la cuenta`() {
        val d = despachador()
        guardia.bloquear()
        d.despachar(mensaje, entregar)
        datos.correr()
        principal.correr()
        assertEquals(401, estado(entregadas.single()))
        assertEquals(0, invocaciones)
    }

    @Test
    fun `una cuenta cerrada o inexistente en el proveedor responde 401`() {
        proveedor = { throw CuentaCerradaException() }
        despachador().let { it.despachar(mensaje, entregar); datos.correr(); principal.correr() }
        assertEquals(401, estado(entregadas.single()))
        entregadas.clear()
        proveedor = { null }
        despachador().let { it.despachar(mensaje, entregar); datos.correr(); principal.correr() }
        assertEquals(401, estado(entregadas.single()))
        assertEquals(0, invocaciones)
    }

    @Test
    fun `si el ejecutor rechaza el trabajo se responde 503 con el id de la solicitud`() {
        val rechaza = Executor { throw RejectedExecutionException("lleno") }
        despachador(rechaza).despachar(mensaje, entregar)
        val sobre = Json.leer(entregadas.single()) as Map<*, *>
        assertEquals(503, sobre["estado"].toString().toInt())
        assertEquals("n1", sobre["id"])
    }

    @Test
    fun `un mensaje invalido con la sesion vigente recibe su respuesta de error`() {
        despachador().despachar("esto no es json", entregar)
        datos.correr()
        principal.correr()
        assertTrue(estado(entregadas.single()) in 400..404)
        assertEquals(0, invocaciones)
    }
}
