package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.CategoriaMovimiento.ENTRETENIMIENTO
import com.finsana.finanzas.domain.CategoriaMovimiento.SALARIO
import com.finsana.finanzas.domain.CategoriaMovimiento.VIVIENDA
import com.finsana.finanzas.domain.TipoMovimiento.GASTO
import com.finsana.finanzas.domain.TipoMovimiento.INGRESO
import com.finsana.finanzas.domain.TipoMovimiento.PAGO_DEUDA
import com.finsana.shared.domain.ReglaNegocioException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DatosMovimientoTest {

    private val fecha = LocalDate.of(2026, 10, 15)
    private fun monto(v: String) = BigDecimal(v)

    @Test
    fun `acepta las tres combinaciones validas`() {
        DatosMovimiento(INGRESO, monto("3000"), fecha, categoria = SALARIO)
        DatosMovimiento(GASTO, monto("120.50"), fecha, categoria = VIVIENDA, concepto = "Renta")
        DatosMovimiento(PAGO_DEUDA, monto("900"), fecha, deudaId = 7)
    }

    @Test
    fun `un gasto o ingreso exige una categoria de su mismo tipo`() {
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("10"), fecha) }
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("10"), fecha, categoria = SALARIO) }
        assertThrows<ReglaNegocioException> { DatosMovimiento(INGRESO, monto("10"), fecha, categoria = VIVIENDA) }
    }

    @Test
    fun `un pago de deuda exige deuda y prohibe categoria`() {
        assertThrows<ReglaNegocioException> { DatosMovimiento(PAGO_DEUDA, monto("10"), fecha) }
        assertThrows<ReglaNegocioException> { DatosMovimiento(PAGO_DEUDA, monto("10"), fecha, categoria = VIVIENDA, deudaId = 1) }
    }

    @Test
    fun `solo un pago de deuda puede indicar una deuda`() {
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("10"), fecha, categoria = VIVIENDA, deudaId = 1) }
        assertThrows<ReglaNegocioException> { DatosMovimiento(INGRESO, monto("10"), fecha, categoria = SALARIO, deudaId = 1) }
    }

    @Test
    fun `el monto debe ser positivo, con maximo dos decimales y dentro del maximo`() {
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("0"), fecha, categoria = VIVIENDA) }
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("-5"), fecha, categoria = VIVIENDA) }
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("10.001"), fecha, categoria = VIVIENDA) }
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("1000000000000"), fecha, categoria = VIVIENDA) }
        DatosMovimiento(GASTO, monto("10.10"), fecha, categoria = VIVIENDA)
        DatosMovimiento(GASTO, monto("10.100"), fecha, categoria = VIVIENDA) // ceros finales no cuentan
        DatosMovimiento(GASTO, DatosMovimiento.MONTO_MAXIMO, fecha, categoria = VIVIENDA)
    }

    @Test
    fun `el concepto es opcional pero no puede estar vacio ni exceder 200 caracteres`() {
        DatosMovimiento(GASTO, monto("10"), fecha, categoria = VIVIENDA, concepto = null)
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("10"), fecha, categoria = VIVIENDA, concepto = "  ") }
        assertThrows<ReglaNegocioException> { DatosMovimiento(GASTO, monto("10"), fecha, categoria = VIVIENDA, concepto = "x".repeat(201)) }
        DatosMovimiento(GASTO, monto("10"), fecha, categoria = VIVIENDA, concepto = "x".repeat(200))
    }

    @Test
    fun `el catalogo asigna cada categoria a un unico tipo y marca las esenciales`() {
        assertEquals(setOf(INGRESO), CategoriaMovimiento.deTipo(INGRESO).map { it.tipo }.toSet())
        assertTrue(CategoriaMovimiento.deTipo(PAGO_DEUDA).isEmpty())
        assertTrue(VIVIENDA.esencial)
        assertFalse(ENTRETENIMIENTO.esencial)
    }
}
