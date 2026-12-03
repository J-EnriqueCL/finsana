package com.finsana.app.derechos

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.PuertaDeAnalisis
import com.finsana.app.api.Solicitud
import com.finsana.app.api.rutasAnalisis
import com.finsana.app.cuentas.CuentaId
import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.difuso.domain.ReglaActivada
import com.finsana.difuso.domain.ResultadoDifuso
import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisRepositorio
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FlujoPeriodo
import com.finsana.finanzas.domain.GastoReferenciaService
import com.finsana.finanzas.domain.GeneradorRecomendacionesPorReglas
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.NuevoAnalisis
import com.finsana.finanzas.domain.Periodo
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.ReferenciaGasto
import com.finsana.finanzas.domain.ResumenPeriodo
import com.finsana.finanzas.domain.ResumenPeriodoService
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.SuficienciaPeriodo
import com.finsana.shared.domain.Transacciones
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Criterio 2: con derecho, el análisis es IDÉNTICO al de la app personal con los mismos datos. Se ejecuta el MISMO análisis (el servicio real, el generador de
 * recomendaciones real y los mismos datos simulados) por la ruta de la app personal (puerta por omisión, siempre abierta) y por la de la comercial con la
 * puerta de derecho abierta, y se comparan las respuestas completas. Y con la puerta cerrada, el servicio ni se toca.
 */
class EquivalenciaDeAnalisisTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    private val zona = ZoneId.of("America/Mazatlan")
    private val ahora = Instant.parse("2026-11-03T19:00:00Z")
    private val reloj = Clock.fixed(ahora, zona)
    private val usuario = 1L
    private val octubre = YearMonth.of(2026, 10)

    private object Directas : Transacciones {
        override fun <T> escritura(operacion: String, bloque: () -> T): T = bloque()
        override fun <T> lectura(operacion: String, bloque: () -> T): T = bloque()
    }

    /** Un conjunto completo de colaboradores simulados con los MISMOS datos; cada servicio recibe el suyo para poder comprobar qué se tocó. */
    private class Mundo(esencial: String = "1100", ingresos: String = "3000") {
        val periodos = mockk<PeriodoRepositorio>()
        val periodoService = mockk<PeriodoService>()
        val resumenes = mockk<ResumenPeriodoService>()
        val gastoReferencia = mockk<GastoReferenciaService>()
        val motor = mockk<MotorDifusoService>()
        val repositorio = mockk<AnalisisRepositorio>()
        private val guardado = slot<NuevoAnalisis>()

        init {
            val octubre = YearMonth.of(2026, 10)
            val periodoCerrado = { mes: YearMonth -> Periodo(10, 1, mes, EstadoPeriodo.CERRADO, Instant.parse("2026-11-01T00:00:00Z")) }
            val posicion = PosicionPatrimonial(BigDecimal("100000"), BigDecimal("10000"), BigDecimal("5000"), BigDecimal("7200"), BigDecimal("20000"), BigDecimal("5000"), BigDecimal("900"))
            val saldo = SaldoPeriodo(10, octubre.atEndOfMonth(), Instant.parse("2026-11-03T18:00:00Z"), ProcedenciaSaldos.CONFIRMADO_USUARIO, posicion, null, false)
            every { periodos.buscar(1, octubre) } returns periodoCerrado(octubre)
            every { periodos.obtenerOCrearBloqueado(1, any(), any()) } answers { periodoCerrado(secondArg()) }
            every { periodoService.evaluarSuficiencia(1, octubre) } returns SuficienciaPeriodo.Suficiente(periodoCerrado(octubre), saldo)
            every { resumenes.resumen(1, octubre) } returns
                ResumenPeriodo(octubre, EstadoPeriodo.CERRADO, false, FlujoPeriodo(BigDecimal(ingresos), BigDecimal("1500"), BigDecimal("900")), emptyMap(), 5)
            every { gastoReferencia.calcular(1, octubre, any()) } returns ReferenciaGasto.Disponible(
                MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, listOf(YearMonth.of(2026, 7), YearMonth.of(2026, 8), YearMonth.of(2026, 9)), BigDecimal(esencial), BigDecimal("900"),
            )
            every { motor.huellaModelo } returns "b".repeat(64)
            every { motor.evaluar(any()) } answers {
                val e = firstArg<EntradaDifusa>()
                ResultadoDifuso(39.5187, 60.7894, e, e.recortada(), listOf(ReglaActivada("salud", 4, 0.286), ReglaActivada("riesgo", 31, 0.286)))
            }
            every { repositorio.guardar(1, capture(guardado)) } answers { AnalisisFinanciero(77, 1, guardado.captured) }
        }

        fun servicio() = AnalisisService(periodos, periodoService, resumenes, gastoReferencia, IndicadorFinancieroService(), motor, GeneradorRecomendacionesPorReglas(), repositorio, Clock.fixed(Instant.parse("2026-11-03T19:00:00Z"), ZoneId.of("America/Mazatlan")), Directas)
    }

    private class Hmac : FirmadorDeDerecho {
        private fun mac(b: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(ByteArray(32) { 3 }, "HmacSHA256")); doFinal(b) }
        override fun firmar(bytes: ByteArray) = mac(bytes)
        override fun verificar(bytes: ByteArray, firma: ByteArray) = MessageDigest.isEqual(mac(bytes), firma)
    }

    private class Tiempo(val ahora: Instant) : FuenteDeTiempo {
        override fun ahora() = ahora
        override fun relojDeArranqueMs() = 1L
        override fun idDeArranque() = 1L
    }

    private val cuenta = CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001")
    private fun almacen() = AlmacenDeDerecho(carpeta.newFolder(), cuenta, Hmac(), Tiempo(ahora))
    private fun puertaConDerecho() = PuertaDeDerecho(almacen().also { it.guardar(DatosDeDerecho(compra = CompraInicial(ahora.minusSeconds(10L * 86_400)), ultimaConfirmacion = ahora)) }, reloj)
    private fun puertaSinDerecho() = PuertaDeDerecho(almacen(), reloj)

    private fun analizar(api: ApiLocal) = api.manejar(Solicitud("n", "POST", "/periodos/2026-10/analisis", emptyMap(), null))
    private fun personal(m: Mundo) = ApiLocal(rutasAnalisis(m.servicio()), ControlAbierto)
    private fun comercial(m: Mundo, puerta: PuertaDeAnalisis) = ApiLocal(rutasAnalisis(m.servicio(), puerta), ControlAbierto)

    @Test
    fun `con derecho vigente la respuesta de la comercial es exactamente la de la app personal con los mismos datos`() {
        val a = analizar(personal(Mundo()))
        val b = analizar(comercial(Mundo(), puertaConDerecho()))
        assertEquals("el análisis real se creó", 201, a.estado)
        assertEquals(a.estado, b.estado)
        assertEquals("el cuerpo completo (resultado, recomendaciones, versión, fechas) es idéntico", a.textoCuerpo(), b.textoCuerpo())
        assertNotNull(a.textoCuerpo())
        assertTrue("trae un resultado difuso real", a.textoCuerpo()!!.contains("resultado"))
    }

    @Test
    fun `el motor y el guardado se ejecutan igual por las dos rutas`() {
        val p = Mundo()
        val c = Mundo()
        analizar(personal(p))
        analizar(comercial(c, puertaConDerecho()))
        for (m in listOf(p, c)) {
            verify(exactly = 1) { m.motor.evaluar(any()) }
            verify(exactly = 1) { m.repositorio.guardar(1, any()) }
        }
    }

    @Test
    fun `con otros datos tambien coinciden, incluidos los errores de datos insuficientes`() {
        for ((esencial, ingresos) in listOf("1100" to "3000", "2500" to "1200", "300" to "9000", "0" to "3000", "1100" to "0")) {
            val a = analizar(personal(Mundo(esencial, ingresos)))
            val b = analizar(comercial(Mundo(esencial, ingresos), puertaConDerecho()))
            assertEquals("estado con esencial=$esencial ingresos=$ingresos", a.estado, b.estado)
            assertEquals("cuerpo con esencial=$esencial ingresos=$ingresos", a.textoCuerpo(), b.textoCuerpo())
        }
    }

    @Test
    fun `sin derecho la respuesta es 403 y ni el motor ni los datos se tocan`() {
        val m = Mundo()
        val r = analizar(comercial(m, puertaSinDerecho()))
        assertEquals(403, r.estado)
        assertEquals("DERECHO_REQUERIDO", (r.cuerpo as Map<*, *>)["codigo"])
        verify(exactly = 0) { m.motor.evaluar(any()) }
        verify(exactly = 0) { m.repositorio.guardar(any(), any()) }
        verify(exactly = 0) { m.periodos.buscar(any(), any()) }
        verify(exactly = 0) { m.periodos.obtenerOCrearBloqueado(any(), any(), any()) }
        verify(exactly = 0) { m.resumenes.resumen(any(), any()) }
    }

}
