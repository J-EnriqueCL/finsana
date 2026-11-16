package com.finsana.finanzas.domain

import com.finsana.shared.domain.Transacciones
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
class GastoReferenciaService(
    private val movimientos: MovimientoRepositorio,
    private val periodos: PeriodoRepositorio,
    private val transacciones: Transacciones,
) {

    /**
     * Lo que el historial permite saber: el estado de los tres meses anteriores y, SOLO si los tres están cerrados, el promedio
     * de gasto esencial. Es la primera parte de [calcular] expuesta tal cual (misma lectura, mismas reglas) para poder mostrar de
     * dónde saldrá la referencia antes de calcularla.
     */
    class HistorialGasto(
        val meses: List<YearMonth>,
        /** Los meses sin cabecera no aparecen: son ausencia de dato. */
        val estados: Map<YearMonth, EstadoPeriodo>,
        /** `null` si algún mes no está cerrado. Un mes cerrado sin gastos esenciales aporta un cero confirmado. */
        val promedioEsencial: BigDecimal?,
    ) {
        val todosCerrados: Boolean get() = promedioEsencial != null
    }

    fun historial(usuarioId: Long, mes: YearMonth): HistorialGasto = transacciones.lectura("$OPERACION.historial") { leerHistorial(usuarioId, mes) }

    private fun leerHistorial(usuarioId: Long, mes: YearMonth): HistorialGasto {
        val anteriores = (MESES_HISTORIAL downTo 1).map { mes.minusMonths(it.toLong()) }
        val estados = periodos.estados(usuarioId, anteriores)
        if (anteriores.any { estados[it] != EstadoPeriodo.CERRADO }) return HistorialGasto(anteriores, estados, null)
        val suma = anteriores.fold(BigDecimal.ZERO) { acumulado, m -> acumulado + gastoEsencialDe(usuarioId, m) }
        return HistorialGasto(anteriores, estados, suma.divide(BigDecimal(MESES_HISTORIAL), 2, RoundingMode.HALF_UP))
    }

    fun calcular(usuarioId: Long, mes: YearMonth, saldo: SaldoPeriodo): ReferenciaGasto = transacciones.lectura("$OPERACION.calcular") {
        val cuotas = saldo.posicion.cuotasPrevistas
        val historial = leerHistorial(usuarioId, mes)

        if (historial.promedioEsencial != null) {
            return@lectura ReferenciaGasto.Disponible(
                metodo = MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS,
                mesesUtilizados = historial.meses,
                gastoEsencialMensual = historial.promedioEsencial,
                cuotasPrevistas = cuotas,
            )
        }

        val estimado = saldo.gastoEsencialEstimado
            ?: return@lectura ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO)
        ReferenciaGasto.Disponible(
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

        /** Prefijo de los nombres de transacción: el mismo que asignaba `@Transactional` (`clase.método`). */
        private val OPERACION: String = GastoReferenciaService::class.java.name
    }
}
