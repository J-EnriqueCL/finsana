package com.finsana.finanzas.domain

import com.finsana.difuso.domain.EntradaDifusa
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
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * La vista previa de requisitos y el análisis real deben coincidir con los mismos datos. Aquí se usan los servicios REALES
 * (periodo, resumen, referencia de gasto, indicadores, análisis y requisitos) sobre repositorios simulados: la única diferencia
 * entre los dos caminos es que uno consulta y el otro calcula y guarda.
 */
class RequisitosAnalisisServiceTest {

    private val usuario = 1L
    private val octubre = YearMonth.of(2026, 10)
    private val previos = listOf(YearMonth.of(2026, 7), YearMonth.of(2026, 8), YearMonth.of(2026, 9))
    private val ahora = Instant.parse(MEDIODIA_3_NOV_2026)

    private val periodos = mockk<PeriodoRepositorio>()
    private val saldos = mockk<SaldoPeriodoRepositorio>()
    private val patrimonio = mockk<PosicionPatrimonialRepositorio>()
    private val movimientos = mockk<MovimientoRepositorio>()
    private val motor = mockk<MotorDifusoService>()
    private val repositorioAnalisis = mockk<AnalisisRepositorio>()
    private val guardado = slot<NuevoAnalisis>()

    private val relojFijo = reloj(MEDIODIA_3_NOV_2026)
    private val periodoService = PeriodoService(periodos, saldos, patrimonio, relojFijo, TransaccionesDirectas)
    private val resumenes = ResumenPeriodoService(movimientos, periodos, relojFijo, TransaccionesDirectas)
    private val gastoReferencia = GastoReferenciaService(movimientos, periodos, TransaccionesDirectas)
    private val indicadores = IndicadorFinancieroService()

    private val analisis = AnalisisService(
        periodos, periodoService, resumenes, gastoReferencia, indicadores, motor, GeneradorRecomendacionesPorReglas(),
        repositorioAnalisis, relojFijo, TransaccionesDirectas,
    )
    private val requisitos = RequisitosAnalisisService(periodoService, resumenes, gastoReferencia, indicadores, movimientos, relojFijo, TransaccionesDirectas)

    private fun total(tipo: TipoMovimiento, categoria: CategoriaMovimiento?, monto: String, cantidad: Long = 1) =
        TotalMovimientos(tipo, categoria, bd(monto), cantidad)

    private fun ingreso(m: String) = total(TipoMovimiento.INGRESO, CategoriaMovimiento.SALARIO, m)
    private fun gasto(c: CategoriaMovimiento, m: String) = total(TipoMovimiento.GASTO, c, m)

    private fun saldo(estimado: String? = null, cuotas: String = "900") = SaldoPeriodo(
        10, octubre.atEndOfMonth(), Instant.parse("2026-11-03T18:00:00Z"), ProcedenciaSaldos.CONFIRMADO_USUARIO,
        posicion(cuotas = cuotas), estimado?.let { bd(it) }, false,
    )

    /** Prepara todos los repositorios simulados. [movimientosDe] da los totales de cada mes (por omisión, un mes normal). */
    private fun datos(
        estadoOctubre: EstadoPeriodo? = EstadoPeriodo.CERRADO,
        saldoOctubre: SaldoPeriodo? = saldo(),
        estadosPrevios: Map<YearMonth, EstadoPeriodo> = previos.associateWith { EstadoPeriodo.CERRADO },
        movimientosDe: (YearMonth) -> List<TotalMovimientos> = { m ->
            if (m == octubre) listOf(ingreso("3000"), gasto(CategoriaMovimiento.VIVIENDA, "1000"), gasto(CategoriaMovimiento.ENTRETENIMIENTO, "500"))
            else listOf(gasto(CategoriaMovimiento.VIVIENDA, "900"), gasto(CategoriaMovimiento.SERVICIOS, "200"))
        },
    ) {
        every { periodos.buscar(usuario, octubre) } returns estadoOctubre?.let { periodo(octubre, it) }
        every { periodos.estados(usuario, any()) } answers { estadosPrevios }
        every { periodos.obtenerOCrearBloqueado(usuario, any(), any()) } answers {
            val mes = secondArg<YearMonth>()
            periodo(mes, if (mes == octubre) estadoOctubre ?: EstadoPeriodo.ABIERTO else estadosPrevios[mes] ?: EstadoPeriodo.ABIERTO)
        }
        every { saldos.buscar(usuario, octubre) } returns saldoOctubre
        every { movimientos.totales(usuario, any(), any()) } answers { movimientosDe(YearMonth.from(secondArg<java.time.LocalDate>())) }
        every { motor.huellaModelo } returns "c".repeat(64)
        every { motor.evaluar(any()) } answers {
            val e = firstArg<EntradaDifusa>()
            ResultadoDifuso(57.5862, 39.2307, e, e.recortada(), listOf(ReglaActivada("salud", 14, 0.667)))
        }
        every { repositorioAnalisis.guardar(usuario, capture(guardado)) } answers { AnalisisFinanciero(77, usuario, guardado.captured) }
    }

