package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.CategoriaMovimiento.ALIMENTACION
import com.finsana.finanzas.domain.CategoriaMovimiento.ENTRETENIMIENTO
import com.finsana.finanzas.domain.CategoriaMovimiento.OTROS_GASTOS
import com.finsana.finanzas.domain.CategoriaMovimiento.SALARIO
import com.finsana.finanzas.domain.CategoriaMovimiento.SERVICIOS
import com.finsana.finanzas.domain.CategoriaMovimiento.VIVIENDA
import com.finsana.finanzas.domain.EstadoPeriodo.ABIERTO
import com.finsana.finanzas.domain.EstadoPeriodo.CERRADO
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.posicion
import com.finsana.finanzas.domain.TipoMovimiento.GASTO
import com.finsana.finanzas.domain.TipoMovimiento.INGRESO
import com.finsana.finanzas.domain.TipoMovimiento.PAGO_DEUDA
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertIs

class GastoReferenciaServiceTest {

    private val movimientos = mockk<MovimientoRepositorio>()
    private val periodos = mockk<PeriodoRepositorio>()
    private val servicio = GastoReferenciaService(movimientos, periodos, TransaccionesDirectas)
    private val usuario = 1L

    private val octubre = YearMonth.of(2026, 10)
    private val julio = YearMonth.of(2026, 7)
    private val agosto = YearMonth.of(2026, 8)
    private val septiembre = YearMonth.of(2026, 9)

    private fun saldoCon(estimado: String?, cuotas: String = "900") = SaldoPeriodo(
        periodoId = 1,
        fechaSaldo = octubre.atEndOfMonth(),
        capturadoEn = Instant.EPOCH,
        procedencia = ProcedenciaSaldos.DECLARADO_USUARIO,
        posicion = posicion(cuotas = cuotas),
        gastoEsencialEstimado = estimado?.let { bd(it) },
        requiereReconfirmacion = false,
    )

    private fun estados(vararg pares: Pair<YearMonth, EstadoPeriodo>) {
        every { periodos.estados(usuario, any()) } returns pares.toMap()
    }

    private fun gastosDe(mes: YearMonth, vararg totales: TotalMovimientos) {
        every { movimientos.totales(usuario, mes.atDay(1), mes.plusMonths(1).atDay(1)) } returns totales.toList()
    }

