package com.finsana.app.compras

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Criterio 20: el borrado de la cuenta (cliente del servicio, confirmación explícita, datos locales solo si se eligen). */
class BorradoDeCuentaTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    private class Servidor : TransporteHttp {
        var respuesta: () -> RespuestaHttp = { RespuestaHttp(204, "") }
        val solicitudes = mutableListOf<SolicitudHttp>()
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp { solicitudes += solicitud; return respuesta() }
    }

    private val servidor = Servidor()
    private val accesos = mutableListOf<Boolean>()
    private var sesion: String? = "acceso-de-prueba"
    private fun cliente() = ClienteDelServicio("https://abc.supabase.co", "sb_publishable_clave", servidor) { renovar -> accesos += renovar; sesion }

    // ------------------------------------------------------------------------------------------------ cliente del servicio
    @Test
    fun `borrar la cuenta llama a borrar-cuenta con la sesion y un cuerpo vacio, sin correo ni identificadores`() {
        assertTrue(cliente().borrarCuenta() === ResultadoDeBorrado.Borrada)
        val s = servidor.solicitudes.single()
        assertEquals("POST", s.metodo)
        assertEquals("https://abc.supabase.co/functions/v1/borrar-cuenta", s.url)
        assertEquals("{}", s.cuerpo)
        assertEquals("Bearer acceso-de-prueba", s.cabeceras["Authorization"])
        assertEquals("sb_publishable_clave", s.cabeceras["apikey"])
        assertFalse(s.toString().contains("@"))
    }

    @Test
    fun `un 200 tambien cuenta como borrada`() {
        servidor.respuesta = { RespuestaHttp(200, "{}") }
        assertTrue(cliente().borrarCuenta() === ResultadoDeBorrado.Borrada)
    }

    @Test
    fun `un 401 se reintenta una vez con un acceso renovado y un segundo 401 es sin sesion`() {
        var n = 0
        servidor.respuesta = { if (++n == 1) RespuestaHttp(401, "{}") else RespuestaHttp(204, "") }
        assertTrue(cliente().borrarCuenta() === ResultadoDeBorrado.Borrada)
        assertEquals(listOf(false, true), accesos)

        accesos.clear()
        servidor.solicitudes.clear()
        servidor.respuesta = { RespuestaHttp(401, "{}") }
        assertTrue(cliente().borrarCuenta() === ResultadoDeBorrado.SinSesion)
        assertEquals("solo un reintento", 2, servidor.solicitudes.size)
    }

    @Test
    fun `sin sesion utilizable no se llama a nadie`() {
        sesion = null
        assertTrue(cliente().borrarCuenta() === ResultadoDeBorrado.SinSesion)
        assertTrue(servidor.solicitudes.isEmpty())
    }

    @Test
    fun `un fallo de red o un 5xx no es un rechazo ni un borrado`() {
        servidor.respuesta = { throw IOException("sin red") }
        assertTrue(cliente().borrarCuenta() === ResultadoDeBorrado.NoDisponible)
        for (e in listOf(500, 502, 503, 429)) {
            servidor.respuesta = { RespuestaHttp(e, """{"codigo":"NO_SE_PUDO_BORRAR"}""") }
            assertTrue("estado $e", cliente().borrarCuenta() === ResultadoDeBorrado.NoDisponible)
        }
    }

    @Test
    fun `un rechazo trae su codigo fijo y un codigo raro se sustituye`() {
        servidor.respuesta = { RespuestaHttp(409, """{"codigo":"ALGO_FIJO"}""") }
        val r = cliente().borrarCuenta() as ResultadoDeBorrado.Rechazada
        assertEquals("ALGO_FIJO", r.codigo)
        servidor.respuesta = { RespuestaHttp(403, """{"codigo":"con espacios y <html>"}""") }
        assertEquals("RECHAZADA", (cliente().borrarCuenta() as ResultadoDeBorrado.Rechazada).codigo)
    }

    // ------------------------------------------------------------------------------------------------ orden de las operaciones
    @Test
    fun `solo si el servicio confirma se cierra la sesion, y con la eleccion de la persona sobre los datos`() {
        val llamadas = mutableListOf<Boolean>()
        val borrado = BorradoDeCuenta(cliente()) { llamadas += it }

        assertTrue(borrado.borrar(false) === ResultadoDeBorrado.Borrada)
        assertEquals(listOf(false), llamadas)
        assertTrue(borrado.borrar(true) === ResultadoDeBorrado.Borrada)
        assertEquals(listOf(false, true), llamadas)

        llamadas.clear()
        servidor.respuesta = { throw IOException("sin red") }
        assertTrue(borrado.borrar(true) === ResultadoDeBorrado.NoDisponible)
        servidor.respuesta = { RespuestaHttp(409, """{"codigo":"X"}""") }
        assertTrue(borrado.borrar(true) is ResultadoDeBorrado.Rechazada)
        servidor.respuesta = { RespuestaHttp(502, "{}") }
        assertTrue(borrado.borrar(true) === ResultadoDeBorrado.NoDisponible)
        sesion = null
        assertTrue(borrado.borrar(true) === ResultadoDeBorrado.SinSesion)
        assertTrue("si el servicio no confirma NO se cierra la sesion ni se borra nada local", llamadas.isEmpty())
    }

    // ------------------------------------------------------------------------------------------------ ruta POST /cuenta/borrar
    private val avisos = mutableListOf<Boolean>()
    private fun api() = ApiLocal(rutasDeCuenta(BorradoDeCuenta(cliente()) { avisos += it }), ControlAbierto)
    private fun post(cuerpo: Map<String, Any?>?) = api().manejar(Solicitud("n", "POST", "/cuenta/borrar", emptyMap(), cuerpo))

    @Test
    fun `sin confirmacion explicita o sin la eleccion sobre los datos no se llama al servicio`() {
        assertEquals(400, post(null).estado)
        assertEquals(400, post(emptyMap()).estado)
        assertEquals("falta la eleccion sobre los datos", 400, post(mapOf("confirmar" to true)).estado)
        assertEquals("falta confirmar", 400, post(mapOf("borrarDatosLocales" to false)).estado)
        assertEquals(400, post(mapOf("confirmar" to "si", "borrarDatosLocales" to false)).estado)
        assertEquals("campo ajeno", 400, post(mapOf("confirmar" to true, "borrarDatosLocales" to false, "correo" to "a@b.c")).estado)
        val r = post(mapOf("confirmar" to false, "borrarDatosLocales" to true))
        assertEquals(409, r.estado)
        assertEquals("CONFIRMACION_REQUERIDA", (r.cuerpo as Map<*, *>)["codigo"])
        assertTrue("el servicio no recibio nada", servidor.solicitudes.isEmpty())
        assertTrue(avisos.isEmpty())
    }

    @Test
    fun `borrar con confirmacion responde 200, cierra la sesion y dice que pasa con los datos locales`() {
        val conservar = post(mapOf("confirmar" to true, "borrarDatosLocales" to false))
        assertEquals(200, conservar.estado)
        assertEquals(mapOf("borrada" to true, "datosLocales" to "CONSERVADOS"), conservar.cuerpo)
        val borrar = post(mapOf("confirmar" to true, "borrarDatosLocales" to true))
        assertEquals(mapOf("borrada" to true, "datosLocales" to "BORRADOS"), borrar.cuerpo)
        assertEquals(listOf(false, true), avisos)
    }

    @Test
    fun `si el servicio no responde es 503 y no cambia nada, y un rechazo o una sesion vencida son 409`() {
        servidor.respuesta = { throw IOException("sin red") }
        val r = post(mapOf("confirmar" to true, "borrarDatosLocales" to true))
        assertEquals(503, r.estado)
        assertEquals("SERVICIO_NO_DISPONIBLE", (r.cuerpo as Map<*, *>)["codigo"])
        servidor.respuesta = { RespuestaHttp(409, """{"codigo":"NO_PERMITIDO"}""") }
        assertEquals("NO_PERMITIDO", (post(mapOf("confirmar" to true, "borrarDatosLocales" to true)).cuerpo as Map<*, *>)["codigo"])
        sesion = null
        assertEquals("SIN_SESION", (post(mapOf("confirmar" to true, "borrarDatosLocales" to true)).cuerpo as Map<*, *>)["codigo"])
        assertTrue("nada se cierra ni se borra", avisos.isEmpty())
    }

    // ------------------------------------------------------------------------------------------------ datos locales
    private val cuentaA = CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001")
    private val cuentaB = CuentaId.de("bbbbbbbb-0000-4000-8000-000000000002")

    private fun crear(dir: File, nombre: String) = File(dir, nombre).also { it.parentFile.mkdirs(); it.writeText("x") }

    @Test
    fun `borrar los datos locales quita la base y los archivos de ESA cuenta y nada mas`() {
        val bases = carpeta.newFolder("databases")
        val files = carpeta.newFolder("files")
        val cuenta = File(files, "cuenta")
        val nombreA = cuentaA.nombreDeBase()
        val nombreB = cuentaB.nombreDeBase()
        for (sufijo in listOf("", "-journal", "-wal", "-shm")) crear(bases, nombreA + sufijo)
        crear(bases, nombreB)
        crear(bases, "finsana.db")
        crear(cuenta, "derecho/derecho-${cuentaA.huella}.dat")
        crear(cuenta, "oferta/oferta-${cuentaA.huella}.json")
        crear(cuenta, "exportacion/exportacion-${cuentaA.huella}.json")
        crear(cuenta, "derecho/derecho-${cuentaB.huella}.dat")
        crear(files, "sesion/sesion.dat")

        assertTrue(DatosLocalesDeCuenta.borrar(bases, cuenta, cuentaA.huella, nombreA))

        assertEquals("solo quedan las bases ajenas", setOf(nombreB, "finsana.db"), bases.list()!!.toSet())
        assertTrue("lo de la otra cuenta sigue", File(cuenta, "derecho/derecho-${cuentaB.huella}.dat").exists())
        assertTrue("la sesion guardada no es de esta carpeta ni se toca", File(files, "sesion/sesion.dat").exists())
        assertEquals(1, cuenta.walkTopDown().count { it.isFile })
    }

    @Test
    fun `borrar los datos de una cuenta sin archivos no falla y una huella invalida se rechaza`() {
        val vacia = carpeta.newFolder("vacia")
        assertTrue(DatosLocalesDeCuenta.borrar(vacia, File(vacia, "no-existe"), cuentaA.huella, cuentaA.nombreDeBase()))
        var fallo: Throwable? = null
        try { DatosLocalesDeCuenta.borrar(vacia, vacia, "../..", "x") } catch (e: IllegalArgumentException) { fallo = e }
        assertTrue(fallo != null)
        assertNull(vacia.listFiles()?.firstOrNull())
    }
}
