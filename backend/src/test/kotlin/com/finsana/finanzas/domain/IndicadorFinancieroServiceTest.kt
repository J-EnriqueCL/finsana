package com.finsana.finanzas.domain

import com.finsana.shared.domain.ReglaNegocioException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertIs

class IndicadorFinancieroServiceTest {

    private val servicio = IndicadorFinancieroService()

    private fun bd(valor: String) = BigDecimal(valor)

    private fun flujo(ingresos: String = "3000", consumo: String = "1500", pagos: String = "900") =
        FlujoPeriodo(bd(ingresos), bd(consumo), bd(pagos))

    private fun posicion(
        totales: String = "100000",
        liquidos: String = "10000",
        inversiones: String = "5000",
        reserva: String = "7200",
        saldoDeudas: String = "20000",
        pasivos: String = "5000",
        cuotas: String = "900",
    ) = PosicionPatrimonial(bd(totales), bd(liquidos), bd(inversiones), bd(reserva), bd(saldoDeudas), bd(pasivos), bd(cuotas))

    private fun referencia(esencial: String = "1200", cuotas: String = "900") = ReferenciaGasto.Disponible(
        metodo = MetodoGastoReferencia.ESTIMADO_USUARIO,
        mesesUtilizados = emptyList(),
        gastoEsencialMensual = bd(esencial),
        cuotasPrevistas = bd(cuotas),
    )

    private fun valor(c: Calculo): BigDecimal = assertIs<Calculo.Valor>(c).valor

    // --- Flujo: conceptos separados

    @Test
    fun `egresos totales suman consumo y pagos reales de deuda, y el excedente los resta del ingreso`() {
        val f = flujo(ingresos = "3000", consumo = "1500", pagos = "900")

        assertEquals(bd("2400"), f.egresosTotales)
        assertEquals(bd("600"), f.excedente)
    }

    @Test
    fun `el excedente puede ser negativo`() {
        assertEquals(bd("-400"), flujo(ingresos = "1000", consumo = "1000", pagos = "400").excedente)
    }

    // --- Tasa de excedente

    @Test
    fun `tasa de excedente incluye los pagos reales de deuda`() {
        // (3000 - 1500 - 900) / 3000 * 100 = 20. Sin pagos de deuda seria 50.
        assertEquals(bd("20.00"), valor(servicio.tasaExcedente(flujo())))
        assertEquals(bd("50.00"), valor(servicio.tasaExcedente(flujo(pagos = "0"))))
    }

    @Test
    fun `tasa de excedente negativa cuando los egresos superan al ingreso`() {
        // (1000 - 1200) / 1000 * 100 = -20
        assertEquals(bd("-20.00"), valor(servicio.tasaExcedente(flujo("1000", "1200", "0"))))
    }

    @Test
    fun `tasa de excedente redondea a dos decimales HALF_UP`() {
        // (3 - 2) / 3 * 100 = 33.333... -> 33.33 ; (3 - 1) / 3 * 100 = 66.666... -> 66.67
        assertEquals(bd("33.33"), valor(servicio.tasaExcedente(flujo("3", "2", "0"))))
        assertEquals(bd("66.67"), valor(servicio.tasaExcedente(flujo("3", "1", "0"))))
    }

    @Test
    fun `tasa de excedente no es calculable sin ingresos y explica el motivo`() {
        val resultado = servicio.tasaExcedente(flujo("0", "100", "0"))

        assertEquals(Calculo.NoCalculable(MotivoNoCalculo.INGRESOS_NETOS_CERO), resultado)
    }

    // --- Carga de deuda

    @Test
    fun `carga de deuda usa cuotas previstas sobre ingresos`() {
        // 900 / 3000 * 100 = 30
        assertEquals(bd("30.00"), valor(servicio.cargaDeuda(bd("900"), bd("3000"))))
    }

    @Test
    fun `carga de deuda puede superar 100`() {
        assertEquals(bd("150.00"), valor(servicio.cargaDeuda(bd("1500"), bd("1000"))))
    }

    @Test
    fun `carga de deuda no depende de los pagos reales del mes`() {
        val sinPagos = servicio.calcular(flujo(pagos = "0"), posicion(cuotas = "900"), referencia())
        val conPagos = servicio.calcular(flujo(pagos = "900"), posicion(cuotas = "900"), referencia())

        assertEquals(sinPagos.cargaDeuda, conPagos.cargaDeuda)
        assertEquals(bd("30.00"), valor(conPagos.cargaDeuda))
    }

    @Test
    fun `carga de deuda no es calculable sin ingresos`() {
        assertEquals(
            Calculo.NoCalculable(MotivoNoCalculo.INGRESOS_NETOS_CERO),
            servicio.cargaDeuda(bd("900"), BigDecimal.ZERO),
        )
    }

    // --- Cobertura de emergencia

    @Test
    fun `cobertura de emergencia es reserva sobre gasto esencial mas cuotas`() {
        // 7200 / (1200 + 900) = 3.4285... -> 3.43
        assertEquals(bd("3.43"), valor(servicio.coberturaEmergencia(bd("7200"), referencia("1200", "900"))))
    }

