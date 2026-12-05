package com.finsana.finanzas.domain

import com.finsana.shared.domain.Transacciones
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/*
 * Viabilidad de un gasto en un mes futuro (herramienta `viabilidad_gasto`, `docs/asistente-chat.md`): proyección con los meses CERRADOS
 * de la persona y veredicto por reglas fijas. Todo se calcula en el teléfono; no usa el motor difuso, no crea análisis, no guarda nada y
 * no cambia ningún cálculo del modelo financiero.
 */

/**
 * Parámetros de la proyección y el veredicto, aprobados por el titular (2026-12-04). Son académicos: no son parte del modelo
 * financiero ([ParametrosModelo] no cambia) ni una escala validada.
 */
object ParametrosViabilidad {
    /** Con menos meses cerrados consecutivos no hay veredicto. */
    const val MESES_MINIMOS = 3

    /** Desde aquí la confianza puede ser media. */
    const val MESES_CONFIANZA_MEDIA = 6

    /** Desde aquí se compara con el mismo mes de años anteriores y la confianza puede ser alta. */
    const val MESES_COMPARACION_ANUAL = 12

    /** Cuántos meses hacia atrás se leen como máximo (permite dos observaciones del mismo mes). */
    const val MESES_MAXIMOS_DE_HISTORIAL = 24

    /** Una categoría de gasto es «estable» si aparece todos los meses y (máximo − mínimo) no pasa de este porcentaje de su mediana. */
    val TOLERANCIA_GASTO_ESTABLE_PORCENTAJE = BigDecimal(15)

    /** Variación = rango entre cuartiles del excedente mensual (ingresos − gasto) / mediana de ingresos. Hasta aquí es baja. */
    val VARIACION_BAJA = BigDecimal("0.10")

    /** Por encima de aquí es alta y la confianza baja un nivel. */
    val VARIACION_ALTA = BigDecimal("0.25")

    /** «Con ajustes» da por recortable como máximo esta parte del gasto no esencial estimado. */
    val FRACCION_MAXIMA_DE_RECORTE = BigDecimal("0.50")

    /** Con saldos sin actualizar desde hace más días, la confianza baja un nivel. */
    const val DIAS_SALDO_ANTIGUO = 45L
}

/** Lo que el historial dice de un mes. Los pagos de deuda solo se usan para el mes en curso (lo ya pagado). */
data class MesDeHistorial(
    val mes: YearMonth,
    val ingresos: BigDecimal,
    val gastosPorCategoria: Map<CategoriaMovimiento, BigDecimal>,
    val pagosDeuda: BigDecimal,
) {
    val gastos: BigDecimal get() = gastosPorCategoria.values.fold(BigDecimal.ZERO, BigDecimal::add)

    val gastosNoEsenciales: BigDecimal
        get() = gastosPorCategoria.filterKeys { !it.esencial }.values.fold(BigDecimal.ZERO, BigDecimal::add)
}

/**
 * Todo lo que la proyección lee de la persona.
 *
 * @property posicion `null` si no hay saldos declarados.
 * @property saldoDesde fecha del dato de saldos sin actualizar desde hace más tiempo; `null` si no hay saldos.
 * @property cerrados meses CERRADOS consecutivos que terminan en el mes anterior al actual, del más antiguo al más reciente.
 * @property porCerrar de los [ParametrosViabilidad.MESES_MINIMOS] meses anteriores al actual, los que no están cerrados.
 * @property enCurso lo registrado hasta hoy en el mes actual.
 */
data class HistorialParaProyeccion(
    val posicion: PosicionPatrimonial?,
    val saldoDesde: LocalDate?,
    val cerrados: List<MesDeHistorial>,
    val porCerrar: List<YearMonth>,
    val enCurso: MesDeHistorial,
)

/** Fuente de solo lectura del historial. */
fun interface FuenteDeHistorial {
    fun leer(mesActual: YearMonth): HistorialParaProyeccion
}

