package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.CategoriaMovimiento.ENTRETENIMIENTO
import com.finsana.finanzas.domain.CategoriaMovimiento.NEGOCIO
import com.finsana.finanzas.domain.CategoriaMovimiento.SALARIO
import com.finsana.finanzas.domain.CategoriaMovimiento.VIVIENDA
import com.finsana.finanzas.domain.Fixtures.MEDIODIA_3_NOV_2026
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.periodo
import com.finsana.finanzas.domain.Fixtures.reloj
import com.finsana.finanzas.domain.TipoMovimiento.GASTO
import com.finsana.finanzas.domain.TipoMovimiento.INGRESO
import com.finsana.finanzas.domain.TipoMovimiento.PAGO_DEUDA
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResumenPeriodoServiceTest {

    private val movimientos = mockk<MovimientoRepositorio>()
    private val periodos = mockk<PeriodoRepositorio>()
    private val servicio = ResumenPeriodoService(movimientos, periodos, reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)
    private val usuario = 1L
    private val octubre = YearMonth.of(2026, 10)

    private fun totalesDeOctubre(vararg totales: TotalMovimientos) {
        every { movimientos.totales(usuario, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)) } returns totales.toList()
    }

    @Test
    fun `los conceptos del flujo se mantienen separados y los totales salen de los movimientos`() {
        totalesDeOctubre(
            TotalMovimientos(INGRESO, SALARIO, bd("2500.00"), 1),
            TotalMovimientos(INGRESO, NEGOCIO, bd("500.00"), 2),
            TotalMovimientos(GASTO, VIVIENDA, bd("800.00"), 1),
            TotalMovimientos(GASTO, ENTRETENIMIENTO, bd("700.00"), 4),
            TotalMovimientos(PAGO_DEUDA, null, bd("900.00"), 1),
        )
        every { periodos.buscar(usuario, octubre) } returns null

        val resumen = servicio.resumen(usuario, octubre)

        assertEquals(bd("3000.00"), resumen.flujo.ingresosNetos)
        assertEquals(bd("1500.00"), resumen.flujo.gastosConsumo)
        assertEquals(bd("900.00"), resumen.flujo.pagosDeudaReales)
        assertEquals(bd("2400.00"), resumen.flujo.egresosTotales)
        assertEquals(bd("600.00"), resumen.flujo.excedente)
        assertEquals(9L, resumen.cantidadMovimientos)
    }

    @Test
    fun `un pago de deuda no aumenta el gasto de consumo`() {
        totalesDeOctubre(
            TotalMovimientos(GASTO, VIVIENDA, bd("100.00"), 1),
            TotalMovimientos(PAGO_DEUDA, null, bd("999.00"), 1),
        )
        every { periodos.buscar(usuario, octubre) } returns null

        val flujo = servicio.resumen(usuario, octubre).flujo

        assertEquals(bd("100.00"), flujo.gastosConsumo)
        assertEquals(bd("999.00"), flujo.pagosDeudaReales)
    }

    @Test
    fun `el desglose por categoria excluye los pagos de deuda que no tienen categoria`() {
        totalesDeOctubre(
            TotalMovimientos(GASTO, VIVIENDA, bd("800.00"), 1),
            TotalMovimientos(PAGO_DEUDA, null, bd("900.00"), 1),
        )
        every { periodos.buscar(usuario, octubre) } returns null

        assertEquals(mapOf(VIVIENDA to bd("800.00")), servicio.resumen(usuario, octubre).porCategoria)
    }

    @Test
    fun `un mes sin movimientos tiene todo en cero`() {
        totalesDeOctubre()
        every { periodos.buscar(usuario, octubre) } returns null

        val resumen = servicio.resumen(usuario, octubre)

        assertEquals(0, resumen.flujo.ingresosNetos.signum())
        assertEquals(0, resumen.flujo.excedente.signum())
        assertEquals(0L, resumen.cantidadMovimientos)
    }

    @Test
    fun `un mes terminado y abierto es parcial hasta que se cierre`() {
        totalesDeOctubre()
        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.ABIERTO)
        assertTrue(servicio.resumen(usuario, octubre).parcial)

        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.CERRADO)
        val cerrado = servicio.resumen(usuario, octubre)
        assertFalse(cerrado.parcial)
        assertEquals(EstadoPeriodo.CERRADO, cerrado.estado)
    }

    @Test
    fun `el mes en curso siempre es parcial`() {
        val noviembre = YearMonth.of(2026, 11)
        every { movimientos.totales(usuario, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)) } returns emptyList()
        every { periodos.buscar(usuario, noviembre) } returns null

        assertTrue(servicio.resumen(usuario, noviembre).parcial)
    }
}
