package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.Fixtures.MEDIODIA_3_NOV_2026
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.periodo
import com.finsana.finanzas.domain.Fixtures.reloj
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals

class MovimientoServiceTest {

    private val movimientos = mockk<MovimientoRepositorio>()
    private val periodos = mockk<PeriodoRepositorio>()
    private val deudas = mockk<DeudaRepositorio>()
    private val usuario = 1L
    private val otroUsuario = 2L

    private val octubre = YearMonth.of(2026, 10)
    private val noviembre = YearMonth.of(2026, 11)

    private fun servicio(reloj: Clock = reloj(MEDIODIA_3_NOV_2026)) = MovimientoService(movimientos, periodos, deudas, reloj, TransaccionesDirectas)

    private fun gasto(fecha: LocalDate) =
        DatosMovimiento(TipoMovimiento.GASTO, bd("100.00"), fecha, categoria = CategoriaMovimiento.ALIMENTACION)

    private fun movimiento(id: Long, datos: DatosMovimiento, dueno: Long = usuario) =
        Movimiento(id, dueno, datos, Instant.EPOCH, Instant.EPOCH)

    private fun todosLosMesesAbiertos() {
        every { periodos.obtenerOCrearBloqueado(any(), any(), any()) } answers { periodo(secondArg<YearMonth>()) }
    }

    private fun guardarDevuelveElMovimiento() {
        every { movimientos.guardar(any(), any(), any()) } answers { movimiento(99, secondArg()) }
    }

    // --- Fechas: sin tolerancia, zona de negocio America/Mazatlan

    @Test
    fun `acepta la fecha de hoy y rechaza la de manana`() {
        todosLosMesesAbiertos()
        guardarDevuelveElMovimiento()
        val s = servicio() // hoy = 2026-11-03

        s.crear(usuario, gasto(LocalDate.of(2026, 11, 3)))
        val error = assertThrows<ReglaNegocioException> { s.crear(usuario, gasto(LocalDate.of(2026, 11, 4))) }

        assertEquals("FECHA_FUTURA", error.codigo)
    }

    @Test
    fun `un segundo antes de medianoche en Mazatlan todavia es el dia anterior aunque en UTC ya sea el siguiente`() {
        todosLosMesesAbiertos()
        guardarDevuelveElMovimiento()
        // 2026-11-04T06:59:59Z = 2026-11-03 23:59:59 en Mazatlán (UTC-7)
        val s = servicio(reloj("2026-11-04T06:59:59Z"))

        s.crear(usuario, gasto(LocalDate.of(2026, 11, 3)))
        assertThrows<ReglaNegocioException> { s.crear(usuario, gasto(LocalDate.of(2026, 11, 4))) }
    }

    @Test
    fun `a medianoche en Mazatlan empieza el dia siguiente`() {
        todosLosMesesAbiertos()
        guardarDevuelveElMovimiento()
        // 2026-11-04T07:00:00Z = 2026-11-04 00:00:00 en Mazatlán
        val s = servicio(reloj("2026-11-04T07:00:00Z"))

        s.crear(usuario, gasto(LocalDate.of(2026, 11, 4)))
        assertThrows<ReglaNegocioException> { s.crear(usuario, gasto(LocalDate.of(2026, 11, 5))) }
    }

    @Test
    fun `el cambio de mes se decide en la zona de negocio`() {
        todosLosMesesAbiertos()
        guardarDevuelveElMovimiento()
        // 2026-12-01T06:59:59Z = 2026-11-30 23:59:59 en Mazatlán: diciembre aun no empieza.
        val s = servicio(reloj("2026-12-01T06:59:59Z"))

        assertThrows<ReglaNegocioException> { s.crear(usuario, gasto(LocalDate.of(2026, 12, 1))) }
        s.crear(usuario, gasto(LocalDate.of(2026, 11, 30)))
    }

    @Test
    fun `rechaza fechas anteriores al limite`() {
        todosLosMesesAbiertos()
        val error = assertThrows<ReglaNegocioException> { servicio().crear(usuario, gasto(LocalDate.of(1999, 12, 31))) }

        assertEquals("FECHA_INVALIDA", error.codigo)
    }

    // --- Periodo cerrado

