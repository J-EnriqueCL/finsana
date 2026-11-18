package com.finsana.app.sesion

import com.finsana.app.prueba.ConfigSupabase
import com.finsana.app.prueba.DetalleConexion
import com.finsana.app.prueba.ResultadoCierre
import com.finsana.app.prueba.ResultadoRenovacion
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SesionEnMemoria
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.SupabaseAuthPrueba
import com.finsana.app.prueba.TransporteHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** S7: renovación con rotación, y el cliente de Supabase (renovar y cierre remoto de mejor esfuerzo). */
class RenovadorDeSesionTest {

    private val uid = "cccccccc-0000-4000-8000-0000000000a1"

    private class Registro : EstrategiaDeSesion {
        override val persistente = true
        val guardados = mutableListOf<Pair<String, String>>()
        var fallarAlGuardar = false
        var alGuardar: () -> Unit = {}
        override fun guardar(uid: String, refresco: String) {
            alGuardar()
            if (fallarAlGuardar) throw IOException("disco lleno")
            guardados += uid to refresco
        }
        override fun leer(): SesionGuardada? = null
        override fun borrar() = Unit
    }

    private fun sesion(refresco: String? = "viejo") = SesionEnMemoria("acceso-viejo", refresco)

    // ------------------------------------------------------------------------------------------------ renovador
    @Test
    fun `una renovacion guarda el token nuevo y actualiza la sesion en memoria`() {
        val e = Registro()
        val s = sesion()
        val r = RenovadorDeSesion(e).renovar(s, uid) { ResultadoRenovacion.Renovada("acceso-nuevo", "nuevo", uid) }
        assertTrue(r is RenovadorDeSesion.Resultado.Renovada && r.acceso == "acceso-nuevo")
        assertEquals(listOf(uid to "nuevo"), e.guardados)
        assertEquals("acceso-nuevo", s.token())
        assertEquals("nuevo", s.refresco())
    }

    @Test
    fun `el token nuevo se guarda ANTES de usarlo en memoria`() {
        val e = Registro()
        val s = sesion()
        var memoriaAlGuardar: String? = null
        e.alGuardar = { memoriaAlGuardar = s.refresco() }
        RenovadorDeSesion(e).renovar(s, uid) { ResultadoRenovacion.Renovada("a", "nuevo", uid) }
        assertEquals("al guardar, la memoria aun tenia el token anterior", "viejo", memoriaAlGuardar)
        assertEquals("nuevo", s.refresco())
    }

    @Test
    fun `si el disco falla, la sesion de este proceso sigue con los tokens nuevos`() {
        val e = Registro().apply { fallarAlGuardar = true }
        val s = sesion()
        val r = RenovadorDeSesion(e).renovar(s, uid) { ResultadoRenovacion.Renovada("a", "nuevo", uid) }
        assertTrue(r is RenovadorDeSesion.Resultado.Renovada)
        assertEquals("nuevo", s.refresco())
    }

    @Test
    fun `una renovacion con OTRA cuenta no se acepta ni se guarda`() {
        val e = Registro()
        val s = sesion()
        val r = RenovadorDeSesion(e).renovar(s, uid) { ResultadoRenovacion.Renovada("a", "nuevo", "dddddddd-0000-4000-8000-0000000000d4") }
        assertSame(RenovadorDeSesion.Resultado.OtraCuenta, r)
        assertTrue(e.guardados.isEmpty())
        assertEquals("viejo", s.refresco())
    }

    @Test
    fun `un rechazo explicito del servidor invalida la sesion`() {
        val e = Registro()
        assertSame(RenovadorDeSesion.Resultado.Revocada, RenovadorDeSesion(e).renovar(sesion(), uid) { ResultadoRenovacion.Rechazada })
        assertTrue(e.guardados.isEmpty())
    }

    @Test
    fun `sin red o con un fallo temporal la sesion se conserva`() {
        val e = Registro()
        val s = sesion()
        assertSame(RenovadorDeSesion.Resultado.SinRed, RenovadorDeSesion(e).renovar(s, uid) { ResultadoRenovacion.SinConexion(DetalleConexion.CONECTAR) })
        val t = RenovadorDeSesion(e).renovar(s, uid) { ResultadoRenovacion.Temporal(503) }
        assertTrue(t is RenovadorDeSesion.Resultado.Temporal && t.estado == 503)
        assertEquals("viejo", s.refresco())
        assertTrue(e.guardados.isEmpty())
    }

    @Test
    fun `sin token de renovacion no se llama al servidor`() {
        var llamadas = 0
        val r = RenovadorDeSesion(Registro()).renovar(sesion(refresco = null), uid) { llamadas++; ResultadoRenovacion.Rechazada }
        assertSame(RenovadorDeSesion.Resultado.SinRefresco, r)
        assertEquals(0, llamadas)
    }

    @Test
    fun `olvidar la sesion borra los dos tokens de memoria`() {
        val s = sesion()
        s.olvidar()
        assertNull(s.token())
        assertNull(s.refresco())
    }

