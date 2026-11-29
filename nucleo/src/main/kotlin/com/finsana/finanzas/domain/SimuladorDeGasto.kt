package com.finsana.finanzas.domain

import com.finsana.shared.domain.ReglaNegocioException
import java.math.BigDecimal

/** Lo que la simulación da por cierto. Se muestra siempre junto al resultado. */
enum class SupuestoSimulacion(val mensaje: String) {
    SALDOS_ACTUALES("Se parte de los activos líquidos declarados hoy."),
    SIN_OTROS_MOVIMIENTOS("No se suman ingresos, gastos ni pagos de deuda entre hoy y ese mes."),
    PAGO_UNICO("El gasto se paga completo, en un solo pago."),
}

/**
 * Efecto de un gasto hipotético sobre lo líquido. No guarda nada, no toca el periodo, no ejecuta el motor difuso y no es un
 * análisis (los análisis siguen siendo solo de meses cerrados).
 *
 * @property liquidoDespues activos líquidos tras el gasto; **puede ser negativo**, y entonces el gasto no se cubre con lo líquido.
 * @property tocaReserva `true` si lo líquido que queda es menor que la reserva de emergencia marcada.
 * @property avisoFuerte el horizonte supera [ParametrosAsistente.HORIZONTE_AVISO_FUERTE_MESES]: los saldos de hoy pueden no
 *   parecerse a los de ese mes.
 */
data class ResultadoSimulacion(
    val fecha: FechaResuelta,
    val importe: BigDecimal,
    val liquidoActual: BigDecimal,
    val liquidoDespues: BigDecimal,
    val reservaEmergencia: BigDecimal,
    val liquidoNegativo: Boolean,
    val tocaReserva: Boolean,
    val avisoFuerte: Boolean,
    val supuestos: List<SupuestoSimulacion>,
)

class SimuladorDeGasto {

    fun simular(posicion: PosicionPatrimonial, importe: BigDecimal, fecha: FechaResuelta): ResultadoSimulacion {
        if (importe.signum() <= 0) {
            throw ReglaNegocioException("SIMULACION_INVALIDA", "El importe a simular debe ser mayor que cero")
        }
        val despues = posicion.activosLiquidos - importe
        return ResultadoSimulacion(
            fecha = fecha,
            importe = importe,
            liquidoActual = posicion.activosLiquidos,
            liquidoDespues = despues,
            reservaEmergencia = posicion.reservaEmergencia,
            liquidoNegativo = despues.signum() < 0,
            tocaReserva = despues < posicion.reservaEmergencia,
            avisoFuerte = fecha.avisoFuerte,
            supuestos = SupuestoSimulacion.entries.toList(),
        )
    }
}