    @Test
    fun `no se crea un movimiento en un periodo cerrado`() {
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, any()) } returns periodo(octubre, EstadoPeriodo.CERRADO)

        val error = assertThrows<ConflictoException> { servicio().crear(usuario, gasto(LocalDate.of(2026, 10, 20))) }

        assertEquals("PERIODO_CERRADO", error.codigo)
        verify(exactly = 0) { movimientos.guardar(any(), any(), any()) }
    }

    @Test
    fun `no se edita un movimiento cuyo mes de origen esta cerrado`() {
        val actual = movimiento(5, gasto(LocalDate.of(2026, 10, 20)))
        every { movimientos.buscar(usuario, 5) } returns actual
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, any()) } returns periodo(octubre, EstadoPeriodo.CERRADO)

        assertThrows<ConflictoException> { servicio().actualizar(usuario, 5, gasto(LocalDate.of(2026, 10, 21))) }

        verify(exactly = 0) { movimientos.reemplazar(any(), any(), any(), any()) }
    }

    @Test
    fun `no se mueve un movimiento hacia un mes cerrado`() {
        val actual = movimiento(5, gasto(LocalDate.of(2026, 11, 2)))
        every { movimientos.buscar(usuario, 5) } returns actual
        every { periodos.obtenerOCrearBloqueado(usuario, noviembre, any()) } returns periodo(noviembre)
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, any()) } returns periodo(octubre, EstadoPeriodo.CERRADO)

        assertThrows<ConflictoException> { servicio().actualizar(usuario, 5, gasto(LocalDate.of(2026, 10, 20))) }

        verify(exactly = 0) { movimientos.reemplazar(any(), any(), any(), any()) }
    }

    @Test
    fun `al editar entre dos meses se bloquean en orden cronologico`() {
        val actual = movimiento(5, gasto(LocalDate.of(2026, 11, 2)))
        every { movimientos.buscar(usuario, 5) } returns actual
        todosLosMesesAbiertos()
        every { movimientos.reemplazar(usuario, 5, any(), any()) } answers { movimiento(5, thirdArg()) }

        servicio().actualizar(usuario, 5, gasto(LocalDate.of(2026, 10, 20)))

        verifyOrder {
            periodos.obtenerOCrearBloqueado(usuario, octubre, any())
            periodos.obtenerOCrearBloqueado(usuario, noviembre, any())
        }
    }

    @Test
    fun `no se elimina un movimiento de un periodo cerrado`() {
        every { movimientos.buscar(usuario, 5) } returns movimiento(5, gasto(LocalDate.of(2026, 10, 20)))
        every { periodos.obtenerOCrearBloqueado(usuario, octubre, any()) } returns periodo(octubre, EstadoPeriodo.CERRADO)

        assertThrows<ConflictoException> { servicio().eliminar(usuario, 5) }

        verify(exactly = 0) { movimientos.eliminar(any(), any()) }
    }

    @Test
    fun `se elimina un movimiento de un periodo abierto`() {
        every { movimientos.buscar(usuario, 5) } returns movimiento(5, gasto(LocalDate.of(2026, 10, 20)))
        todosLosMesesAbiertos()
        every { movimientos.eliminar(usuario, 5) } returns true

        servicio().eliminar(usuario, 5)

        verify(exactly = 1) { movimientos.eliminar(usuario, 5) }
    }

    // --- Propiedad

    @Test
    fun `un movimiento ajeno o inexistente es indistinguible y no toca nada`() {
        every { movimientos.buscar(otroUsuario, 5) } returns null
        val s = servicio()

        assertThrows<RecursoNoEncontradoException> { s.obtener(otroUsuario, 5) }
        assertThrows<RecursoNoEncontradoException> { s.actualizar(otroUsuario, 5, gasto(LocalDate.of(2026, 10, 20))) }
        assertThrows<RecursoNoEncontradoException> { s.eliminar(otroUsuario, 5) }

        verify(exactly = 0) { periodos.obtenerOCrearBloqueado(any(), any(), any()) }
        verify(exactly = 0) { movimientos.reemplazar(any(), any(), any(), any()) }
        verify(exactly = 0) { movimientos.eliminar(any(), any()) }
    }

    @Test
    fun `un pago no puede asociarse a una deuda de otro usuario`() {
        every { deudas.buscar(usuario, 77) } returns null // la deuda 77 es de otro usuario
        val pago = DatosMovimiento(TipoMovimiento.PAGO_DEUDA, bd("500"), LocalDate.of(2026, 11, 1), deudaId = 77)

        assertThrows<RecursoNoEncontradoException> { servicio().crear(usuario, pago) }

        verify(exactly = 0) { periodos.obtenerOCrearBloqueado(any(), any(), any()) }
        verify(exactly = 0) { movimientos.guardar(any(), any(), any()) }
    }

    @Test
    fun `un pago a una deuda propia se registra`() {
        every { deudas.buscar(usuario, 7) } returns Deuda(7, usuario, bd("5000"), bd("900"), true)
        todosLosMesesAbiertos()
        guardarDevuelveElMovimiento()
        val pago = DatosMovimiento(TipoMovimiento.PAGO_DEUDA, bd("900"), LocalDate.of(2026, 11, 1), deudaId = 7)

        servicio().crear(usuario, pago)

        verify(exactly = 1) { movimientos.guardar(usuario, pago, any()) }
    }

    @Test
    fun `crear sella creado_en con el reloj de negocio`() {
        todosLosMesesAbiertos()
        guardarDevuelveElMovimiento()

        servicio().crear(usuario, gasto(LocalDate.of(2026, 11, 3)))

        verify { movimientos.guardar(usuario, any(), Instant.parse(MEDIODIA_3_NOV_2026)) }
    }

    // --- Listado

    @Test
    fun `la paginacion valida sus limites`() {
        val s = servicio()

        assertThrows<ReglaNegocioException> { s.listar(usuario, FiltroMovimientos(), pagina = -1) }
        assertThrows<ReglaNegocioException> { s.listar(usuario, FiltroMovimientos(), tamano = 0) }
        assertThrows<ReglaNegocioException> { s.listar(usuario, FiltroMovimientos(), tamano = 101) }
    }
}