    /** Ejecuta la vista previa y el análisis real y exige que coincidan. Devuelve la vista previa. */
    private fun comparar(): RequisitosAnalisis {
        val previa = requisitos.consultar(usuario, octubre)
        val real = runCatching { analisis.calcular(usuario, octubre) }
        when (val error = real.exceptionOrNull()) {
            null -> {
                assertTrue(previa.puedeAnalizar, "el análisis real funcionó pero la vista previa dijo que no: ${previa.motivos}")
                assertTrue(previa.motivos.isEmpty())
            }
            is DatosInsuficientesException -> {
                assertFalse(previa.puedeAnalizar, "el análisis real falló por datos pero la vista previa dijo que sí")
                assertEquals(error.motivos.map { it.codigo }, previa.motivos.map { it.codigo }, "mismos motivos")
                assertEquals(error.motivos.map { it.mensaje }, previa.motivos.map { it.mensaje }, "mismos textos")
            }
            is ConflictoException -> {
                assertFalse(previa.puedeAnalizar)
                assertTrue(previa.motivos.any { it.codigo == "PERIODO_NO_CERRADO" }, "debe explicar que el periodo no está cerrado")
            }
            else -> throw error
        }
        return previa
    }

    // --- coincidencia con el análisis real

    @Test
    fun `con tres meses cerrados la vista previa usa el promedio y coincide con el analisis`() {
        datos()
        val p = comparar()
        assertTrue(p.puedeAnalizar)
        assertEquals(FuenteReferencia.PROMEDIO_TRES_MESES_CERRADOS, p.fuenteReferencia)
        assertEquals(previos, p.historial.meses.map { it.mes })
        assertTrue(p.historial.todosCerrados)
        assertEquals(bd("1100.00"), p.historial.promedioEsencial)
        val ref = p.referencia as ReferenciaGasto.Disponible
        assertEquals(bd("2000.00"), ref.gastoReferenciaMensual) // 1100 de promedio + 900 de cuotas
    }