    @Test
    fun `prueba usa la estrategia solo en memoria que no guarda nada`() {
        assertFalse(SoloEnMemoria.persistente)
        SoloEnMemoria.guardar(uid, "x")
        assertNull(SoloEnMemoria.leer())
    }

    // ------------------------------------------------------------------------------------------------ cliente de Supabase
    private class Transporte(val respuestas: ArrayDeque<Any>) : TransporteHttp {
        val solicitudes = mutableListOf<SolicitudHttp>()
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
            solicitudes += solicitud
            when (val r = respuestas.removeFirst()) {
                is RespuestaHttp -> return r
                is IOException -> throw r
                else -> error("respuesta de prueba no valida")
            }
        }
    }

    private fun cliente(t: TransporteHttp) = SupabaseAuthPrueba(ConfigSupabase("https://abc.supabase.co", "sb_publishable_abcdefghijklmnopqrstuvwxyz"), t)
    private fun ok(acceso: String = "acc2", refresco: String = "ref2", id: String = uid) =
        RespuestaHttp(200, """{"access_token":"$acceso","refresh_token":"$refresco","user":{"id":"$id"}}""")

    @Test
    fun `renovar pide grant_type refresh_token con el token en el cuerpo y la clave publica, sin Authorization`() {
        val t = Transporte(ArrayDeque(listOf(ok())))
        val r = cliente(t).renovar("ref1")
        assertTrue(r is ResultadoRenovacion.Renovada && r.acceso == "acc2" && r.refresco == "ref2" && r.uid == uid)
        val s = t.solicitudes.single()
        assertEquals("https://abc.supabase.co/auth/v1/token?grant_type=refresh_token", s.url)
        assertEquals("POST", s.metodo)
        assertEquals("""{"refresh_token":"ref1"}""", s.cuerpo)
        assertTrue(s.cabeceras.containsKey("apikey"))
        assertFalse(s.cabeceras.containsKey("Authorization"))
    }

    @Test
    fun `solo un rechazo explicito es Rechazada y la red o un 5xx o un 429 no invalidan`() {
        for (estado in listOf(400, 401, 403, 422)) {
            assertSame("estado $estado", ResultadoRenovacion.Rechazada, cliente(Transporte(ArrayDeque(listOf(RespuestaHttp(estado, "{}"))))).renovar("r"))
        }
        for (estado in listOf(429, 500, 502, 503, 302)) {
            assertTrue("estado $estado", cliente(Transporte(ArrayDeque(listOf(RespuestaHttp(estado, "{}"))))).renovar("r") is ResultadoRenovacion.Temporal)
        }
        assertTrue(cliente(Transporte(ArrayDeque(listOf(IOException("sin red"))))).renovar("r") is ResultadoRenovacion.SinConexion)
    }

    @Test
    fun `una respuesta 200 incompleta no cuenta como renovada`() {
        for (cuerpo in listOf("{}", "no es json", """{"access_token":"a"}""", """{"refresh_token":"r"}""", """{"access_token":"","refresh_token":"r"}""")) {
            assertTrue(cuerpo, cliente(Transporte(ArrayDeque(listOf(RespuestaHttp(200, cuerpo))))).renovar("r") is ResultadoRenovacion.Temporal)
        }
    }

    @Test
    fun `un id de usuario que no es UUID se ignora para que el renovador no confie en el`() {
        val r = cliente(Transporte(ArrayDeque(listOf(ok(id = "correo@ejemplo.test"))))).renovar("r") as ResultadoRenovacion.Renovada
        assertNull(r.uid)
    }

    @Test
    fun `el cierre remoto con token de acceso hace un solo logout`() {
        val t = Transporte(ArrayDeque(listOf(RespuestaHttp(204, ""))))
        assertTrue(cliente(t).cerrarSesionRemota("acc", "ref") is ResultadoCierre.Confirmado)
        assertEquals(listOf("https://abc.supabase.co/auth/v1/logout?scope=local"), t.solicitudes.map { it.url })
    }

    @Test
    fun `sin token de acceso, el cierre remoto primero renueva y luego cierra con el acceso nuevo`() {
        val t = Transporte(ArrayDeque(listOf(ok(acceso = "acc-nuevo"), RespuestaHttp(204, ""))))
        assertTrue(cliente(t).cerrarSesionRemota(null, "ref1") is ResultadoCierre.Confirmado)
        assertEquals(2, t.solicitudes.size)
        assertTrue(t.solicitudes[0].url.endsWith("grant_type=refresh_token"))
        assertEquals("Bearer acc-nuevo", t.solicitudes[1].cabeceras["Authorization"])
    }

    @Test
    fun `sin red el cierre remoto de mejor esfuerzo no lanza ni inventa una confirmacion`() {
        assertTrue(cliente(Transporte(ArrayDeque(listOf(IOException("sin red"))))).cerrarSesionRemota(null, "ref1") is ResultadoCierre.NoConfirmado)
        assertTrue(cliente(Transporte(ArrayDeque())).cerrarSesionRemota(null, null) is ResultadoCierre.NoConfirmado)
    }
}
