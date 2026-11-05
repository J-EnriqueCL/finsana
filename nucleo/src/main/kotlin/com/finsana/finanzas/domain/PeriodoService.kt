package com.finsana.finanzas.domain

import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.ReglaNegocioException
import com.finsana.shared.domain.Transacciones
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
 * fila que bloquean las escrituras de movimientos. El límite transaccional lo pone [Transacciones].
 */
class PeriodoService(
    private val periodos: PeriodoRepositorio,
    private val saldos: SaldoPeriodoRepositorio,
    private val patrimonio: PosicionPatrimonialRepositorio,
    private val reloj: Clock,
    private val transacciones: Transacciones,
) {

    fun estado(usuarioId: Long, mes: YearMonth): EstadoPeriodo = transacciones.lectura("$OPERACION.estado") {
        periodos.buscar(usuarioId, mes)?.estado ?: EstadoPeriodo.ABIERTO
    }

    /** Estado, saldos declarados y suficiencia del periodo en una sola lectura. Un mes sin cabecera es ABIERTO. */
    fun consultar(usuarioId: Long, mes: YearMonth): ConsultaPeriodo = transacciones.lectura("$OPERACION.consultar") {
        val periodo = periodos.buscar(usuarioId, mes)
        ConsultaPeriodo(
            mes = mes,
            estado = periodo?.estado ?: EstadoPeriodo.ABIERTO,
            cerradoEn = periodo?.cerradoEn,
            saldo = saldos.buscar(usuarioId, mes),
            // Llamada interna: dentro de la misma lectura, sin otra entrada transaccional (como la auto-invocación anterior).
            suficiencia = suficienciaDe(usuarioId, mes),
        )
    }

    fun cerrar(usuarioId: Long, mes: YearMonth): Periodo = transacciones.escritura("$OPERACION.cerrar") {
        exigirTerminado(mes)
        val ahora = ahora()
        val periodo = periodos.obtenerOCrearBloqueado(usuarioId, mes, ahora)
        if (periodo.estado == EstadoPeriodo.CERRADO) {
            throw ConflictoException("PERIODO_YA_CERRADO", "El periodo $mes ya está cerrado")
        }
        periodos.guardarEstado(periodo, EstadoPeriodo.CERRADO, cerradoEn = ahora, ahora = ahora)
    }

    fun reabrir(usuarioId: Long, mes: YearMonth): Periodo = transacciones.escritura("$OPERACION.reabrir") {
        val periodo = periodos.buscarBloqueado(usuarioId, mes)
        if (periodo == null || periodo.estado != EstadoPeriodo.CERRADO) {
            throw ConflictoException("PERIODO_NO_CERRADO", "El periodo $mes no está cerrado")
        }
        saldos.marcarReconfirmacion(periodo)
        periodos.guardarEstado(periodo, EstadoPeriodo.ABIERTO, cerradoEn = null, ahora = ahora())
    }

    /** Ayuda de captura: saldos actuales, **sin guardar**. Son de hoy, no de ningún cierre pasado. */
    fun ofrecerSaldosActuales(usuarioId: Long): PosicionActual = transacciones.lectura("$OPERACION.ofrecerSaldosActuales") {
        patrimonio.actual(usuarioId)
    }

    fun declararSaldos(usuarioId: Long, mes: YearMonth, declaracion: DeclaracionSaldos): SaldoPeriodo =
        transacciones.escritura("$OPERACION.declararSaldos") {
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
            saldos.guardar(periodo, declaracion, ahora)
        }

    fun saldos(usuarioId: Long, mes: YearMonth): SaldoPeriodo? = transacciones.lectura("$OPERACION.saldos") {
        saldos.buscar(usuarioId, mes)
    }

    /**
     * Un análisis definitivo exige: periodo cerrado, saldos declarados, con fecha igual al último día del
     * mes y sin reconfirmación pendiente. Si falta algo, el periodo sigue siendo consultable.
     */
    fun evaluarSuficiencia(usuarioId: Long, mes: YearMonth): SuficienciaPeriodo = transacciones.lectura("$OPERACION.evaluarSuficiencia") {
        suficienciaDe(usuarioId, mes)
    }

    /** Cuerpo de [evaluarSuficiencia], sin límite transaccional propio: lo usan [evaluarSuficiencia] y [consultar]. */
    private fun suficienciaDe(usuarioId: Long, mes: YearMonth): SuficienciaPeriodo {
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

    private companion object {
        /** Prefijo de los nombres de transacción: el mismo que asignaba `@Transactional` (`clase.método`). */
        val OPERACION: String = PeriodoService::class.java.name
    }
}
