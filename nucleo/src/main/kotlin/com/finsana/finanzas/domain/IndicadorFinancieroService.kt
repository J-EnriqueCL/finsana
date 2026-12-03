package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Fórmulas de los indicadores. Solo aritmética con BigDecimal: no conoce la base de datos, el motor
 * difuso ni las recomendaciones.
 *
 * Un indicador sin divisor devuelve [Calculo.NoCalculable] con su motivo (nunca 0 ni una división por
 * cero). Los resultados se redondean a [ESCALA] decimales con HALF_UP.
 *
 * Sin estado ni transacciones; en el backend el bean se declara en `ServiciosAnalisisConfig`.
 */
class IndicadorFinancieroService {

    fun calcular(
        flujo: FlujoPeriodo,
        posicion: PosicionPatrimonial,
        referenciaGasto: ReferenciaGasto,
    ): IndicadoresFinancieros = IndicadoresFinancieros(
        tasaExcedente = tasaExcedente(flujo),
        cargaDeuda = cargaDeuda(posicion.cuotasPrevistas, flujo.ingresosNetos),
        coberturaEmergencia = coberturaEmergencia(posicion.reservaEmergencia, referenciaGasto),
        deudaActivos = deudaActivos(posicion),
    )

    /** `excedente / ingresos netos × 100`. Es una tasa de flujo de caja, no ahorro contable ni saldo bancario. */
    fun tasaExcedente(flujo: FlujoPeriodo): Calculo =
        porcentaje(flujo.excedente, flujo.ingresosNetos, MotivoNoCalculo.INGRESOS_NETOS_CERO)

    /** `cuotas previstas / ingresos netos × 100`. Usa cuotas previstas, no los pagos reales del mes. */
    fun cargaDeuda(cuotasPrevistas: BigDecimal, ingresosNetos: BigDecimal): Calculo =
        porcentaje(cuotasPrevistas, ingresosNetos, MotivoNoCalculo.INGRESOS_NETOS_CERO)

    /** `reserva de emergencia / gasto de referencia mensual`, en meses. */
    fun coberturaEmergencia(reservaEmergencia: BigDecimal, referencia: ReferenciaGasto): Calculo = when (referencia) {
        is ReferenciaGasto.NoDisponible -> Calculo.NoCalculable(referencia.motivo)
        is ReferenciaGasto.Disponible ->
            if (referencia.gastoReferenciaMensual.signum() == 0) {
                Calculo.NoCalculable(MotivoNoCalculo.GASTO_REFERENCIA_CERO)
            } else {
                Calculo.Valor(reservaEmergencia.divide(referencia.gastoReferenciaMensual, ESCALA, MODO_REDONDEO))
            }
    }

    /** `pasivos totales / activos totales × 100`. */
    fun deudaActivos(posicion: PosicionPatrimonial): Calculo =
        porcentaje(posicion.pasivosTotales, posicion.activosTotales, MotivoNoCalculo.ACTIVOS_TOTALES_CERO)

    private fun porcentaje(numerador: BigDecimal, divisor: BigDecimal, motivo: MotivoNoCalculo): Calculo =
        if (divisor.signum() == 0) {
            Calculo.NoCalculable(motivo)
        } else {
            Calculo.Valor(numerador.multiply(CIEN).divide(divisor, ESCALA, MODO_REDONDEO))
        }

    companion object {
        const val ESCALA = 2
        private val MODO_REDONDEO = RoundingMode.HALF_UP
        private val CIEN = BigDecimal(100)
    }
}
