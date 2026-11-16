package com.finsana.finanzas.domain

import com.finsana.shared.domain.Transacciones
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** De dónde saldrá (o saldría) el gasto esencial de la referencia. Mismo orden de prioridad que [GastoReferenciaService]. */
enum class FuenteReferencia {
    /** Los tres meses calendario anteriores están cerrados: se usa su promedio de gasto esencial. El estimado se IGNORA. */
    PROMEDIO_TRES_MESES_CERRADOS,

    /** Algún mes anterior no está cerrado y el usuario declaró un estimado para este periodo. */
    ESTIMADO_USUARIO,

    /** Algún mes anterior no está cerrado y todavía no hay estimado: la persona debe indicar su necesidad mensual. */
    FALTA_ESTIMADO,
}

data class MotivoRequisito(val codigo: String, val mensaje: String)

data class GastoBasicoCategoria(val categoria: CategoriaMovimiento, val revision: RevisionGastoBasico, val total: BigDecimal, val cantidad: Long)

/** Gastos de las categorías esenciales del propio mes (solo gastos: nunca ingresos ni pagos de deuda). */
data class GastosBasicosDelMes(val total: BigDecimal, val porCategoria: List<GastoBasicoCategoria>)

data class MesHistorial(val mes: YearMonth, val estado: EstadoPeriodo?)

data class HistorialRequisitos(val meses: List<MesHistorial>, val todosCerrados: Boolean, val promedioEsencial: BigDecimal?)

/**
 * Qué se necesita para analizar un mes y en qué punto está cada requisito. Es SOLO LECTURA: no guarda, no cierra, no reabre,
 * no crea cabeceras ni genera análisis.
 *
 * @property referencia la referencia que usaría el análisis; `null` mientras no haya saldos declarados (no hay cuotas).
 * @property puedeAnalizar `true` solo si [AnalisisService.calcular] no fallaría por datos con los mismos datos guardados.
 * @property motivos por qué no se puede analizar (vacío si se puede). Mismos códigos que el análisis real. Con el mes todavía abierto,
 *   `PERIODO_NO_CERRADO` va primero y, si ya hay saldos válidos, se añaden los motivos que aparecerían al cerrarlo (ingresos en
 *   cero, referencia en cero...), para poder avisar ANTES de cerrar.
 * @property listoParaCerrar el mes ya terminó, sigue abierto y, además de cerrarlo, no le falta nada para poder analizarlo.
 */
data class RequisitosAnalisis(
    val mes: YearMonth,
    val mesTerminado: Boolean,
    val estado: EstadoPeriodo,
    val cerradoEn: Instant?,
    val fechaSaldoEsperada: LocalDate,
    val flujo: FlujoPeriodo,
    val cantidadMovimientos: Long,
    val saldo: SaldoPeriodo?,
    val suficiencia: SuficienciaPeriodo,
    val historial: HistorialRequisitos,
    val gastosBasicosDelMes: GastosBasicosDelMes,
    val fuenteReferencia: FuenteReferencia,
    val referencia: ReferenciaGasto?,
    val puedeAnalizar: Boolean,
    val motivos: List<MotivoRequisito>,
    val listoParaCerrar: Boolean,
)

/**
 * Consulta de requisitos del análisis. Reutiliza los servicios que usa el análisis real (suficiencia del periodo, resumen,
 * referencia de gasto e indicadores) y aplica el MISMO criterio que `AnalisisService.calcular` para decidir si falta algo,
 * de modo que la vista previa y el análisis coincidan con los mismos datos. Las pruebas lo comprueban.
 */