/**
 * La [FuenteDeHistorial] sobre los repositorios de siempre. Solo lee. Un mes sin cabecera o abierto es ausencia de dato: corta la
 * secuencia y nunca cuenta como cero. Un mes cerrado sin movimientos es un cero confirmado por la persona.
 */
class HistorialDesdeRepositorios(
    private val movimientos: MovimientoRepositorio,
    private val periodos: PeriodoRepositorio,
    private val posiciones: PosicionPatrimonialRepositorio,
    private val usuarioId: Long,
    private val zonaDeNegocio: ZoneId,
    private val transacciones: Transacciones,
) : FuenteDeHistorial {

    override fun leer(mesActual: YearMonth): HistorialParaProyeccion = transacciones.lectura("$OPERACION.leer") {
        val anteriores = (1..ParametrosViabilidad.MESES_MAXIMOS_DE_HISTORIAL).map { mesActual.minusMonths(it.toLong()) }
        val estados = periodos.estados(usuarioId, anteriores)
        val cerrados = anteriores.takeWhile { estados[it] == EstadoPeriodo.CERRADO }.reversed()
        val porCerrar = anteriores.take(ParametrosViabilidad.MESES_MINIMOS).filter { estados[it] != EstadoPeriodo.CERRADO }.reversed()
        val actual = posiciones.actual(usuarioId)
        val desde = actual.actualizadoMasAntiguo
        HistorialParaProyeccion(
            posicion = if (desde == null) null else actual.posicion,
            saldoDesde = desde?.atZone(zonaDeNegocio)?.toLocalDate(),
            cerrados = cerrados.map(::mes),
            porCerrar = porCerrar,
            enCurso = mes(mesActual),
        )
    }

    private fun mes(mes: YearMonth): MesDeHistorial {
        val totales = movimientos.totales(usuarioId, mes.atDay(1), mes.plusMonths(1).atDay(1))
        fun suma(tipo: TipoMovimiento) = totales.filter { it.tipo == tipo }.fold(BigDecimal.ZERO) { a, t -> a + t.total }
        val porCategoria = LinkedHashMap<CategoriaMovimiento, BigDecimal>()
        for (t in totales) {
            val categoria = t.categoria
            if (t.tipo == TipoMovimiento.GASTO && categoria != null) porCategoria.merge(categoria, t.total, BigDecimal::add)
        }
        return MesDeHistorial(mes, suma(TipoMovimiento.INGRESO), porCategoria, suma(TipoMovimiento.PAGO_DEUDA))
    }

    private companion object {
        val OPERACION: String = HistorialDesdeRepositorios::class.java.name
    }
}

enum class VeredictoDeViabilidad { CABE, CABE_CON_AJUSTES, NO_CABE }

/** El orden importa: de menor a mayor. */
enum class ConfianzaDeProyeccion { BAJA, MEDIA, ALTA }

/** Lo que limita la confianza, además del número de meses. */
enum class MotivoDeConfianza { VARIACION_ALTA, SALDO_ANTIGUO, HORIZONTE_LARGO }

/** Lo estimado para un mes, en el escenario típico y en el prudente. */
data class EstimacionDeMes(
    val ingresosTipico: BigDecimal,
    val ingresosPrudente: BigDecimal,
    val gastosTipico: BigDecimal,
    val gastosPrudente: BigDecimal,
    /** Parte del gasto de categorías que se repiten casi igual cada mes (mediana). */
    val gastoEstable: BigDecimal,
    val noEsencialTipico: BigDecimal,
)

/** Lo que la proyección da por cierto. Se muestra siempre junto al resultado. */
enum class SupuestoViabilidad(val mensaje: String) {
    RESERVA_INTOCABLE("Tu reserva de emergencia no se toca."),
    SALDOS_INCLUYEN_LO_REGISTRADO("Tus saldos declarados ya incluyen lo que registraste este mes."),
    RESTO_DEL_MES("De este mes solo se suma lo que falta para llegar a lo estimado."),
    ESCENARIOS("El escenario típico usa los valores centrales de tus meses cerrados; el prudente, ingresos más bajos y gastos más altos."),
    CUOTAS_ACTUALES("Las cuotas de deuda de hoy se mantienen; los pasivos sin cuota no se proyectan."),
    PAGO_UNICO("El gasto se paga completo, en un solo pago y sin crédito."),
}

