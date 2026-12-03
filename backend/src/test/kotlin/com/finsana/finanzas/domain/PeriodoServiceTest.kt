package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.Fixtures.MEDIODIA_3_NOV_2026
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.periodo
import com.finsana.finanzas.domain.Fixtures.posicion
import com.finsana.finanzas.domain.Fixtures.reloj
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.ReglaNegocioException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PeriodoServiceTest {

    private val periodos = mockk<PeriodoRepositorio>()
    private val saldos = mockk<SaldoPeriodoRepositorio>(relaxed = true)
    private val patrimonio = mockk<PosicionPatrimonialRepositorio>()
    private val ahora = Instant.parse(MEDIODIA_3_NOV_2026)
    private val servicio = PeriodoService(periodos, saldos, patrimonio, reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)
    private val usuario = 1L

    private val octubre = YearMonth.of(2026, 10)
    private val noviembre = YearMonth.of(2026, 11)

    private fun declaracion(fecha: LocalDate = octubre.atEndOfMonth()) =
        DeclaracionSaldos(fecha, ProcedenciaSaldos.DECLARADO_USUARIO, posicion(), gastoEsencialEstimado = bd("1500"))

    private fun saldoDeclarado(fecha: LocalDate = octubre.atEndOfMonth(), reconfirmar: Boolean = false) = SaldoPeriodo(
        periodoId = 10, fechaSaldo = fecha, capturadoEn = ahora, procedencia = ProcedenciaSaldos.DECLARADO_USUARIO,
        posicion = posicion(), gastoEsencialEstimado = null, requiereReconfirmacion = reconfirmar,
    )

    // --- Cerrar

    @Test
    fun `solo se cierran meses terminados`() {
        val error = assertThrows<ConflictoException> { servicio.cerrar(usuario, noviembre) } // noviembre sigue en curso

        assertEquals("PERIODO_NO_TERMINADO", error.codigo)
        verify(exactly = 0) { periodos.obtenerOCrearBloqueado(any(), any(), any()) }
    }

    @Test
    fun `un mes futuro tampoco se cierra`() {
        assertThrows<ConflictoException> { servicio.cerrar(usuario, YearMonth.of(2027, 1)) }
    }

    @Test
    fun `cerrar un mes terminado lo marca cerrado con el reloj de negocio`() {
        val abierto = periodo(octubre)
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, ahora) } returns abierto
        every { periodos.guardarEstado(abierto, EstadoPeriodo.CERRADO, ahora, ahora) } returns periodo(octubre, EstadoPeriodo.CERRADO)

        val resultado = servicio.cerrar(usuario, octubre)

        assertEquals(EstadoPeriodo.CERRADO, resultado.estado)
    }

    @Test
    fun `cerrar no exige saldos`() {
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, ahora) } returns periodo(octubre)
        every { periodos.guardarEstado(any(), any(), any(), any()) } returns periodo(octubre, EstadoPeriodo.CERRADO)

        servicio.cerrar(usuario, octubre)

        verify(exactly = 0) { saldos.buscar(any(), any()) }
    }

    @Test
    fun `cerrar un periodo ya cerrado es un conflicto`() {
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, ahora) } returns periodo(octubre, EstadoPeriodo.CERRADO)

        val error = assertThrows<ConflictoException> { servicio.cerrar(usuario, octubre) }

        assertEquals("PERIODO_YA_CERRADO", error.codigo)
    }

    // --- Reabrir

    @Test
    fun `reabrir conserva los saldos pero los marca para reconfirmar`() {
        val cerrado = periodo(octubre, EstadoPeriodo.CERRADO)
        every { periodos.buscarBloqueado(usuario, octubre) } returns cerrado
        every { periodos.guardarEstado(cerrado, EstadoPeriodo.ABIERTO, null, ahora) } returns periodo(octubre)

        val resultado = servicio.reabrir(usuario, octubre)

        assertEquals(EstadoPeriodo.ABIERTO, resultado.estado)
        verifyOrder {
            saldos.marcarReconfirmacion(cerrado)
            periodos.guardarEstado(cerrado, EstadoPeriodo.ABIERTO, null, ahora)
        }
    }

    @Test
    fun `reabrir nunca elimina saldos`() {
        val cerrado = periodo(octubre, EstadoPeriodo.CERRADO)
        every { periodos.buscarBloqueado(usuario, octubre) } returns cerrado
        every { periodos.guardarEstado(any(), any(), any(), any()) } returns periodo(octubre)

        servicio.reabrir(usuario, octubre)

        // El puerto ni siquiera ofrece una operacion de borrado; solo se marca la reconfirmacion.
        verify(exactly = 1) { saldos.marcarReconfirmacion(cerrado) }
        verify(exactly = 0) { saldos.guardar(any(), any(), any()) }
    }

    @Test
    fun `solo se reabre un periodo cerrado`() {
        every { periodos.buscarBloqueado(usuario, octubre) } returns null
        assertEquals("PERIODO_NO_CERRADO", assertThrows<ConflictoException> { servicio.reabrir(usuario, octubre) }.codigo)

        every { periodos.buscarBloqueado(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.ABIERTO)
        assertEquals("PERIODO_NO_CERRADO", assertThrows<ConflictoException> { servicio.reabrir(usuario, octubre) }.codigo)

        verify(exactly = 0) { saldos.marcarReconfirmacion(any()) }
    }

    // --- Declarar saldos

    @Test
    fun `declarar saldos guarda lo declarado con la hora de captura y sin reconfirmacion pendiente`() {
        val abierto = periodo(octubre)
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, ahora) } returns abierto
        val d = declaracion()
        every { saldos.guardar(abierto, d, ahora) } returns saldoDeclarado()

        servicio.declararSaldos(usuario, octubre, d)

        verify(exactly = 1) { saldos.guardar(abierto, d, ahora) }
    }

    @Test
    fun `la fecha del saldo no puede ser anterior al mes ni posterior a hoy`() {
        val antes = assertThrows<ReglaNegocioException> {
            servicio.declararSaldos(usuario, octubre, declaracion(LocalDate.of(2026, 9, 30)))
        }
        val despues = assertThrows<ReglaNegocioException> {
            servicio.declararSaldos(usuario, octubre, declaracion(LocalDate.of(2026, 11, 4)))
        }

        assertEquals("FECHA_SALDO_INVALIDA", antes.codigo)
        assertEquals("FECHA_SALDO_INVALIDA", despues.codigo)
        verify(exactly = 0) { saldos.guardar(any(), any(), any()) }
    }

    @Test
    fun `no se declaran saldos de un mes que no ha terminado`() {
        assertThrows<ConflictoException> {
            servicio.declararSaldos(usuario, noviembre, declaracion(LocalDate.of(2026, 11, 3)))
        }
    }

    @Test
    fun `una fecha de saldo distinta del cierre de mes se guarda tal cual, sin sustituirla`() {
        val abierto = periodo(octubre)
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, ahora) } returns abierto
        val d = declaracion(LocalDate.of(2026, 11, 2))
        every { saldos.guardar(abierto, d, ahora) } returns saldoDeclarado(LocalDate.of(2026, 11, 2))

        val guardado = servicio.declararSaldos(usuario, octubre, d)

        assertEquals(LocalDate.of(2026, 11, 2), guardado.fechaSaldo)
    }

    @Test
    fun `los saldos actuales se ofrecen como ayuda pero no se guardan`() {
        val actual = PosicionActual(posicion(), Instant.parse("2026-10-20T00:00:00Z"))
        every { patrimonio.actual(usuario) } returns actual

        val ofrecido = servicio.ofrecerSaldosActuales(usuario)

        assertEquals(actual, ofrecido)
        verify(exactly = 0) { saldos.guardar(any(), any(), any()) }
    }

    // --- Suficiencia para un análisis definitivo

    @Test
    fun `hay datos suficientes con periodo cerrado y saldos declarados al cierre del mes`() {
        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.CERRADO)
        every { saldos.buscar(usuario, octubre) } returns saldoDeclarado()

        assertIs<SuficienciaPeriodo.Suficiente>(servicio.evaluarSuficiencia(usuario, octubre))
    }

    @Test
    fun `un periodo abierto sin saldos no tiene datos suficientes pero sigue siendo consultable`() {
        every { periodos.buscar(usuario, octubre) } returns null
        every { saldos.buscar(usuario, octubre) } returns null

        val r = assertIs<SuficienciaPeriodo.Insuficiente>(servicio.evaluarSuficiencia(usuario, octubre))

        assertEquals(listOf(MotivoInsuficiencia.PERIODO_NO_CERRADO, MotivoInsuficiencia.SALDOS_NO_DECLARADOS), r.motivos)
    }

    @Test
    fun `cerrado sin saldos declarados es insuficiente`() {
        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.CERRADO)
        every { saldos.buscar(usuario, octubre) } returns null

        val r = assertIs<SuficienciaPeriodo.Insuficiente>(servicio.evaluarSuficiencia(usuario, octubre))

        assertEquals(listOf(MotivoInsuficiencia.SALDOS_NO_DECLARADOS), r.motivos)
    }

    @Test
    fun `saldos de una fecha distinta al ultimo dia del mes no son del cierre`() {
        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.CERRADO)
        every { saldos.buscar(usuario, octubre) } returns saldoDeclarado(fecha = LocalDate.of(2026, 11, 2))

        val r = assertIs<SuficienciaPeriodo.Insuficiente>(servicio.evaluarSuficiencia(usuario, octubre))

        assertEquals(listOf(MotivoInsuficiencia.SALDOS_NO_SON_DEL_CIERRE_DEL_MES), r.motivos)
    }

    @Test
    fun `tras reabrir, los saldos anteriores no sirven sin reconfirmarlos`() {
        every { periodos.buscar(usuario, octubre) } returns periodo(octubre, EstadoPeriodo.CERRADO) // cerrado de nuevo
        every { saldos.buscar(usuario, octubre) } returns saldoDeclarado(reconfirmar = true)

        val r = assertIs<SuficienciaPeriodo.Insuficiente>(servicio.evaluarSuficiencia(usuario, octubre))

        assertEquals(listOf(MotivoInsuficiencia.SALDOS_REQUIEREN_RECONFIRMACION), r.motivos)
    }
}
