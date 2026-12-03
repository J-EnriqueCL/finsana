package com.finsana.finanzas.domain

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.difuso.domain.ReglaActivada
import com.finsana.difuso.domain.ResultadoDifuso
import com.finsana.finanzas.domain.Fixtures.MEDIODIA_3_NOV_2026
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.periodo
import com.finsana.finanzas.domain.Fixtures.posicion
import com.finsana.finanzas.domain.Fixtures.reloj
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.DatosInsuficientesException
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnalisisServiceTest {

    private val periodos = mockk<PeriodoRepositorio>()
    private val periodoService = mockk<PeriodoService>()
    private val resumenes = mockk<ResumenPeriodoService>()
    private val gastoReferencia = mockk<GastoReferenciaService>()
    private val motor = mockk<MotorDifusoService>()
    private val repositorio = mockk<AnalisisRepositorio>()
    private val ahora = Instant.parse(MEDIODIA_3_NOV_2026)
    private val usuario = 1L

    private val julio = YearMonth.of(2026, 7)
    private val agosto = YearMonth.of(2026, 8)
    private val septiembre = YearMonth.of(2026, 9)
    private val octubre = YearMonth.of(2026, 10)

    private val servicio = AnalisisService(
        periodos, periodoService, resumenes, gastoReferencia, IndicadorFinancieroService(), motor,
        GeneradorRecomendacionesPorReglas(), repositorio, reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas,
    )

    private val guardado = slot<NuevoAnalisis>()

    private fun saldo(pos: PosicionPatrimonial = posicion(cuotas = "900"), fecha: LocalDate = octubre.atEndOfMonth()) = SaldoPeriodo(
        10, fecha, Instant.parse("2026-11-03T18:00:00Z"), ProcedenciaSaldos.CONFIRMADO_USUARIO, pos, null, false,
    )

    private fun referencia(esencial: String = "1100", cuotas: String = "900") = ReferenciaGasto.Disponible(
        MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, listOf(julio, agosto, septiembre), bd(esencial), bd(cuotas),
    )

    private fun flujo(ingresos: String = "3000", consumo: String = "1500", pagos: String = "900") = FlujoPeriodo(bd(ingresos), bd(consumo), bd(pagos))

    /** Prepara un periodo válido; los parámetros permiten variar cada pieza. */
    private fun periodoValido(
        flujo: FlujoPeriodo = flujo(), saldo: SaldoPeriodo = saldo(), referencia: ReferenciaGasto = referencia(),
        suficiencia: SuficienciaPeriodo? = null,
    ) {
        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.CERRADO)
        every { periodos.obtenerOCrearBloqueado(usuario, any(), ahora) } answers { periodo(secondArg(), EstadoPeriodo.CERRADO) }
        every { periodoService.evaluarSuficiencia(usuario, octubre) } returns (
            suficiencia ?: SuficienciaPeriodo.Suficiente(periodo(octubre, EstadoPeriodo.CERRADO), saldo)
            )
        every { resumenes.resumen(usuario, octubre) } returns ResumenPeriodo(octubre, EstadoPeriodo.CERRADO, false, flujo, emptyMap(), 5)
        every { gastoReferencia.calcular(usuario, octubre, any()) } returns referencia
        every { motor.huellaModelo } returns "b".repeat(64)
        every { motor.evaluar(any()) } answers {
            val e = firstArg<EntradaDifusa>()
            ResultadoDifuso(39.5187, 60.7894, e, e.recortada(), listOf(ReglaActivada("salud", 4, 0.286), ReglaActivada("riesgo", 31, 0.286)))
        }
        every { repositorio.guardar(usuario, capture(guardado)) } answers { AnalisisFinanciero(77, usuario, guardado.captured) }
    }

    // --- Operación no permitida por estado

    @Test
    fun `un periodo abierto o inexistente no se analiza y no toca nada`() {
        every { periodos.buscar(usuario, octubre) } returns null

        val error = assertThrows<ConflictoException> { servicio.calcular(usuario, octubre) }

        assertEquals("ANALISIS_PERIODO_ABIERTO", error.codigo)
        verify(exactly = 0) { periodos.obtenerOCrearBloqueado(any(), any(), any()) }
        verify(exactly = 0) { motor.evaluar(any()) }
        verify(exactly = 0) { repositorio.guardar(any(), any()) }
    }

    @Test
    fun `un periodo abierto con cabecera tampoco`() {
        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.ABIERTO)

        assertThrows<ConflictoException> { servicio.calcular(usuario, octubre) }
        verify(exactly = 0) { motor.evaluar(any()) }
    }

    @Test
    fun `el mes en curso y los meses futuros no se analizan ni se consulta la base`() {
        assertThrows<ConflictoException> { servicio.calcular(usuario, YearMonth.of(2026, 11)) }
        assertThrows<ConflictoException> { servicio.calcular(usuario, YearMonth.of(2027, 3)) }
        verify(exactly = 0) { periodos.buscar(any(), any()) }
        verify(exactly = 0) { periodos.obtenerOCrearBloqueado(any(), any(), any()) }
    }

    @Test
    fun `si el periodo se reabrio entre la comprobacion temprana y los bloqueos, se rechaza`() {
        periodoValido()
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, ahora) } returns periodo(octubre, EstadoPeriodo.ABIERTO)

        assertThrows<ConflictoException> { servicio.calcular(usuario, octubre) }
        verify(exactly = 0) { motor.evaluar(any()) }
        verify(exactly = 0) { repositorio.guardar(any(), any()) }
    }

    // --- Protocolo de bloqueo

    @Test
    fun `bloquea las cabeceras de los 3 meses anteriores y del analizado en orden cronologico ascendente antes de leer`() {
        periodoValido()

        servicio.calcular(usuario, octubre)

        verifyOrder {
            periodos.obtenerOCrearBloqueado(usuario, julio, ahora)
            periodos.obtenerOCrearBloqueado(usuario, agosto, ahora)
            periodos.obtenerOCrearBloqueado(usuario, septiembre, ahora)
            periodos.obtenerOCrearBloqueado(usuario, octubre, ahora)
            periodoService.evaluarSuficiencia(usuario, octubre)
            resumenes.resumen(usuario, octubre)
            gastoReferencia.calcular(usuario, octubre, any())
            motor.evaluar(any())
            repositorio.guardar(usuario, any())
        }
    }

    // --- Datos insuficientes

    @Test
    fun `saldos faltantes o pendientes de reconfirmar son datos insuficientes y no se evalua`() {
        periodoValido(
            suficiencia = SuficienciaPeriodo.Insuficiente(
                listOf(MotivoInsuficiencia.SALDOS_NO_DECLARADOS, MotivoInsuficiencia.SALDOS_REQUIEREN_RECONFIRMACION),
            ),
        )

        val error = assertThrows<DatosInsuficientesException> { servicio.calcular(usuario, octubre) }

        assertEquals("DATOS_INSUFICIENTES", error.codigo)
        assertEquals(listOf("SALDOS_NO_DECLARADOS", "SALDOS_REQUIEREN_RECONFIRMACION"), error.motivos.map { it.codigo })
        verify(exactly = 0) { motor.evaluar(any()) }
        verify(exactly = 0) { repositorio.guardar(any(), any()) }
    }

    @Test
    fun `ingresos cero deja sin calcular tasa y carga, con un solo motivo`() {
        periodoValido(flujo = flujo(ingresos = "0", consumo = "100", pagos = "0"))

        val error = assertThrows<DatosInsuficientesException> { servicio.calcular(usuario, octubre) }

        assertEquals(listOf("INGRESOS_NETOS_CERO"), error.motivos.map { it.codigo })
        verify(exactly = 0) { motor.evaluar(any()) }
    }

    @Test
    fun `sin referencia de gasto no se evalua y se explica el motivo`() {
        periodoValido(referencia = ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO))

        val error = assertThrows<DatosInsuficientesException> { servicio.calcular(usuario, octubre) }

        assertEquals(listOf("SIN_REFERENCIA_DE_GASTO"), error.motivos.map { it.codigo })
        verify(exactly = 0) { motor.evaluar(any()) }
    }

    @Test
    fun `una referencia de gasto en cero no permite calcular la cobertura`() {
        periodoValido(referencia = referencia(esencial = "0", cuotas = "0"), saldo = saldo(posicion(cuotas = "0")))

        val error = assertThrows<DatosInsuficientesException> { servicio.calcular(usuario, octubre) }

        assertEquals(listOf("GASTO_REFERENCIA_CERO"), error.motivos.map { it.codigo })
    }

    // --- Casos válidos

    @Test
    fun `reserva cero con referencia positiva es una cobertura valida de cero y no datos faltantes`() {
        val sinReserva = posicion(reserva = "0", cuotas = "900")
        periodoValido(saldo = saldo(sinReserva))

        servicio.calcular(usuario, octubre)

        verify { motor.evaluar(match { it.coberturaEmergencia == 0.0 }) }
        assertEquals(0, guardado.captured.indicadores.coberturaEmergencia.signum())
        assertTrue(guardado.captured.recomendaciones.any { it.codigo == CodigoRecomendacion.COBERTURA_INSUFICIENTE })
    }

    @Test
    fun `excedente negativo y ratios fuera del universo se guardan originales y recortados`() {
        // ingresos 1000; consumo 900 + pagos 1600 -> excedente -1500 -> tasa -150 %; cuotas 3000 -> carga 300 %.
        periodoValido(
            flujo = flujo("1000", "900", "1600"), saldo = saldo(posicion(reserva = "50000", liquidos = "60000", totales = "70000", cuotas = "3000")),
            referencia = referencia(esencial = "1000", cuotas = "3000"),
        )

        servicio.calcular(usuario, octubre)

        val g = guardado.captured
        assertEquals(bd("-150.00"), g.indicadores.tasaExcedente)
        assertEquals(bd("300.00"), g.indicadores.cargaDeuda)
        assertEquals(bd("12.50"), g.indicadores.coberturaEmergencia) // 50000 / 4000
        // Lo evaluado es lo recortado al universo; los originales no se pierden.
        assertEquals(EntradaDifusa(0.0, 100.0, 12.0), g.entradasEvaluadas)
        verify { motor.evaluar(match { it.tasaExcedente == -150.0 && it.cargaDeuda == 300.0 && it.coberturaEmergencia == 12.5 }) }
        // La alerta sale de los indicadores originales.
        assertEquals(CodigoRecomendacion.EXCEDENTE_NEGATIVO, g.recomendaciones.first().codigo)
    }

    @Test
    fun `un indicador complementario no calculable no impide el analisis y se guarda nulo con su motivo`() {
        // Sin activos totales: deuda sobre activos no es calculable, pero las tres entradas obligatorias sí.
        val sinActivos = PosicionPatrimonial(bd("0"), bd("0"), bd("0"), bd("0"), bd("0"), bd("0"), bd("900"))
        periodoValido(saldo = saldo(sinActivos))

        servicio.calcular(usuario, octubre)

        val g = guardado.captured
        assertNull(g.indicadores.deudaActivos)
        assertEquals(MotivoNoCalculo.ACTIVOS_TOTALES_CERO, g.indicadores.deudaActivosMotivo)
        assertEquals(bd("0.00"), g.indicadores.coberturaEmergencia)
    }

    @Test
    fun `la fotografia conserva origen, componentes, version, huella y traza`() {
        periodoValido()

        val resultado = servicio.calcular(usuario, octubre)

        val g = guardado.captured
        assertEquals(77, resultado.id)
        assertEquals(octubre, g.periodo)
        assertEquals(ahora, g.creadoEn)
        assertEquals(VersionModelo.completa, g.versionModelo)
        assertEquals("b".repeat(64), g.huellaModelo)
        assertEquals(Instant.parse("2026-11-01T00:00:00Z"), g.periodoCerradoEn)
        assertEquals(octubre.atEndOfMonth(), g.saldos.fechaSaldo)
        assertEquals(ProcedenciaSaldos.CONFIRMADO_USUARIO, g.saldos.procedencia)
        // Cuotas previstas y pagos realizados, por separado.
        assertEquals(bd("900"), g.posicion.cuotasPrevistas)
        assertEquals(bd("900"), g.flujo.pagosDeudaReales)
        // Componentes, método y meses del gasto de referencia.
        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, g.referencia.metodo)
        assertEquals(listOf(julio, agosto, septiembre), g.referencia.mesesUtilizados)
        assertEquals(bd("1100"), g.referencia.gastoEsencialMensual)
        assertEquals(bd("2000"), g.referencia.gastoReferenciaMensual)
        // Puntajes: mostrado 2 decimales, original 6; nivel sobre el mostrado.
        assertEquals(bd("39.52"), g.salud.puntaje)
        assertEquals(bd("39.518700"), g.salud.puntajeOriginal)
        assertEquals(NivelSalud.BAJA, g.salud.nivel)
        assertEquals(bd("60.79"), g.riesgo.puntaje)
        assertEquals(NivelRiesgo.MEDIO, g.riesgo.nivel)
        assertEquals(listOf(ReglaActivada("salud", 4, 0.286), ReglaActivada("riesgo", 31, 0.286)), g.traza)
    }

    // --- Fallo técnico del motor

    @Test
    fun `un fallo del motor se propaga y no se guarda nada`() {
        periodoValido()
        every { motor.evaluar(any()) } throws MotorDifusoException("sin activación")

        assertThrows<MotorDifusoException> { servicio.calcular(usuario, octubre) }

        verify(exactly = 0) { repositorio.guardar(any(), any()) }
    }

    // --- Consultas

    @Test
    fun `un analisis ajeno o inexistente es indistinguible`() {
        every { repositorio.buscar(2, 5) } returns null

        assertThrows<RecursoNoEncontradoException> { servicio.obtener(2, 5) }
    }

    @Test
    fun `la paginacion valida sus limites`() {
        assertThrows<ReglaNegocioException> { servicio.listar(usuario, octubre, pagina = -1) }
        assertThrows<ReglaNegocioException> { servicio.listar(usuario, octubre, tamano = 0) }
        assertThrows<ReglaNegocioException> { servicio.listar(usuario, octubre, tamano = 101) }
    }
}
