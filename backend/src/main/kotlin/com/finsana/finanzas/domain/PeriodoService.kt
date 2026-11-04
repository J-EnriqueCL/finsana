package com.finsana.finanzas.domain

import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.ReglaNegocioException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Ciclo de vida de un periodo (mes) y sus saldos declarados.
 *
 * - **Cerrar** solo meses ya terminados. Cerrar bloquea los movimientos del mes y no exige saldos: sin
 *   ellos el periodo queda consultable pero sin datos suficientes para un análisis completo.
 * - **Reabrir** es explícito. Conserva los saldos (y los análisis ya guardados) pero los marca para
 *   reconfirmar: no se usan en un análisis definitivo hasta que el usuario los vuelva a declarar.
 * - **Declarar saldos**: valores que el usuario declara o confirma para una fecha. Los saldos actuales
 *   solo se *ofrecen* como ayuda ([ofrecerSaldosActuales]); nunca se guardan solos como históricos.
 *
 * Todas las operaciones que cambian estado son transaccionales y bloquean la cabecera del mes, la misma
 * fila que bloquean las escrituras de movimientos.
 */
@Service
class PeriodoService(
    private val periodos: PeriodoRepositorio,
    private val saldos: SaldoPeriodoRepositorio,
    private val patrimonio: PosicionPatrimonialRepositorio,
    private val reloj: Clock,
) {

    @Transactional(readOnly = true)
    fun estado(usuarioId: Long, mes: YearMonth): EstadoPeriodo =
        periodos.buscar(usuarioId, mes)?.estado ?: EstadoPeriodo.ABIERTO

    /** Estado, saldos declarados y suficiencia del periodo en una sola lectura. Un mes sin cabecera es ABIERTO. */
    @Transactional(readOnly = true)
    fun consultar(usuarioId: Long, mes: YearMonth): ConsultaPeriodo {
        val periodo = periodos.buscar(usuarioId, mes)
        return ConsultaPeriodo(
            mes = mes,
            estado = periodo?.estado ?: EstadoPeriodo.ABIERTO,
            cerradoEn = periodo?.cerradoEn,
            saldo = saldos.buscar(usuarioId, mes),
            suficiencia = evaluarSuficiencia(usuarioId, mes),
        )
    }

    @Transactional
    fun cerrar(usuarioId: Long, mes: YearMonth): Periodo {
        exigirTerminado(mes)
        val ahora = ahora()
        val periodo = periodos.obtenerOCrearBloqueado(usuarioId, mes, ahora)
        if (periodo.estado == EstadoPeriodo.CERRADO) {
            throw ConflictoException("PERIODO_YA_CERRADO", "El periodo $mes ya está cerrado")
        }
        return periodos.guardarEstado(periodo, EstadoPeriodo.CERRADO, cerradoEn = ahora, ahora = ahora)
    }

    @Transactional
    fun reabrir(usuarioId: Long, mes: YearMonth): Periodo {
        val periodo = periodos.buscarBloqueado(usuarioId, mes)
        if (periodo == null || periodo.estado != EstadoPeriodo.CERRADO) {
            throw ConflictoException("PERIODO_NO_CERRADO", "El periodo $mes no está cerrado")
        }
        saldos.marcarReconfirmacion(periodo)
        return periodos.guardarEstado(periodo, EstadoPeriodo.ABIERTO, cerradoEn = null, ahora = ahora())
    }

    /** Ayuda de captura: saldos actuales, **sin guardar**. Son de hoy, no de ningún cierre pasado. */
    @Transactional(readOnly = true)
    fun ofrecerSaldosActuales(usuarioId: Long): PosicionActual = patrimonio.actual(usuarioId)

    @Transactional
    fun declararSaldos(usuarioId: Long, mes: YearMonth, declaracion: DeclaracionSaldos): SaldoPeriodo {
        exigirTerminado(mes)
        val hoy = LocalDate.now(reloj)
        if (declaracion.fechaSaldo.isBefore(mes.atDay(1)) || declaracion.fechaSaldo.isAfter(hoy)) {
            throw ReglaNegocioException(
                "FECHA_SALDO_INVALIDA",
                "La fecha del saldo debe estar entre ${mes.atDay(1)} y hoy ($hoy)",
            )
        }
        val ahora = ahora()
        val periodo = periodos.obtenerOCrearBloqueado(usuarioId, mes, ahora)
        return saldos.guardar(periodo, declaracion, ahora)
    }

    @Transactional(readOnly = true)
    fun saldos(usuarioId: Long, mes: YearMonth): SaldoPeriodo? = saldos.buscar(usuarioId, mes)

    /**
     * Un análisis definitivo exige: periodo cerrado, saldos declarados, con fecha igual al último día del
     * mes y sin reconfirmación pendiente. Si falta algo, el periodo sigue siendo consultable.
     */
    @Transactional(readOnly = true)
    fun evaluarSuficiencia(usuarioId: Long, mes: YearMonth): SuficienciaPeriodo {
        val periodo = periodos.buscar(usuarioId, mes)
        val saldo = saldos.buscar(usuarioId, mes)
        val motivos = buildList {
            if (periodo?.estado != EstadoPeriodo.CERRADO) add(MotivoInsuficiencia.PERIODO_NO_CERRADO)
            if (saldo == null) {
                add(MotivoInsuficiencia.SALDOS_NO_DECLARADOS)
            } else {
                if (saldo.fechaSaldo != mes.atEndOfMonth()) add(MotivoInsuficiencia.SALDOS_NO_SON_DEL_CIERRE_DEL_MES)
                if (saldo.requiereReconfirmacion) add(MotivoInsuficiencia.SALDOS_REQUIEREN_RECONFIRMACION)
            }
        }
        return if (motivos.isEmpty()) SuficienciaPeriodo.Suficiente(periodo!!, saldo!!) else SuficienciaPeriodo.Insuficiente(motivos)
    }

    private fun ahora(): Instant = Instant.now(reloj)

    private fun exigirTerminado(mes: YearMonth) {
        if (mes >= YearMonth.now(reloj)) {
            throw ConflictoException("PERIODO_NO_TERMINADO", "El periodo $mes aún no termina")
        }
    }
}
