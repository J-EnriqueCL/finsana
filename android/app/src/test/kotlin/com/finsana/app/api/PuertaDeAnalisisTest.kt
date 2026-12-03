package com.finsana.app.api

import com.finsana.finanzas.domain.AnalisisService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S5: la puerta de `POST /periodos/{mes}/analisis`. Por omisión SIEMPRE ABIERTA (la app personal y `prueba` no cambian); una puerta cerrada responde
 * antes de tocar el servicio ni los datos. Solo esa ruta tiene puerta.
 */
class PuertaDeAnalisisTest {

    /** Un servicio que NO se puede usar: si la ruta lo llamara, fallaría (no se construye con sus dependencias). */
    private val servicioInutilizable: AnalisisService =
        sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").also { it.isAccessible = true }.get(null).let { u ->
            (u as sun.misc.Unsafe).allocateInstance(AnalisisService::class.java) as AnalisisService
        }

    private fun post(api: ApiLocal, ruta: String = "/periodos/2026-10/analisis") = api.manejar(Solicitud("n1", "POST", ruta, emptyMap(), null))

    @Test
    fun `por omision la puerta esta abierta y la ruta llega al servicio`() {
        // El servicio inutilizable falla al calcular: un 500 (y no un 403) demuestra que se pasó la puerta.
        val r = post(ApiLocal(rutasAnalisis(servicioInutilizable), ControlAbierto))
        assertEquals(500, r.estado)
        assertEquals("ERROR_INTERNO", (r.cuerpo as Map<*, *>)["codigo"])
    }

    @Test
    fun `la puerta siempre abierta es la de valor por omision`() {
        assertEquals(null, PuertaDeAnalisis.SIEMPRE_ABIERTA.verificar())
    }

    @Test
    fun `una puerta cerrada responde 403 sin llegar al servicio`() {
        val cerrada = PuertaDeAnalisis { Respuesta.error(403, "DERECHO_REQUERIDO", "sin derecho") }
        val r = post(ApiLocal(rutasAnalisis(servicioInutilizable, cerrada), ControlAbierto))
        assertEquals(403, r.estado)
        assertEquals("DERECHO_REQUERIDO", (r.cuerpo as Map<*, *>)["codigo"])
    }

    @Test
    fun `la puerta se evalua en cada llamada`() {
        var abierta = false
        val puerta = PuertaDeAnalisis { if (abierta) null else Respuesta.error(403, "DERECHO_REQUERIDO", "sin derecho") }
        val api = ApiLocal(rutasAnalisis(servicioInutilizable, puerta), ControlAbierto)
        assertEquals(403, post(api).estado)
        abierta = true
        assertNotEquals(403, post(api).estado)
        abierta = false
        assertEquals(403, post(api).estado)
    }

    @Test
    fun `una puerta cerrada no afecta a las lecturas de analisis`() {
        val cerrada = PuertaDeAnalisis { Respuesta.error(403, "DERECHO_REQUERIDO", "sin derecho") }
        val api = ApiLocal(rutasAnalisis(servicioInutilizable, cerrada), ControlAbierto)
        // GET no pasa por la puerta: llega al servicio inutilizable (500), nunca 403.
        for (ruta in listOf("/periodos/2026-10/analisis", "/analisis/1")) {
            val r = api.manejar(Solicitud("n1", "GET", ruta, emptyMap(), null))
            assertTrue("$ruta -> ${r.estado}", r.estado != 403)
        }
    }
}