sealed interface ResultadoViabilidad {
    val fecha: FechaResuelta

    data class SinSaldos(override val fecha: FechaResuelta) : ResultadoViabilidad

    /** Menos de [ParametrosViabilidad.MESES_MINIMOS] meses cerrados consecutivos: no hay proyección ni veredicto. */
    data class HistorialInsuficiente(
        override val fecha: FechaResuelta,
        val mesesCerrados: Int,
        val mesesPorCerrar: List<YearMonth>,
    ) : ResultadoViabilidad

    /** Los meses cerrados no tienen ningún ingreso: falta el dato, no es un cero con el que decidir. */
    data class SinIngresos(override val fecha: FechaResuelta, val mesesCerrados: Int) : ResultadoViabilidad

    /**
     * @property importe `null` si aún no se indicó el costo: entonces no hay [veredicto].
     * @property disponiblePrudente dinero líquido fuera de la reserva más lo estimado hasta el final del mes preguntado; **puede ser
     *   negativo**.
     * @property noEsencialEstimado gasto no esencial estimado hasta ese mes.
     * @property recortable lo máximo que un ajuste podría liberar: [ParametrosViabilidad.FRACCION_MAXIMA_DE_RECORTE] de
     *   [noEsencialEstimado], hacia abajo al centavo.
     */
    data class Proyectada(
        override val fecha: FechaResuelta,
        val importe: BigDecimal?,
        val disponiblePrudente: BigDecimal,
        val disponibleTipico: BigDecimal,
        val noEsencialEstimado: BigDecimal,
        val recortable: BigDecimal,
        val veredicto: VeredictoDeViabilidad?,
        val confianza: ConfianzaDeProyeccion,
        val motivosDeConfianza: List<MotivoDeConfianza>,
        val mesesUsados: Int,
        val desde: YearMonth,
        val hasta: YearMonth,
        val mesPreguntado: EstimacionDeMes,
        val cuotasPrevistas: BigDecimal,
        val saldoDesde: LocalDate,
        val supuestos: List<SupuestoViabilidad>,
    ) : ResultadoViabilidad
}

/** La proyección y el veredicto: aritmética pura sobre un [HistorialParaProyeccion]. Sin estado. */
class EvaluadorDeViabilidad {

