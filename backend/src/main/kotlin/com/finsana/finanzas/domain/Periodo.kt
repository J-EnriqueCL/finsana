package com.finsana.finanzas.domain

import com.finsana.shared.domain.ReglaNegocioException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

enum class EstadoPeriodo { ABIERTO, CERRADO }

/**
 * Cabecera de un mes de un usuario. Solo guarda el estado: los totales se calculan desde los movimientos.
 * `CERRADO` significa que el usuario confirma que la captura del mes está completa; bloquea sus movimientos.
 * Un mes sin fila equivale a `ABIERTO`.
 */
data class Periodo(
    val id: Long,
    val usuarioId: Long,
    val mes: YearMonth,
    val estado: EstadoPeriodo,
    val cerradoEn: Instant?,
)

enum class ProcedenciaSaldos {
    /** El usuario escribió los valores. */
    DECLARADO_USUARIO,

    /** El usuario aceptó explícitamente los valores que el sistema le ofreció como ayuda. */
    CONFIRMADO_USUARIO,
}

/**
 * Saldos y cuotas **declarados** por el usuario para un periodo.
 *
 * @property fechaSaldo fecha a la que corresponden los valores. Para un análisis definitivo debe ser el
 *   último día del mes analizado.
 * @property capturadoEn momento en que el usuario los registró o confirmó (distinto de [fechaSaldo]).
 * @property requiereReconfirmacion `true` tras reabrir el periodo: se conservan, pero no se usan para un
 *   análisis definitivo hasta que se vuelvan a declarar o confirmar.
 * @property gastoEsencialEstimado estimación mensual del usuario; se usa solo si no hay tres meses
 *   anteriores confirmados como completos.
 */
data class SaldoPeriodo(
    val periodoId: Long,
    val fechaSaldo: LocalDate,
    val capturadoEn: Instant,
    val procedencia: ProcedenciaSaldos,
    val posicion: PosicionPatrimonial,
    val gastoEsencialEstimado: BigDecimal?,
    val requiereReconfirmacion: Boolean,
)

/** Lo que el usuario declara o confirma para un periodo. */
data class DeclaracionSaldos(
    val fechaSaldo: LocalDate,
    val procedencia: ProcedenciaSaldos,
    val posicion: PosicionPatrimonial,
    val gastoEsencialEstimado: BigDecimal? = null,
) {
    init {
        if (gastoEsencialEstimado != null && gastoEsencialEstimado.signum() < 0) {
            throw ReglaNegocioException("SALDOS_INVALIDOS", "El gasto esencial estimado no puede ser negativo")
        }
    }
}

/** Vista completa de un periodo para consulta. */
data class ConsultaPeriodo(
    val mes: YearMonth,
    val estado: EstadoPeriodo,
    val cerradoEn: Instant?,
    val saldo: SaldoPeriodo?,
    val suficiencia: SuficienciaPeriodo,
)

enum class MotivoInsuficiencia(val mensaje: String) {
    PERIODO_NO_CERRADO("El periodo sigue abierto: no se calcula un análisis definitivo."),
    SALDOS_NO_DECLARADOS("No hay saldos declarados para este periodo."),
    SALDOS_NO_SON_DEL_CIERRE_DEL_MES("Los saldos declarados no corresponden al último día del mes."),
    SALDOS_REQUIEREN_RECONFIRMACION("El periodo se reabrió: los saldos deben volver a declararse o confirmarse."),
}

/** ¿Hay datos suficientes para un análisis definitivo del periodo? */
sealed interface SuficienciaPeriodo {
    data class Suficiente(val periodo: Periodo, val saldo: SaldoPeriodo) : SuficienciaPeriodo

    /** El periodo puede consultarse y cerrarse, pero no tiene datos suficientes para el análisis completo. */
    data class Insuficiente(val motivos: List<MotivoInsuficiencia>) : SuficienciaPeriodo
}
