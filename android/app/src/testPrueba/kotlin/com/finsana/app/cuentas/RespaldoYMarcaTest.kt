package com.finsana.app.cuentas

import com.finsana.app.datos.Migraciones
import com.finsana.app.datos.Respaldo
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

/** PRUEBA AISLADA de compatibilidad con el formato de respaldo (sin habilitar la restauración): la marca de propiedad no forma parte de él. */
class RespaldoYMarcaTest {

    private fun respaldoCon(tablas: Map<String, List<Map<String, Any?>>>, secuencias: Map<String, Long> = emptyMap()): ByteArray =
        Respaldo.serializar(Respaldo.Contenido(tablas, secuencias), Migraciones.VERSION_ACTUAL, Instant.parse("2026-11-03T19:00:00Z"))

    private val esperadas = Respaldo.tablasDe(Migraciones.VERSION_ACTUAL).associateWith { emptyList<Map<String, Any?>>() }

    @Test
    fun `ningun esquema con respaldo incluye la tabla de marca`() {
        for (esquema in 3..Migraciones.VERSION_ACTUAL) assertFalse("esquema $esquema", PropiedadCuenta.TABLA in Respaldo.tablasDe(esquema))
    }

    @Test
    fun `un respaldo valido sin la marca se interpreta`() {
        Respaldo.interpretar(respaldoCon(esperadas))
    }

    @Test
    fun `un respaldo fabricado con la tabla de marca se rechaza`() {
        val fabricado = respaldoCon(esperadas + (PropiedadCuenta.TABLA to listOf(mapOf("id" to 1L, "huella_uid" to "0".repeat(64), "creado_en" to "x"))))
        try { Respaldo.interpretar(fabricado); fail("debía rechazar la tabla inesperada") } catch (e: Respaldo.RespaldoInvalido) { /* esperado */ }
    }

    @Test
    fun `un contador de la tabla de marca en el respaldo se rechaza`() {
        val fabricado = respaldoCon(esperadas, mapOf(PropiedadCuenta.TABLA to 1L))
        try { Respaldo.interpretar(fabricado); fail("debía rechazar el contador desconocido") } catch (e: Respaldo.RespaldoInvalido) { /* esperado */ }
    }
}
