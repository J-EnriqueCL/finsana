package com.finsana.finanzas.domain

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth

/**
 * Gasto mensual de referencia para medir la cobertura de emergencia:
 * `gasto esencial mensual + cuotas previstas` (componentes separados).
 *
 * **Método del gasto esencial**
 * 1. Se toman los **tres meses calendario inmediatamente anteriores** al periodo analizado.
 * 2. Solo se usa el promedio si los tres están `CERRADO` (el usuario confirmó que su captura está completa).
 *    Un mes cerrado sin gastos esenciales cuenta como cero confirmado. Un mes abierto o sin cabecera NO
 *    cuenta como cero: es ausencia de dato.
 * 3. Si falta alguno, se usa el gasto esencial estimado que el usuario declaró para el periodo.
 * 4. Si tampoco hay estimado, no se calcula y se devuelve el motivo.
 *
 * "Esencial" depende de [CategoriaMovimiento.esencial], una aproximación del MVP.
 */
@Service
class GastoReferenciaService(
    private val movimientos: MovimientoRepositorio,
    private val periodos: PeriodoRepositorio,
) {

    @Transactional(readOnly = true)
    fun calcular(usuarioId: Long, mes: YearMonth, saldo: SaldoPeriodo): ReferenciaGasto {
        val cuotas = saldo.posicion.cuotasPrevistas
        val anteriores = (MESES_HISTORIAL downTo 1).map { mes.minusMonths(it.toLong()) }
        val estados = periodos.estados(usuarioId, anteriores)

        if (anteriores.all { estados[it] == EstadoPeriodo.CERRADO }) {
            val suma = anteriores.fold(BigDecimal.ZERO) { acumulado, m -> acumulado + gastoEsencialDe(usuarioId, m) }
            val promedio = suma.divide(BigDecimal(MESES_HISTORIAL), 2, RoundingMode.HALF_UP)
            return ReferenciaGasto.Disponible(
                metodo = MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS,
                mesesUtilizados = anteriores,
                gastoEsencialMensual = promedio,
                cuotasPrevistas = cuotas,
            )
        }

        val estimado = saldo.gastoEsencialEstimado
            ?: return ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO)
        return ReferenciaGasto.Disponible(
            metodo = MetodoGastoReferencia.ESTIMADO_USUARIO,
            mesesUtilizados = emptyList(),
            gastoEsencialMensual = estimado,
            cuotasPrevistas = cuotas,
        )
    }

    private fun gastoEsencialDe(usuarioId: Long, mes: YearMonth): BigDecimal =
        movimientos.totales(usuarioId, mes.atDay(1), mes.plusMonths(1).atDay(1))
            .filter { it.tipo == TipoMovimiento.GASTO && it.categoria?.esencial == true }
            .fold(BigDecimal.ZERO) { acumulado, t -> acumulado + t.total }

    companion object {
        const val MESES_HISTORIAL = 3
    }
}