    @Test
    fun `con tres meses anteriores cerrados usa el promedio de gasto esencial`() {
        estados(julio to CERRADO, agosto to CERRADO, septiembre to CERRADO)
        gastosDe(julio, TotalMovimientos(GASTO, VIVIENDA, bd("1200.00"), 1))
        gastosDe(agosto, TotalMovimientos(GASTO, VIVIENDA, bd("1000.00"), 1))
        gastosDe(septiembre, TotalMovimientos(GASTO, ALIMENTACION, bd("1100.00"), 1))

        val r = assertIs<ReferenciaGasto.Disponible>(servicio.calcular(usuario, octubre, saldoCon(null)))

        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, r.metodo)
        assertEquals(listOf(julio, agosto, septiembre), r.mesesUtilizados)
        assertEquals(bd("1100.00"), r.gastoEsencialMensual)
    }

    @Test
    fun `las cuotas previstas son un componente separado del gasto esencial`() {
        estados(julio to CERRADO, agosto to CERRADO, septiembre to CERRADO)
        gastosDe(julio, TotalMovimientos(GASTO, VIVIENDA, bd("1000.00"), 1))
        gastosDe(agosto, TotalMovimientos(GASTO, VIVIENDA, bd("1000.00"), 1))
        gastosDe(septiembre, TotalMovimientos(GASTO, VIVIENDA, bd("1000.00"), 1))

        val r = assertIs<ReferenciaGasto.Disponible>(servicio.calcular(usuario, octubre, saldoCon(null, cuotas = "900")))

        assertEquals(bd("1000.00"), r.gastoEsencialMensual)
        assertEquals(bd("900"), r.cuotasPrevistas)
        assertEquals(bd("1900.00"), r.gastoReferenciaMensual)
    }

    @Test
    fun `solo cuentan los gastos esenciales y se excluyen ingresos, pagos de deuda y gastos no esenciales`() {
        estados(julio to CERRADO, agosto to CERRADO, septiembre to CERRADO)
        val mezcla = arrayOf(
            TotalMovimientos(GASTO, VIVIENDA, bd("600.00"), 1),
            TotalMovimientos(GASTO, SERVICIOS, bd("300.00"), 1),
            TotalMovimientos(GASTO, ENTRETENIMIENTO, bd("5000.00"), 1),
            TotalMovimientos(GASTO, OTROS_GASTOS, bd("5000.00"), 1),
            TotalMovimientos(INGRESO, SALARIO, bd("9000.00"), 1),
            TotalMovimientos(PAGO_DEUDA, null, bd("9000.00"), 1),
        )
        listOf(julio, agosto, septiembre).forEach { gastosDe(it, *mezcla) }

        val r = assertIs<ReferenciaGasto.Disponible>(servicio.calcular(usuario, octubre, saldoCon(null)))

        assertEquals(bd("900.00"), r.gastoEsencialMensual)
    }

    @Test
    fun `un mes cerrado sin gastos esenciales cuenta como cero confirmado`() {
        estados(julio to CERRADO, agosto to CERRADO, septiembre to CERRADO)
        gastosDe(julio) // cero confirmado
        gastosDe(agosto) // cero confirmado
        gastosDe(septiembre, TotalMovimientos(GASTO, VIVIENDA, bd("300.00"), 1))

        val r = assertIs<ReferenciaGasto.Disponible>(servicio.calcular(usuario, octubre, saldoCon(null)))

        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, r.metodo)
        assertEquals(bd("100.00"), r.gastoEsencialMensual) // (0 + 0 + 300) / 3
    }

    @Test
    fun `el promedio se redondea a dos decimales HALF_UP`() {
        estados(julio to CERRADO, agosto to CERRADO, septiembre to CERRADO)
        gastosDe(julio, TotalMovimientos(GASTO, VIVIENDA, bd("1000.00"), 1))
        gastosDe(agosto, TotalMovimientos(GASTO, VIVIENDA, bd("1000.00"), 1))
        gastosDe(septiembre, TotalMovimientos(GASTO, VIVIENDA, bd("1001.00"), 1))

        val r = assertIs<ReferenciaGasto.Disponible>(servicio.calcular(usuario, octubre, saldoCon(null)))

        assertEquals(bd("1000.33"), r.gastoEsencialMensual) // 3001 / 3 = 1000.333...
    }

    @Test
    fun `un mes anterior abierto no cuenta como cero y se usa el estimado del usuario`() {
        estados(julio to CERRADO, agosto to ABIERTO, septiembre to CERRADO)

        val r = assertIs<ReferenciaGasto.Disponible>(servicio.calcular(usuario, octubre, saldoCon("1500")))

        assertEquals(MetodoGastoReferencia.ESTIMADO_USUARIO, r.metodo)
        assertEquals(emptyList(), r.mesesUtilizados)
        assertEquals(bd("1500.00"), r.gastoEsencialMensual.setScale(2))
        // Al no haber tres meses confirmados no se consulta ningún movimiento.
        verify(exactly = 0) { movimientos.totales(any(), any(), any()) }
    }

    @Test
    fun `un mes anterior sin cabecera es ausencia de dato, no cero`() {
        estados(julio to CERRADO, septiembre to CERRADO) // agosto no tiene fila

        val r = assertIs<ReferenciaGasto.Disponible>(servicio.calcular(usuario, octubre, saldoCon("1500")))

        assertEquals(MetodoGastoReferencia.ESTIMADO_USUARIO, r.metodo)
    }

    @Test
    fun `sin tres meses confirmados ni estimado devuelve el motivo`() {
        estados(septiembre to CERRADO)

        val r = servicio.calcular(usuario, octubre, saldoCon(null))

        assertEquals(ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO), r)
    }

    @Test
    fun `usa exactamente los tres meses calendario inmediatamente anteriores, sin retroceder buscando datos`() {
        // Hay datos en junio, pero agosto (inmediato anterior) esta abierto: no se "salta" hacia atras.
        estados(YearMonth.of(2026, 6) to CERRADO, julio to CERRADO, agosto to ABIERTO, septiembre to CERRADO)

        val r = servicio.calcular(usuario, octubre, saldoCon(null))

        assertEquals(ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO), r)
        verify { periodos.estados(usuario, match { it.toSet() == setOf(julio, agosto, septiembre) }) }
    }

    @Test
    fun `consulta los movimientos con los limites exactos de cada mes`() {
        estados(julio to CERRADO, agosto to CERRADO, septiembre to CERRADO)
        listOf(julio, agosto, septiembre).forEach { gastosDe(it) }

        servicio.calcular(usuario, octubre, saldoCon(null))

        verify { movimientos.totales(usuario, LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1)) }
        verify { movimientos.totales(usuario, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 9, 1)) }
        verify { movimientos.totales(usuario, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 10, 1)) }
    }
}