    @Test
    fun `el promedio historico tiene prioridad aunque exista un estimado, y la vista previa lo dice`() {
        datos(saldoOctubre = saldo(estimado = "5000"))
        val p = comparar()
        assertEquals(FuenteReferencia.PROMEDIO_TRES_MESES_CERRADOS, p.fuenteReferencia)
        val ref = p.referencia as ReferenciaGasto.Disponible
        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, ref.metodo)
        assertEquals(bd("1100.00"), ref.gastoEsencialMensual, "el estimado de 5000 se ignora")
    }

    @Test
    fun `con un mes anterior abierto se usa el estimado y la vista previa coincide`() {
        datos(
            estadosPrevios = mapOf(previos[0] to EstadoPeriodo.CERRADO, previos[1] to EstadoPeriodo.ABIERTO, previos[2] to EstadoPeriodo.CERRADO),
            saldoOctubre = saldo(estimado = "1500"),
        )
        val p = comparar()
        assertEquals(FuenteReferencia.ESTIMADO_USUARIO, p.fuenteReferencia)
        assertFalse(p.historial.todosCerrados)
        assertNull(p.historial.promedioEsencial)
        assertEquals(bd("1500"), (p.referencia as ReferenciaGasto.Disponible).gastoEsencialMensual)
    }

    @Test
    fun `sin estimado y sin tres meses cerrados falta el estimado y no es lo mismo que un cero`() {
        datos(estadosPrevios = emptyMap(), saldoOctubre = saldo(estimado = null))
        val p = comparar()
        assertFalse(p.puedeAnalizar)
        assertEquals(FuenteReferencia.FALTA_ESTIMADO, p.fuenteReferencia)
        assertEquals(listOf("SIN_REFERENCIA_DE_GASTO"), p.motivos.map { it.codigo })
        assertEquals("SIN_REFERENCIA_DE_GASTO", (p.referencia as ReferenciaGasto.NoDisponible).motivo.name)
    }

    @Test
    fun `un estimado en cero con cuotas en cero es un cero que bloquea el analisis`() {
        datos(estadosPrevios = emptyMap(), saldoOctubre = saldo(estimado = "0", cuotas = "0"))
        val p = comparar()
        assertEquals(listOf("GASTO_REFERENCIA_CERO"), p.motivos.map { it.codigo })
        assertEquals(FuenteReferencia.ESTIMADO_USUARIO, p.fuenteReferencia, "hay un estimado declarado: es cero, no ausencia")
    }

    @Test
    fun `un estimado en cero con cuotas positivas deja la referencia formada solo por deuda y se puede analizar`() {
        datos(estadosPrevios = emptyMap(), saldoOctubre = saldo(estimado = "0", cuotas = "900"))
        val p = comparar()
        assertTrue(p.puedeAnalizar)
        val ref = p.referencia as ReferenciaGasto.Disponible
        assertEquals(0, bd("0").compareTo(ref.gastoEsencialMensual))
        assertEquals(0, bd("900").compareTo(ref.gastoReferenciaMensual))
    }

    @Test
    fun `sin deudas y con gastos basicos positivos la referencia es positiva y se puede analizar`() {
        datos(estadosPrevios = emptyMap(), saldoOctubre = saldo(estimado = "1200", cuotas = "0"))
        val p = comparar()
        assertTrue(p.puedeAnalizar)
        assertEquals(0, bd("1200").compareTo((p.referencia as ReferenciaGasto.Disponible).gastoReferenciaMensual))
    }

    @Test
    fun `tres meses cerrados sin gastos esenciales y sin cuotas dan cero aunque haya estimado`() {
        datos(
            saldoOctubre = saldo(estimado = "4000", cuotas = "0"),
            movimientosDe = { m -> if (m == octubre) listOf(ingreso("3000")) else listOf(gasto(CategoriaMovimiento.ENTRETENIMIENTO, "800")) },
        )
        val p = comparar()
        assertEquals(listOf("GASTO_REFERENCIA_CERO"), p.motivos.map { it.codigo })
        assertEquals(FuenteReferencia.PROMEDIO_TRES_MESES_CERRADOS, p.fuenteReferencia)
    }

    @Test
    fun `sin saldos declarados no hay referencia ni analisis, pero se sabe de donde saldria`() {
        datos(saldoOctubre = null)
        val p = comparar()
        assertFalse(p.puedeAnalizar)
        assertTrue("SALDOS_NO_DECLARADOS" in p.motivos.map { it.codigo })
        assertNull(p.referencia)
        assertEquals(FuenteReferencia.PROMEDIO_TRES_MESES_CERRADOS, p.fuenteReferencia)
    }

    @Test
    fun `sin ingresos el motivo es el mismo que el del analisis real`() {
        datos(movimientosDe = { m -> if (m == octubre) listOf(gasto(CategoriaMovimiento.VIVIENDA, "1000")) else emptyList() })
        val p = comparar()
        assertTrue("INGRESOS_NETOS_CERO" in p.motivos.map { it.codigo })
    }

    @Test
    fun `un periodo abierto o inexistente no se puede analizar y lo explica`() {
        datos(estadoOctubre = EstadoPeriodo.ABIERTO)
        assertFalse(comparar().puedeAnalizar)
        datos(estadoOctubre = null)
        assertFalse(comparar().puedeAnalizar)
    }

    @Test
    fun `saldos que piden reconfirmacion o que no son del cierre se reportan con los motivos reales`() {
        datos(saldoOctubre = saldo().copy(requiereReconfirmacion = true))
        assertTrue("SALDOS_REQUIEREN_RECONFIRMACION" in comparar().motivos.map { it.codigo })
        datos(saldoOctubre = saldo().copy(fechaSaldo = octubre.atDay(15)))
        assertTrue("SALDOS_NO_SON_DEL_CIERRE_DEL_MES" in comparar().motivos.map { it.codigo })
    }

    // --- avisar antes de cerrar

    @Test
    fun `con el mes abierto y saldos validos solo falta cerrar y esta listo para cerrar`() {
        datos(estadoOctubre = EstadoPeriodo.ABIERTO)
        val p = comparar()
        assertEquals(listOf("PERIODO_NO_CERRADO"), p.motivos.map { it.codigo })
        assertTrue(p.listoParaCerrar)
        assertFalse(p.puedeAnalizar)
    }

    @Test
    fun `con el mes abierto avisa ya de lo que fallaria al analizar, antes de cerrar`() {
        datos(estadoOctubre = EstadoPeriodo.ABIERTO, movimientosDe = { m -> if (m == octubre) listOf(gasto(CategoriaMovimiento.VIVIENDA, "1000")) else emptyList() })
        val p = requisitos.consultar(usuario, octubre)
        assertEquals(listOf("PERIODO_NO_CERRADO", "INGRESOS_NETOS_CERO"), p.motivos.map { it.codigo })
        assertFalse(p.listoParaCerrar, "cerrar no serviría: el análisis seguiría bloqueado por falta de ingresos")
    }

    @Test
    fun `con el mes abierto y referencia en cero avisa antes de cerrar`() {
        datos(estadoOctubre = EstadoPeriodo.ABIERTO, estadosPrevios = emptyMap(), saldoOctubre = saldo(estimado = "0", cuotas = "0"))
        val p = requisitos.consultar(usuario, octubre)
        assertTrue("GASTO_REFERENCIA_CERO" in p.motivos.map { it.codigo })
        assertFalse(p.listoParaCerrar)
    }

    @Test
    fun `sin saldos, ya cerrado, o sin terminar el mes no esta listo para cerrar`() {
        datos(estadoOctubre = EstadoPeriodo.ABIERTO, saldoOctubre = null)
        assertFalse(requisitos.consultar(usuario, octubre).listoParaCerrar)
        datos()
        assertFalse(requisitos.consultar(usuario, octubre).listoParaCerrar, "ya está cerrado")
    }

    // --- gastos básicos del propio mes (la sugerencia), distintos del promedio histórico

    @Test
    fun `los gastos basicos del mes solo incluyen gastos de categorias esenciales, nunca ingresos ni pagos de deuda`() {
        datos(
            movimientosDe = { m ->
                if (m == octubre) {
                    listOf(
                        ingreso("3000"), gasto(CategoriaMovimiento.VIVIENDA, "1000"), gasto(CategoriaMovimiento.SERVICIOS, "250.50"),
                        gasto(CategoriaMovimiento.ALIMENTACION, "800"), gasto(CategoriaMovimiento.ENTRETENIMIENTO, "500"),
                        gasto(CategoriaMovimiento.OTROS_GASTOS, "100"), total(TipoMovimiento.PAGO_DEUDA, null, "300"),
                    )
                } else {
                    listOf(gasto(CategoriaMovimiento.VIVIENDA, "900"))
                }
            },
        )
        val b = requisitos.consultar(usuario, octubre).gastosBasicosDelMes
        assertEquals(bd("2050.50"), b.total)
        // En el orden del catálogo de categorías.
        assertEquals(listOf(CategoriaMovimiento.VIVIENDA, CategoriaMovimiento.ALIMENTACION, CategoriaMovimiento.SERVICIOS), b.porCategoria.map { it.categoria })
        assertEquals(RevisionGastoBasico.BASICO_SUGERIDO, b.porCategoria.first { it.categoria == CategoriaMovimiento.VIVIENDA }.revision)
        assertEquals(RevisionGastoBasico.POR_REVISAR, b.porCategoria.first { it.categoria == CategoriaMovimiento.ALIMENTACION }.revision)
    }

    @Test
    fun `la sugerencia del mes y el promedio historico son cifras distintas`() {
        datos()
        val p = requisitos.consultar(usuario, octubre)
        assertEquals(bd("1000"), p.gastosBasicosDelMes.total) // octubre: solo la vivienda es esencial
        assertEquals(bd("1100.00"), p.historial.promedioEsencial) // julio a septiembre
    }

    // --- sin efectos secundarios

    @Test
    fun `consultar no guarda, no cierra, no reabre, no crea cabeceras ni genera analisis`() {
        datos()
        requisitos.consultar(usuario, octubre)
        verify(exactly = 0) { periodos.obtenerOCrearBloqueado(any(), any(), any()) }
        verify(exactly = 0) { periodos.buscarBloqueado(any(), any()) }
        verify(exactly = 0) { periodos.guardarEstado(any(), any(), any(), any()) }
        verify(exactly = 0) { saldos.guardar(any(), any(), any()) }
        verify(exactly = 0) { saldos.marcarReconfirmacion(any()) }
        verify(exactly = 0) { repositorioAnalisis.guardar(any(), any()) }
        verify(exactly = 0) { motor.evaluar(any()) }
    }

    @Test
    fun `las clasificaciones sugeridas no cambian las categorias esenciales del modelo`() {
        val esenciales = CategoriaMovimiento.entries.filter { it.esencial }
        assertEquals(
            esenciales.toSet(),
            CategoriaMovimiento.entries.filter { ClasificacionGastos.revision(it) != null }.toSet(),
            "revisar es una ayuda de pantalla: no agrega ni quita categorías esenciales",
        )
        assertNull(ClasificacionGastos.revision(CategoriaMovimiento.SALARIO))
        assertNull(ClasificacionGastos.revision(CategoriaMovimiento.OTROS_GASTOS))
    }
}
