package com.finsana.app.api

import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.DatosInsuficientesException
import com.finsana.shared.domain.MotivoDato
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class ApiLocalTest {

    // 2026-11-03 12:00 en Mazatlán (19:00 UTC), la fecha de negocio que usan las pruebas del backend.
    private val reloj = Clock.fixed(Instant.parse("2026-11-03T19:00:00Z"), ZoneId.of("America/Mazatlan"))

    private fun solicitud(metodo: String, ruta: String) = Solicitud("n1", metodo, ruta, emptyMap(), null)

    private fun api(vararg extra: Ruta) = ApiLocal(rutasBasicas(reloj, "token-de-prueba") + extra, ControlAbierto)

    private fun cuerpo(r: Respuesta) = r.cuerpo as Map<*, *>

    @Test
    fun `contexto devuelve la fecha y la zona de negocio`() {
        val r = api().manejar(solicitud("GET", "/contexto"))
        assertEquals(200, r.estado)
        assertEquals(mapOf("fechaNegocio" to "2026-11-03", "zonaHoraria" to "America/Mazatlan"), cuerpo(r))
    }

    @Test
    fun `el catalogo coincide con las enumeraciones del nucleo`() {
        val c = cuerpo(api().manejar(solicitud("GET", "/categorias")))
        val categorias = c["categorias"] as List<*>
        assertEquals(CategoriaMovimiento.entries.size, categorias.size)
        assertEquals(mapOf("codigo" to CategoriaMovimiento.VIVIENDA, "tipo" to CategoriaMovimiento.VIVIENDA.tipo, "esencial" to true), categorias.first { (it as Map<*, *>)["codigo"] == CategoriaMovimiento.VIVIENDA })
        assertEquals(3, (c["tiposMovimiento"] as List<*>).size)
        assertEquals(5, (c["tiposActivo"] as List<*>).size)
        assertEquals(6, (c["tiposDeuda"] as List<*>).size)
    }

    @Test
    fun `hay un unico usuario local y un token de compatibilidad`() {
        val yo = cuerpo(api().manejar(solicitud("GET", "/auth/yo")))
        assertEquals(1L, yo["id"])
        assertEquals(UsuarioLocal.NOMBRE, yo["nombre"])
        assertEquals(mapOf("headerName" to "X-XSRF-TOKEN", "token" to "token-de-prueba"), cuerpo(api().manejar(solicitud("GET", "/auth/csrf"))))
        val salir = api().manejar(solicitud("POST", "/auth/logout"))
        assertEquals(204, salir.estado)
        assertNull(salir.textoCuerpo())
    }

    @Test
    fun `registro e inicio de sesion no existen en la app`() {
        assertEquals(404, api().manejar(solicitud("POST", "/auth/registro")).estado)
        assertEquals(404, api().manejar(solicitud("POST", "/auth/login")).estado)
    }

    @Test
    fun `ruta inexistente es 404 y metodo equivocado es 405`() {
        val noExiste = api().manejar(solicitud("GET", "/no-existe"))
        assertEquals(404, noExiste.estado)
        assertEquals("RUTA_NO_ENCONTRADA", cuerpo(noExiste)["codigo"])
        val metodo = api().manejar(solicitud("DELETE", "/contexto"))
        assertEquals(405, metodo.estado)
        assertEquals("METODO_NO_PERMITIDO", cuerpo(metodo)["codigo"])
    }

    @Test
    fun `las plantillas extraen segmentos y exigen que el identificador sea numerico`() {
        val ruta = Ruta("GET", "/cosas/{id}/partes/{mes}") { p -> Respuesta.ok(mapOf("id" to p.parametroLong("id"), "mes" to p.parametros.getValue("mes"))) }
        val a = api(ruta)
        assertEquals(mapOf("id" to 12L, "mes" to "2026-10"), cuerpo(a.manejar(solicitud("GET", "/cosas/12/partes/2026-10"))))
        val malo = a.manejar(solicitud("GET", "/cosas/abc/partes/2026-10"))
        assertEquals(400, malo.estado)
        assertEquals("PARAMETRO_INVALIDO", cuerpo(malo)["codigo"])
        // Un número inexistente (0, negativo) no es un error de forma: lo resuelve el servicio (404), como en el backend.
        assertEquals(200, a.manejar(solicitud("GET", "/cosas/0/partes/2026-10")).estado)
        assertEquals(404, a.manejar(solicitud("GET", "/cosas/12/partes")).estado)
    }

    private fun conFallo(t: Throwable) = api(Ruta("GET", "/falla") { throw t }).manejar(solicitud("GET", "/falla"))

    @Test
    fun `las excepciones del dominio usan los mismos estados y codigos que el backend`() {
        conFallo(RecursoNoEncontradoException("Movimiento")).also {
            assertEquals(404, it.estado); assertEquals("RECURSO_NO_ENCONTRADO", cuerpo(it)["codigo"])
        }
        conFallo(ReglaNegocioException("FECHA_FUTURA", "La fecha es futura")).also {
            assertEquals(422, it.estado); assertEquals("FECHA_FUTURA", cuerpo(it)["codigo"]); assertEquals("La fecha es futura", cuerpo(it)["mensaje"])
        }
        conFallo(ConflictoException("PERIODO_CERRADO", "cerrado")).also {
            assertEquals(409, it.estado); assertEquals("PERIODO_CERRADO", cuerpo(it)["codigo"])
        }
        conFallo(DatosInsuficientesException(listOf(MotivoDato("PERIODO_NO_CERRADO", "abierto")))).also {
            assertEquals(422, it.estado); assertEquals("DATOS_INSUFICIENTES", cuerpo(it)["codigo"])
            assertEquals(listOf(mapOf("campo" to "PERIODO_NO_CERRADO", "mensaje" to "abierto")), cuerpo(it)["detalles"])
        }
    }

    @Test
    fun `los errores de forma usan los codigos 400 del backend`() {
        conFallo(ValidacionFallida(listOf(DetalleError("monto", "es obligatorio")))).also {
            assertEquals(400, it.estado); assertEquals("VALIDACION_FALLIDA", cuerpo(it)["codigo"])
            assertEquals(listOf(mapOf("campo" to "monto", "mensaje" to "es obligatorio")), cuerpo(it)["detalles"])
        }
        conFallo(CuerpoInvalido("El cuerpo de la solicitud no es válido")).also { assertEquals("CUERPO_INVALIDO", cuerpo(it)["codigo"]) }
        conFallo(ParametroInvalido("mes")).also { assertEquals("PARAMETRO_INVALIDO", cuerpo(it)["codigo"]) }
    }

    @Test
    fun `un fallo del motor y un error inesperado son 500 sin exponer el detalle`() {
        conFallo(MotorDifusoException("detalle interno secreto")).also {
            assertEquals(500, it.estado); assertEquals("MOTOR_DIFUSO_FALLO", cuerpo(it)["codigo"])
            assertFalse(it.textoCuerpo()!!.contains("secreto"))
        }
        conFallo(IllegalStateException("clave=abc123 ruta=/data/user/0")).also {
            assertEquals(500, it.estado); assertEquals("ERROR_INTERNO", cuerpo(it)["codigo"])
            assertFalse(it.textoCuerpo()!!.contains("abc123"))
        }
        // Incluso un Error de la JVM termina en una respuesta (no queda ninguna petición sin resolver).
        conFallo(AssertionError("x")).also { assertEquals(500, it.estado) }
        assertTrue(conFallo(StackOverflowError()).estado == 500)
    }
}