class RequisitosAnalisisService(
    private val periodoService: PeriodoService,
    private val resumenes: ResumenPeriodoService,
    private val gastoReferencia: GastoReferenciaService,
    private val indicadores: IndicadorFinancieroService,
    private val movimientos: MovimientoRepositorio,
    private val reloj: Clock,
    private val transacciones: Transacciones,
) {

    fun consultar(usuarioId: Long, mes: YearMonth): RequisitosAnalisis = transacciones.lectura("$OPERACION.consultar") {
        val consulta = periodoService.consultar(usuarioId, mes)
        val resumen = resumenes.resumen(usuarioId, mes)
        val historial = gastoReferencia.historial(usuarioId, mes)
        val saldo = consulta.saldo

        // Misma secuencia que AnalisisService.calcular: sin periodo cerrado o sin datos de cierre no se calcula nada más.
        val referencia = saldo?.let { gastoReferencia.calcular(usuarioId, mes, it) }
        val insuficiencia = consulta.suficiencia
        // Solo falta cerrar el mes (hay saldos válidos): se pueden evaluar ya los indicadores para avisar antes de cerrar.
        val soloFaltaCierre = insuficiencia is SuficienciaPeriodo.Insuficiente &&
            insuficiencia.motivos.all { it == MotivoInsuficiencia.PERIODO_NO_CERRADO } && saldo != null
        val motivosIndicadores: List<MotivoRequisito> = if (insuficiencia is SuficienciaPeriodo.Suficiente || soloFaltaCierre) {
            val calculados = indicadores.calcular(resumen.flujo, requireNotNull(saldo).posicion, requireNotNull(referencia))
            listOf(calculados.tasaExcedente, calculados.cargaDeuda, calculados.coberturaEmergencia)
                .filterIsInstance<Calculo.NoCalculable>().map { it.motivo }.distinct()
                .map { MotivoRequisito(it.name, it.mensaje) }
        } else {
            emptyList()
        }
        val motivos: List<MotivoRequisito> = when (insuficiencia) {
            is SuficienciaPeriodo.Insuficiente -> insuficiencia.motivos.map { MotivoRequisito(it.name, it.mensaje) } + motivosIndicadores
            is SuficienciaPeriodo.Suficiente -> motivosIndicadores
        }
        val mesTerminado = mes < YearMonth.now(reloj)

        RequisitosAnalisis(
            mes = mes,
            mesTerminado = mesTerminado,
            estado = consulta.estado,
            cerradoEn = consulta.cerradoEn,
            fechaSaldoEsperada = mes.atEndOfMonth(),
            flujo = resumen.flujo,
            cantidadMovimientos = resumen.cantidadMovimientos,
            saldo = saldo,
            suficiencia = consulta.suficiencia,
            historial = HistorialRequisitos(
                meses = historial.meses.map { MesHistorial(it, historial.estados[it]) },
                todosCerrados = historial.todosCerrados,
                promedioEsencial = historial.promedioEsencial,
            ),
            gastosBasicosDelMes = gastosBasicos(usuarioId, mes),
            fuenteReferencia = fuente(historial, saldo),
            referencia = referencia,
            puedeAnalizar = motivos.isEmpty(),
            motivos = motivos,
            listoParaCerrar = mesTerminado && consulta.estado == EstadoPeriodo.ABIERTO &&
                motivos.none { it.codigo != MotivoInsuficiencia.PERIODO_NO_CERRADO.name },
        )
    }

    private fun fuente(historial: GastoReferenciaService.HistorialGasto, saldo: SaldoPeriodo?): FuenteReferencia = when {
        historial.todosCerrados -> FuenteReferencia.PROMEDIO_TRES_MESES_CERRADOS
        saldo?.gastoEsencialEstimado != null -> FuenteReferencia.ESTIMADO_USUARIO
        else -> FuenteReferencia.FALTA_ESTIMADO
    }

    private fun gastosBasicos(usuarioId: Long, mes: YearMonth): GastosBasicosDelMes {
        val filas = movimientos.totales(usuarioId, mes.atDay(1), mes.plusMonths(1).atDay(1))
            .filter { it.tipo == TipoMovimiento.GASTO }
            .mapNotNull { t ->
                val categoria = t.categoria ?: return@mapNotNull null
                val revision = ClasificacionGastos.revision(categoria) ?: return@mapNotNull null
                GastoBasicoCategoria(categoria, revision, t.total, t.cantidad)
            }
            .sortedBy { it.categoria.ordinal }
        return GastosBasicosDelMes(filas.fold(BigDecimal.ZERO) { a, f -> a + f.total }, filas)
    }

    private companion object {
        val OPERACION: String = RequisitosAnalisisService::class.java.name
    }
}
