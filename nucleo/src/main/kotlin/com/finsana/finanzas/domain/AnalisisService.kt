package com.finsana.finanzas.domain

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.DatosInsuficientesException
import com.finsana.shared.domain.MotivoDato
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import com.finsana.shared.domain.Transacciones
import java.time.Clock
import java.time.Instant
import java.time.YearMonth

/**
 * Caso de uso del análisis financiero difuso de un periodo CERRADO. Integra, sin duplicar su lógica, los servicios
 * de periodos y saldos, resumen de movimientos, gasto de referencia, indicadores y motor difuso, y persiste una
 * fotografía inmutable con sus recomendaciones.
 *
 * **Consistencia (protocolo de bloqueo).** Todas las escrituras que afectan a un mes (crear, editar o borrar
 * movimientos, cerrar, reabrir y declarar saldos) toman un bloqueo de escritura sobre la cabecera de ese mes. Este
 * servicio toma esos mismos bloqueos sobre los TRES meses anteriores y el analizado, **en orden cronológico
 * ascendente** (el mismo orden que usan las operaciones que tocan dos meses), ANTES de leer nada, y los conserva
 * hasta confirmar la transacción. Mientras tanto nadie puede cambiar el estado, los movimientos ni los saldos de
 * esos meses, así que todas las lecturas describen el mismo estado aunque cada consulta vea su propia versión
 * (`READ COMMITTED`). El análisis NO lee los saldos vivos (activos, deudas, pasivos): solo los declarados del periodo.
 *
 * Las cabeceras de los tres meses anteriores se **crean** si no existen y luego se bloquean: `FOR NO KEY UPDATE` no
 * bloquea una fila ausente, y sin la fila un cierre concurrente de ese mes podría colarse entre la lectura de su
 * estado y la de sus movimientos. Una cabecera recién creada está ABIERTA, equivalente a su ausencia.
 *
 * Esto reduce los bloqueos cruzados, pero no los descarta: si PostgreSQL detecta uno, aborta una transacción y la
 * API responde 409 para reintentar.
 *
 * El límite transaccional lo pone [Transacciones]: `calcular` en una escritura y las consultas en lecturas; los servicios
 * de periodo, resumen y gasto de referencia se unen a la transacción de `calcular`.
 */