    fun evaluar(historial: HistorialParaProyeccion, importe: BigDecimal?, fecha: FechaResuelta): ResultadoViabilidad {
        require(importe == null || importe.signum() > 0) { "El importe debe ser mayor que cero" }
        val posicion = historial.posicion
        val saldoDesde = historial.saldoDesde
        if (posicion == null || saldoDesde == null) return ResultadoViabilidad.SinSaldos(fecha)
        val meses = historial.cerrados
        if (meses.size < ParametrosViabilidad.MESES_MINIMOS) {
            return ResultadoViabilidad.HistorialInsuficiente(fecha, meses.size, historial.porCerrar)
        }
        if (meses.all { it.ingresos.signum() == 0 }) return ResultadoViabilidad.SinIngresos(fecha, meses.size)

        val mesActual = YearMonth.from(fecha.hoy)
        val cuotas = posicion.cuotasPrevistas
        val libre = posicion.activosLiquidos - posicion.reservaEmergencia

        // Lo que falta del mes en curso: lo estimado menos lo ya registrado, nunca menor que cero.
        val actual = estimar(meses, mesActual)
        val yaRegistrado = historial.enCurso
        val cuotasPendientes = falta(cuotas, yaRegistrado.pagosDeuda)
        var prudente = libre + falta(actual.ingresosPrudente, yaRegistrado.ingresos) -
            falta(actual.gastosPrudente, yaRegistrado.gastos) - cuotasPendientes
        var tipico = libre + falta(actual.ingresosTipico, yaRegistrado.ingresos) -
            falta(actual.gastosTipico, yaRegistrado.gastos) - cuotasPendientes
        var noEsencial = falta(actual.noEsencialTipico, yaRegistrado.gastosNoEsenciales)

        for (n in 1..fecha.mesesDesdeHoy) {
            val e = estimar(meses, mesActual.plusMonths(n.toLong()))
            prudente += e.ingresosPrudente - e.gastosPrudente - cuotas
            tipico += e.ingresosTipico - e.gastosTipico - cuotas
            noEsencial += e.noEsencialTipico
        }
        val recortable = (centavos(noEsencial) * ParametrosViabilidad.FRACCION_MAXIMA_DE_RECORTE).setScale(2, RoundingMode.DOWN)

        val veredicto = importe?.let {
            when {
                it <= prudente -> VeredictoDeViabilidad.CABE
                it <= tipico + recortable -> VeredictoDeViabilidad.CABE_CON_AJUSTES
                else -> VeredictoDeViabilidad.NO_CABE
            }
        }
        val (confianza, motivos) = confianza(meses, saldoDesde, fecha)
        return ResultadoViabilidad.Proyectada(
            fecha = fecha,
            importe = importe,
            disponiblePrudente = centavos(prudente),
            disponibleTipico = centavos(tipico),
            noEsencialEstimado = centavos(noEsencial),
            recortable = recortable,
            veredicto = veredicto,
            confianza = confianza,
            motivosDeConfianza = motivos,
            mesesUsados = meses.size,
            desde = meses.first().mes,
            hasta = meses.last().mes,
            mesPreguntado = estimar(meses, fecha.mes),
            cuotasPrevistas = cuotas,
            saldoDesde = saldoDesde,
            supuestos = SupuestoViabilidad.entries.toList(),
        )
    }

    /** Lo estimado para [mes] con los meses cerrados. */
    fun estimar(meses: List<MesDeHistorial>, mes: YearMonth): EstimacionDeMes {
        val estables = meses.flatMap { it.gastosPorCategoria.keys }.distinct().filter { esEstable(meses, it) }
        val porEstable = estables.map { c -> meses.map { it.gastosPorCategoria.getValue(c) } }
        val estableTipico = porEstable.fold(BigDecimal.ZERO) { a, v -> a + mediana(v) }
        val establePrudente = porEstable.fold(BigDecimal.ZERO) { a, v -> a + v.maxOrNull()!! }
        val variable = meses.map { m -> m.gastosPorCategoria.filterKeys { it !in estables }.values.fold(BigDecimal.ZERO, BigDecimal::add) }
        val ingresos = meses.map { it.ingresos }

        var ingresosTipico = mediana(ingresos)
        var ingresosPrudente = cuartil(ingresos, 1)
        var gastosTipico = estableTipico + mediana(variable)
        var gastosPrudente = establePrudente + cuartil(variable, 3)

        // Con un año o más: el mismo mes de años anteriores. Entra siempre en el prudente; en el típico, solo con dos observaciones
        // que se apartan hacia el mismo lado.
        if (meses.size >= ParametrosViabilidad.MESES_COMPARACION_ANUAL) {
            val mismos = meses.filter { it.mes.monthValue == mes.monthValue }
            if (mismos.isNotEmpty()) {
                ingresosPrudente = ingresosPrudente.min(mismos.minOf { it.ingresos })
                gastosPrudente = gastosPrudente.max(mismos.maxOf { it.gastos })
            }
            if (mismos.size >= 2) {
                ingresosTipico = ajustar(ingresosTipico, mismos.map { it.ingresos })
                gastosTipico = ajustar(gastosTipico, mismos.map { it.gastos })
            }
        }
        return EstimacionDeMes(
            ingresosTipico = centavos(ingresosTipico),
            ingresosPrudente = centavos(ingresosPrudente),
            gastosTipico = centavos(gastosTipico),
            gastosPrudente = centavos(gastosPrudente),
            gastoEstable = centavos(estableTipico),
            noEsencialTipico = centavos(mediana(meses.map { it.gastosNoEsenciales }).min(gastosTipico)),
        )
    }