    @Test
    fun `cobertura de emergencia redondea HALF_UP`() {
        // 2000 / 3000 = 0.6666... -> 0.67
        assertEquals(bd("0.67"), valor(servicio.coberturaEmergencia(bd("2000"), referencia("3000", "0"))))
    }

    @Test
    fun `cobertura de emergencia es cero cuando no hay reserva`() {
        assertEquals(0, BigDecimal.ZERO.compareTo(valor(servicio.coberturaEmergencia(BigDecimal.ZERO, referencia()))))
    }

    @Test
    fun `cobertura de emergencia no es calculable si el gasto de referencia es cero`() {
        assertEquals(
            Calculo.NoCalculable(MotivoNoCalculo.GASTO_REFERENCIA_CERO),
            servicio.coberturaEmergencia(bd("7200"), referencia("0", "0")),
        )
    }

    @Test
    fun `cobertura de emergencia propaga el motivo cuando no hay referencia de gasto`() {
        val sinReferencia = ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO)

        assertEquals(
            Calculo.NoCalculable(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO),
            servicio.coberturaEmergencia(bd("7200"), sinReferencia),
        )
    }

    @Test
    fun `el gasto de referencia separa componentes`() {
        val r = referencia("1200", "900")

        assertEquals(bd("1200"), r.gastoEsencialMensual)
        assertEquals(bd("900"), r.cuotasPrevistas)
        assertEquals(bd("2100"), r.gastoReferenciaMensual)
    }

    @Test
    fun `la referencia conserva metodo y meses utilizados`() {
        val meses = listOf(YearMonth.of(2026, 7), YearMonth.of(2026, 8), YearMonth.of(2026, 9))
        val r = ReferenciaGasto.Disponible(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, meses, bd("1000"), bd("0"))

        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, r.metodo)
        assertEquals(meses, r.mesesUtilizados)
    }

    // --- Deuda sobre activos y patrimonio

    @Test
    fun `deuda sobre activos usa pasivos totales`() {
        // (20000 + 5000) / 100000 * 100 = 25
        assertEquals(bd("25.00"), valor(servicio.deudaActivos(posicion())))
    }

    @Test
    fun `deuda sobre activos no es calculable sin activos`() {
        val sinActivos = posicion(totales = "0", liquidos = "0", inversiones = "0", reserva = "0")

        assertEquals(Calculo.NoCalculable(MotivoNoCalculo.ACTIVOS_TOTALES_CERO), servicio.deudaActivos(sinActivos))
    }

    @Test
    fun `pasivos totales y patrimonio`() {
        val p = posicion(totales = "100000", saldoDeudas = "20000", pasivos = "5000")

        assertEquals(bd("25000"), p.pasivosTotales)
        assertEquals(bd("75000"), p.patrimonio)
    }

    @Test
    fun `el patrimonio puede ser negativo`() {
        val p = posicion(totales = "10000", liquidos = "1000", inversiones = "0", reserva = "0", saldoDeudas = "30000", pasivos = "0")

        assertEquals(bd("-20000"), p.patrimonio)
    }

    // --- calcular(): todos juntos

    @Test
    fun `calcular devuelve los cuatro indicadores`() {
        val i = servicio.calcular(flujo(), posicion(), referencia("1200", "900"))

        assertEquals(bd("20.00"), valor(i.tasaExcedente))
        assertEquals(bd("30.00"), valor(i.cargaDeuda))
        assertEquals(bd("3.43"), valor(i.coberturaEmergencia))
        assertEquals(bd("25.00"), valor(i.deudaActivos))
    }

    @Test
    fun `calcular con todo en cero no lanza excepcion y devuelve cuatro motivos`() {
        val ceros = posicion("0", "0", "0", "0", "0", "0", "0")
        val i = servicio.calcular(flujo("0", "0", "0"), ceros, referencia("0", "0"))

        assertEquals(Calculo.NoCalculable(MotivoNoCalculo.INGRESOS_NETOS_CERO), i.tasaExcedente)
        assertEquals(Calculo.NoCalculable(MotivoNoCalculo.INGRESOS_NETOS_CERO), i.cargaDeuda)
        assertEquals(Calculo.NoCalculable(MotivoNoCalculo.GASTO_REFERENCIA_CERO), i.coberturaEmergencia)
        assertEquals(Calculo.NoCalculable(MotivoNoCalculo.ACTIVOS_TOTALES_CERO), i.deudaActivos)
    }

    // --- Invariantes: el mismo dinero no se cuenta dos veces

    @Test
    fun `la reserva no puede superar a los activos liquidos`() {
        assertThrows<ReglaNegocioException> { posicion(liquidos = "1000", reserva = "1001") }
    }

    @Test
    fun `liquidos e inversiones no pueden sumar mas que los activos totales`() {
        assertThrows<ReglaNegocioException> { posicion(totales = "10000", liquidos = "6000", inversiones = "4001") }
    }

    @Test
    fun `rechaza importes negativos`() {
        assertThrows<ReglaNegocioException> { flujo(ingresos = "-1") }
        assertThrows<ReglaNegocioException> { flujo(consumo = "-1") }
        assertThrows<ReglaNegocioException> { flujo(pagos = "-1") }
        assertThrows<ReglaNegocioException> { posicion(saldoDeudas = "-1") }
    }
}