class AnalisisService(
    private val periodos: PeriodoRepositorio,
    private val periodoService: PeriodoService,
    private val resumenes: ResumenPeriodoService,
    private val gastoReferencia: GastoReferenciaService,
    private val indicadores: IndicadorFinancieroService,
    private val motor: MotorDifusoService,
    private val recomendaciones: GeneradorRecomendaciones,
    private val repositorio: AnalisisRepositorio,
    private val reloj: Clock,
    private val transacciones: Transacciones,
) {

    /**
     * Calcula y guarda un análisis nuevo (cada llamada crea una evaluación distinta con su propio id).
     *
     * @throws ConflictoException `ANALISIS_PERIODO_ABIERTO` si el periodo no está cerrado (operación no permitida
     *   por estado).
     * @throws DatosInsuficientesException si falta algún dato para evaluar.
     * @throws com.finsana.difuso.domain.MotorDifusoException si falla el motor (nada se guarda).
     */
    fun calcular(usuarioId: Long, mes: YearMonth): AnalisisFinanciero = transacciones.escritura("$OPERACION.calcular") {
        exigirTerminadoYCerrado(usuarioId, mes) // salida temprana sin crear filas ni bloquear

        val ahora = Instant.now(reloj)
        val periodo = bloquearVentana(usuarioId, mes, ahora)
        if (periodo.estado != EstadoPeriodo.CERRADO) throw periodoAbierto(mes) // se revalida ya con los bloqueos

        val suficiente = when (val suficiencia = periodoService.evaluarSuficiencia(usuarioId, mes)) {
            is SuficienciaPeriodo.Suficiente -> suficiencia
            is SuficienciaPeriodo.Insuficiente ->
                throw DatosInsuficientesException(suficiencia.motivos.map { MotivoDato(it.name, it.mensaje) })
        }
        val saldo = suficiente.saldo
        val posicion = saldo.posicion
        val flujo = resumenes.resumen(usuarioId, mes).flujo
        val referencia = gastoReferencia.calcular(usuarioId, mes, saldo)
        val calculados = indicadores.calcular(flujo, posicion, referencia)

        val tasa = calculados.tasaExcedente
        val carga = calculados.cargaDeuda
        val cobertura = calculados.coberturaEmergencia
        val noCalculables = listOf(tasa, carga, cobertura).filterIsInstance<Calculo.NoCalculable>().map { it.motivo }.distinct()
        if (noCalculables.isNotEmpty() || referencia !is ReferenciaGasto.Disponible) {
            throw DatosInsuficientesException(noCalculables.map { MotivoDato(it.name, it.mensaje) })
        }
        val tasaValor = (tasa as Calculo.Valor).valor
        val cargaValor = (carga as Calculo.Valor).valor
        val coberturaValor = (cobertura as Calculo.Valor).valor

        val resultado = motor.evaluar(EntradaDifusa(tasaValor.toDouble(), cargaValor.toDouble(), coberturaValor.toDouble()))

        val saludMostrada = ParametrosModelo.puntajeMostrado(resultado.saludFinanciera)
        val riesgoMostrado = ParametrosModelo.puntajeMostrado(resultado.riesgoFinanciero)
        val salud = PuntajeGuardado(saludMostrada, ParametrosModelo.puntajeOriginal(resultado.saludFinanciera), Niveles.salud(saludMostrada))
        val riesgo = PuntajeGuardado(riesgoMostrado, ParametrosModelo.puntajeOriginal(resultado.riesgoFinanciero), Niveles.riesgo(riesgoMostrado))

        val deudaActivos = calculados.deudaActivos
        val guardados = IndicadoresGuardados(
            tasaExcedente = tasaValor,
            cargaDeuda = cargaValor,
            coberturaEmergencia = coberturaValor,
            deudaActivos = (deudaActivos as? Calculo.Valor)?.valor,
            deudaActivosMotivo = (deudaActivos as? Calculo.NoCalculable)?.motivo,
        )
        val usada = ReferenciaUsada(
            metodo = referencia.metodo,
            mesesUtilizados = referencia.mesesUtilizados,
            gastoEsencialMensual = referencia.gastoEsencialMensual,
            cuotasPrevistas = referencia.cuotasPrevistas,
            gastoReferenciaMensual = referencia.gastoReferenciaMensual,
        )
        val recs = recomendaciones.generar(EntradasRecomendacion(flujo, posicion, usada, guardados, salud.nivel, riesgo.nivel))

        val nuevo = NuevoAnalisis(
            periodo = mes,
            creadoEn = ahora,
            versionModelo = VersionModelo.completa,
            huellaModelo = motor.huellaModelo,
            periodoCerradoEn = periodo.cerradoEn ?: throw IllegalStateException("Un periodo CERRADO debe tener cerradoEn"),
            saldos = OrigenSaldos(saldo.fechaSaldo, saldo.capturadoEn, saldo.procedencia),
            flujo = flujo,
            posicion = posicion,
            referencia = usada,
            indicadores = guardados,
            entradasEvaluadas = resultado.entradaEvaluada,
            salud = salud,
            riesgo = riesgo,
            traza = resultado.reglasActivadas,
            recomendaciones = recs,
        )
        repositorio.guardar(usuarioId, nuevo)
    }

    fun obtener(usuarioId: Long, id: Long): AnalisisFinanciero = transacciones.lectura("$OPERACION.obtener") {
        repositorio.buscar(usuarioId, id) ?: throw RecursoNoEncontradoException("Análisis")
    }

    fun listar(usuarioId: Long, mes: YearMonth, pagina: Int = 0, tamano: Int = TAMANO_POR_DEFECTO): Pagina<AnalisisFinanciero> =
        transacciones.lectura("$OPERACION.listar") {
            if (pagina < 0 || tamano !in 1..TAMANO_MAXIMO) {
                throw ReglaNegocioException("PAGINACION_INVALIDA", "pagina >= 0 y tamano entre 1 y $TAMANO_MAXIMO")
            }
            repositorio.listar(usuarioId, mes, pagina, tamano)
        }

    private fun exigirTerminadoYCerrado(usuarioId: Long, mes: YearMonth) {
        if (mes >= YearMonth.now(reloj) || periodos.buscar(usuarioId, mes)?.estado != EstadoPeriodo.CERRADO) {
            throw periodoAbierto(mes)
        }
    }

    /**
     * Toma, en orden cronológico ascendente, el bloqueo de los 3 meses anteriores (creando la cabecera si falta) y
     * del analizado. Devuelve la cabecera bloqueada del mes analizado.
     */
    private fun bloquearVentana(usuarioId: Long, mes: YearMonth, ahora: Instant): Periodo {
        (GastoReferenciaService.MESES_HISTORIAL downTo 1).map { mes.minusMonths(it.toLong()) }.forEach {
            periodos.obtenerOCrearBloqueado(usuarioId, it, ahora)
        }
        return periodos.obtenerOCrearBloqueado(usuarioId, mes, ahora)
    }

    private fun periodoAbierto(mes: YearMonth) = ConflictoException(
        "ANALISIS_PERIODO_ABIERTO",
        "El periodo $mes no está cerrado: cierra el mes para calcular un análisis definitivo",
    )

    companion object {
        const val TAMANO_POR_DEFECTO = 20
        const val TAMANO_MAXIMO = 100

        /** Prefijo de los nombres de transacción: el mismo que asignaba `@Transactional` (`clase.método`). */
        private val OPERACION: String = AnalisisService::class.java.name
    }
}
