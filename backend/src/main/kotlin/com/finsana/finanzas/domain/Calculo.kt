package com.finsana.finanzas.domain

import com.finsana.shared.domain.ReglaNegocioException
import java.math.BigDecimal
import java.time.YearMonth

enum class MotivoNoCalculo(val mensaje: String) {
    INGRESOS_NETOS_CERO("El periodo no tiene ingresos netos registrados."),
    ACTIVOS_TOTALES_CERO("No hay activos registrados."),
    SIN_REFERENCIA_DE_GASTO(
        "No hay tres meses anteriores confirmados como completos ni un gasto esencial estimado por el usuario.",
    ),
    GASTO_REFERENCIA_CERO("El gasto de referencia mensual es cero."),
}

/** Resultado de un indicador: un valor, o `null` explícito con el motivo (nunca 0 ni excepción). */
sealed interface Calculo {
    data class Valor(val valor: BigDecimal) : Calculo

    data class NoCalculable(val motivo: MotivoNoCalculo) : Calculo
}

val Calculo.valorONulo: BigDecimal? get() = (this as? Calculo.Valor)?.valor

/**
 * Flujo de caja de un periodo, calculado desde los movimientos. Conceptos separados:
 * el consumo y los pagos reales de deuda no se mezclan en un campo genérico.
 */
data class FlujoPeriodo(
    val ingresosNetos: BigDecimal,
    val gastosConsumo: BigDecimal,
    val pagosDeudaReales: BigDecimal,
) {
    init {
        if (ingresosNetos.signum() < 0 || gastosConsumo.signum() < 0 || pagosDeudaReales.signum() < 0) {
            throw ReglaNegocioException("FLUJO_INVALIDO", "Los importes del flujo no pueden ser negativos")
        }
    }

    /** `gastosConsumo + pagosDeudaReales`. */
    val egresosTotales: BigDecimal get() = gastosConsumo + pagosDeudaReales

    /** `ingresosNetos − egresosTotales`. Puede ser negativo. */
    val excedente: BigDecimal get() = ingresosNetos - egresosTotales
}

/**
 * Resumen de un mes. Se calcula al consultar; no se almacena.
 *
 * @property parcial `true` si el mes sigue abierto o aún no termina: las cifras son "hasta hoy".
 */
data class ResumenPeriodo(
    val mes: YearMonth,
    val estado: EstadoPeriodo,
    val parcial: Boolean,
    val flujo: FlujoPeriodo,
    val porCategoria: Map<CategoriaMovimiento, BigDecimal>,
    val cantidadMovimientos: Long,
)

enum class MetodoGastoReferencia {
    /** Promedio de los tres meses calendario inmediatamente anteriores, todos confirmados como completos. */
    PROMEDIO_TRES_MESES_CERRADOS,

    /** Estimación mensual declarada por el usuario. */
    ESTIMADO_USUARIO,
}

/**
 * Gasto mensual de referencia para la cobertura de emergencia: gasto esencial + cuotas previstas, como
 * componentes separados.
 */
sealed interface ReferenciaGasto {
    /**
     * @property mesesUtilizados meses de los que sale el promedio; vacío si el método es el estimado.
     */
    data class Disponible(
        val metodo: MetodoGastoReferencia,
        val mesesUtilizados: List<YearMonth>,
        val gastoEsencialMensual: BigDecimal,
        val cuotasPrevistas: BigDecimal,
    ) : ReferenciaGasto {
        val gastoReferenciaMensual: BigDecimal get() = gastoEsencialMensual + cuotasPrevistas
    }

    data class NoDisponible(val motivo: MotivoNoCalculo) : ReferenciaGasto
}

/** Los cuatro indicadores de un periodo. Los tres primeros alimentan el motor difuso. */
data class IndicadoresFinancieros(
    val tasaExcedente: Calculo,
    val cargaDeuda: Calculo,
    val coberturaEmergencia: Calculo,
    val deudaActivos: Calculo,
)
