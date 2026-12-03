package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.posicion
import com.finsana.shared.domain.ReglaNegocioException
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SimuladorDeGastoTest {

    private val simulador = SimuladorDeGasto()
    private val hoy = LocalDate.of(2026, 11, 29)
    private fun fecha(meses: Int) = FechaResuelta(YearMonth.from(hoy).plusMonths(meses.toLong()), hoy, meses)

    @Test
    fun `resta el gasto de lo liquido y no toca la reserva si sobra`() {
        // líquidos 10000, reserva 7200: un gasto de 2000 deja 8000, por encima de la reserva.
        val r = simulador.simular(posicion(), bd("2000"), fecha(1))
        assertEquals(bd("10000"), r.liquidoActual)
        assertEquals(bd("8000"), r.liquidoDespues)
        assertFalse(r.liquidoNegativo)
        assertFalse(r.tocaReserva)
    }

    @Test
    fun `avisa cuando el gasto entra en la reserva`() {
        val r = simulador.simular(posicion(), bd("3000"), fecha(1))
        assertEquals(bd("7000"), r.liquidoDespues)
        assertTrue(r.tocaReserva)
        assertFalse(r.liquidoNegativo)
    }

    @Test
    fun `justo en la reserva no la toca`() {
        val r = simulador.simular(posicion(), bd("2800"), fecha(1))
        assertEquals(bd("7200"), r.liquidoDespues)
        assertFalse(r.tocaReserva)
    }

    @Test
    fun `un gasto mayor que lo liquido deja el resultado negativo y lo dice`() {
        val r = simulador.simular(posicion(), bd("12000"), fecha(1))
        assertEquals(bd("-2000"), r.liquidoDespues)
        assertTrue(r.liquidoNegativo)
        assertTrue(r.tocaReserva)
    }

    @Test
    fun `importe cero o negativo se rechaza`() {
        assertFailsWith<ReglaNegocioException> { simulador.simular(posicion(), bd("0"), fecha(1)) }
        assertFailsWith<ReglaNegocioException> { simulador.simular(posicion(), bd("-5"), fecha(1)) }
    }

    @Test
    fun `siempre declara sus supuestos`() {
        val r = simulador.simular(posicion(), bd("100"), fecha(1))
        assertEquals(SupuestoSimulacion.entries.toList(), r.supuestos)
        assertTrue(SupuestoSimulacion.SIN_OTROS_MOVIMIENTOS in r.supuestos)
    }

    @Test
    fun `el aviso fuerte sigue al horizonte`() {
        assertFalse(simulador.simular(posicion(), bd("100"), fecha(2)).avisoFuerte)
        assertTrue(simulador.simular(posicion(), bd("100"), fecha(3)).avisoFuerte)
    }

    @Test
    fun `el resultado no depende del mes mas alla del aviso`() {
        val cerca = simulador.simular(posicion(), bd("2000"), fecha(1))
        val lejos = simulador.simular(posicion(), bd("2000"), fecha(24))
        assertEquals(cerca.liquidoDespues, lejos.liquidoDespues)
    }

    @Test
    fun `no modifica la posicion que recibe`() {
        val p = posicion()
        val copia = p.copy()
        simulador.simular(p, bd("2000"), fecha(1))
        assertEquals(copia, p)
    }
}
