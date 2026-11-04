package com.finsana.finanzas.domain

import com.finsana.shared.domain.ReglaNegocioException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

enum class TipoMovimiento { INGRESO, GASTO, PAGO_DEUDA }

/**
 * Catálogo fijo de categorías (el MVP no admite categorías propias).
 *
 * [esencial] es una **aproximación del MVP**: marca las categorías que se consideran gasto necesario para
 * estimar la referencia de gasto de emergencia. No es una clasificación contable ni se pide al capturar.
 */
enum class CategoriaMovimiento(val tipo: TipoMovimiento, val esencial: Boolean = false) {
    VIVIENDA(TipoMovimiento.GASTO, esencial = true),
    ALIMENTACION(TipoMovimiento.GASTO, esencial = true),
    TRANSPORTE(TipoMovimiento.GASTO, esencial = true),
    SERVICIOS(TipoMovimiento.GASTO, esencial = true),
    SALUD(TipoMovimiento.GASTO, esencial = true),
    EDUCACION(TipoMovimiento.GASTO, esencial = true),
    ENTRETENIMIENTO(TipoMovimiento.GASTO),
    OTROS_GASTOS(TipoMovimiento.GASTO),
    SALARIO(TipoMovimiento.INGRESO),
    NEGOCIO(TipoMovimiento.INGRESO),
    OTROS_INGRESOS(TipoMovimiento.INGRESO),
    ;

    companion object {
        fun deTipo(tipo: TipoMovimiento): List<CategoriaMovimiento> = entries.filter { it.tipo == tipo }
    }
}

/**
 * Datos de un movimiento ya validados estructuralmente.
 *
 * - `INGRESO` y `GASTO`: requieren categoría de su mismo tipo y no llevan deuda.
 * - `PAGO_DEUDA`: requiere deuda y no lleva categoría. Es un **pago real**, no una cuota prevista, y no
 *   modifica por sí solo el saldo de la deuda.
 * - `GASTO` es consumo pagado con dinero disponible. Las compras a crédito y las transferencias entre
 *   cuentas propias no se modelan en el MVP.
 */
data class DatosMovimiento(
    val tipo: TipoMovimiento,
    val monto: BigDecimal,
    val fecha: LocalDate,
    val categoria: CategoriaMovimiento? = null,
    val deudaId: Long? = null,
    val concepto: String? = null,
) {
    init {
        if (monto.signum() <= 0) {
            throw ReglaNegocioException("MONTO_INVALIDO", "El monto debe ser mayor que cero")
        }
        if (monto.stripTrailingZeros().scale() > 2) {
            throw ReglaNegocioException("MONTO_INVALIDO", "El monto admite como máximo 2 decimales")
        }
        if (monto > MONTO_MAXIMO) {
            throw ReglaNegocioException("MONTO_INVALIDO", "El monto excede el máximo permitido ($MONTO_MAXIMO)")
        }
        when (tipo) {
            TipoMovimiento.PAGO_DEUDA -> {
                if (deudaId == null) {
                    throw ReglaNegocioException("MOVIMIENTO_INVALIDO", "Un pago de deuda requiere indicar la deuda")
                }
                if (categoria != null) {
                    throw ReglaNegocioException("MOVIMIENTO_INVALIDO", "Un pago de deuda no lleva categoría")
                }
            }
            TipoMovimiento.INGRESO, TipoMovimiento.GASTO -> {
                if (categoria == null || categoria.tipo != tipo) {
                    throw ReglaNegocioException("MOVIMIENTO_INVALIDO", "El $tipo requiere una categoría de $tipo")
                }
                if (deudaId != null) {
                    throw ReglaNegocioException("MOVIMIENTO_INVALIDO", "Solo un pago de deuda puede indicar una deuda")
                }
            }
        }
        if (concepto != null && (concepto.isBlank() || concepto.length > LONGITUD_MAXIMA_CONCEPTO)) {
            throw ReglaNegocioException(
                "CONCEPTO_INVALIDO",
                "El concepto, si se indica, no puede estar vacío ni exceder $LONGITUD_MAXIMA_CONCEPTO caracteres",
            )
        }
    }

    companion object {
        /** Máximo representable en NUMERIC(14,2). */
        val MONTO_MAXIMO = BigDecimal("999999999999.99")
        const val LONGITUD_MAXIMA_CONCEPTO = 200
    }
}

data class Movimiento(
    val id: Long,
    val usuarioId: Long,
    val datos: DatosMovimiento,
    val creadoEn: Instant,
    val actualizadoEn: Instant,
)

data class FiltroMovimientos(
    val mes: YearMonth? = null,
    val tipo: TipoMovimiento? = null,
    val categoria: CategoriaMovimiento? = null,
)

/** Página de resultados; `pagina` empieza en 0. */
data class Pagina<T>(val elementos: List<T>, val total: Long, val pagina: Int, val tamano: Int)

/**
 * Totales por tipo de TODO el conjunto filtrado (no solo de la página consultada). No incluye excedente:
 * bajo un filtro por categoría o tipo no tendría sentido. El excedente es del periodo completo.
 */
data class ResumenFiltrado(
    val ingresosNetos: BigDecimal,
    val gastosConsumo: BigDecimal,
    val pagosDeudaReales: BigDecimal,
    val cantidad: Long,
)

/** Página de movimientos junto con el resumen de todo el conjunto filtrado. */
data class ConsultaMovimientos(val pagina: Pagina<Movimiento>, val resumen: ResumenFiltrado)

/** Suma de movimientos agrupada por tipo y categoría (la categoría es nula en los pagos de deuda). */
data class TotalMovimientos(
    val tipo: TipoMovimiento,
    val categoria: CategoriaMovimiento?,
    val total: BigDecimal,
    val cantidad: Long,
)
