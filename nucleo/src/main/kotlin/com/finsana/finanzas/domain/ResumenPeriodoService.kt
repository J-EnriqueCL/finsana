package com.finsana.finanzas.domain

import com.finsana.shared.domain.Transacciones
import java.math.BigDecimal
import java.time.Clock
import java.time.YearMonth

/**
 * Totales de un periodo, calculados al consultar desde los movimientos (única fuente). No se almacenan.
 */
class ResumenPeriodoService(
    private val movimientos: MovimientoRepositorio,
    private val periodos: PeriodoRepositorio,
    private val reloj: Clock,
    private val transacciones: Transacciones,
) {

    fun resumen(usuarioId: Long, mes: YearMonth): ResumenPeriodo = transacciones.lectura("$OPERACION.resumen") {
        val totales = movimientos.totales(usuarioId, mes.atDay(1), mes.plusMonths(1).atDay(1))
        val flujo = flujoDe(totales)
        val estado = periodos.buscar(usuarioId, mes)?.estado ?: EstadoPeriodo.ABIERTO
        ResumenPeriodo(
            mes = mes,
            estado = estado,
            parcial = estado == EstadoPeriodo.ABIERTO || mes >= YearMonth.now(reloj),
            flujo = flujo,
            porCategoria = totales.filter { it.categoria != null }.associate { it.categoria!! to it.total },
            cantidadMovimientos = totales.sumOf { it.cantidad },
        )
    }

    private fun flujoDe(totales: List<TotalMovimientos>): FlujoPeriodo {
        fun suma(tipo: TipoMovimiento): BigDecimal =
            totales.filter { it.tipo == tipo }.fold(BigDecimal.ZERO) { acumulado, t -> acumulado + t.total }
        return FlujoPeriodo(
            ingresosNetos = suma(TipoMovimiento.INGRESO),
            gastosConsumo = suma(TipoMovimiento.GASTO),
            pagosDeudaReales = suma(TipoMovimiento.PAGO_DEUDA),
        )
    }

    private companion object {
        /** Prefijo de los nombres de transacción: el mismo que asignaba `@Transactional` (`clase.método`). */
        val OPERACION: String = ResumenPeriodoService::class.java.name
    }
}