    private fun confianza(
        meses: List<MesDeHistorial>,
        saldoDesde: LocalDate,
        fecha: FechaResuelta,
    ): Pair<ConfianzaDeProyeccion, List<MotivoDeConfianza>> {
        val variacion = variacion(meses)
        var nivel = when {
            meses.size >= ParametrosViabilidad.MESES_COMPARACION_ANUAL && variacion != null && variacion <= ParametrosViabilidad.VARIACION_BAJA ->
                ConfianzaDeProyeccion.ALTA
            meses.size >= ParametrosViabilidad.MESES_CONFIANZA_MEDIA -> ConfianzaDeProyeccion.MEDIA
            else -> ConfianzaDeProyeccion.BAJA
        }
        val motivos = mutableListOf<MotivoDeConfianza>()
        if (variacion == null || variacion > ParametrosViabilidad.VARIACION_ALTA) {
            motivos += MotivoDeConfianza.VARIACION_ALTA
            nivel = bajar(nivel)
        }
        if (saldoDesde.isBefore(fecha.hoy.minusDays(ParametrosViabilidad.DIAS_SALDO_ANTIGUO))) {
            motivos += MotivoDeConfianza.SALDO_ANTIGUO
            nivel = bajar(nivel)
        }
        if (fecha.avisoFuerte) {
            motivos += MotivoDeConfianza.HORIZONTE_LARGO
            nivel = ConfianzaDeProyeccion.BAJA
        }
        return nivel to motivos
    }

    /** `null` si la mediana de ingresos es cero: no se puede medir y se trata como alta. */
    private fun variacion(meses: List<MesDeHistorial>): BigDecimal? {
        val base = mediana(meses.map { it.ingresos })
        if (base.signum() == 0) return null
        val excedentes = meses.map { it.ingresos - it.gastos }
        return (cuartil(excedentes, 3) - cuartil(excedentes, 1)).divide(base, 4, RoundingMode.HALF_UP)
    }

    private fun bajar(c: ConfianzaDeProyeccion) = ConfianzaDeProyeccion.entries[maxOf(0, c.ordinal - 1)]

    private fun esEstable(meses: List<MesDeHistorial>, categoria: CategoriaMovimiento): Boolean {
        val valores = meses.map { it.gastosPorCategoria[categoria] ?: return false }
        if (valores.any { it.signum() == 0 }) return false
        val amplitud = valores.maxOrNull()!! - valores.minOrNull()!!
        return amplitud * BigDecimal(100) <= mediana(valores) * ParametrosViabilidad.TOLERANCIA_GASTO_ESTABLE_PORCENTAJE
    }

    private fun ajustar(tipico: BigDecimal, mismos: List<BigDecimal>): BigDecimal =
        if (mismos.all { it > tipico } || mismos.all { it < tipico }) {
            mismos.fold(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal(mismos.size), 2, RoundingMode.HALF_UP)
        } else {
            tipico
        }

    private fun mediana(valores: List<BigDecimal>) = cuartil(valores, 2)

    /** Cuartil [q] (1, 2 o 3) con interpolación lineal entre las dos observaciones vecinas. */
    private fun cuartil(valores: List<BigDecimal>, q: Int): BigDecimal {
        val v = valores.sorted()
        val posicion = (v.size - 1) * q
        val base = posicion / 4
        val resto = posicion % 4
        if (resto == 0) return v[base]
        return v[base] + (v[base + 1] - v[base]) * BigDecimal(resto).divide(BigDecimal(4))
    }

    private fun falta(estimado: BigDecimal, registrado: BigDecimal): BigDecimal = (estimado - registrado).max(BigDecimal.ZERO)

    private fun centavos(v: BigDecimal): BigDecimal = v.setScale(2, RoundingMode.HALF_UP)
}
