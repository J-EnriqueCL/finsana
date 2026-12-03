package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.Fixtures.MEDIODIA_3_NOV_2026
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.reloj
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import kotlin.test.assertEquals

class OperacionesPatrimonioTest {

    private val ahora = Instant.parse(MEDIODIA_3_NOV_2026)
    private val usuario = 1L
    private val otro = 2L

    // --- Validación de datos capturados

    @Test
    fun `los datos de deuda, activo y pasivo validan nombre e importes`() {
        assertThrows<ReglaNegocioException> { DatosDeuda("", TipoDeuda.OTRA, bd("1"), bd("1")) }
        assertThrows<ReglaNegocioException> { DatosDeuda("x".repeat(121), TipoDeuda.OTRA, bd("1"), bd("1")) }
        assertThrows<ReglaNegocioException> { DatosDeuda("D", TipoDeuda.OTRA, bd("-1"), bd("1")) }
        assertThrows<ReglaNegocioException> { DatosDeuda("D", TipoDeuda.OTRA, bd("1.001"), bd("1")) }
        assertThrows<ReglaNegocioException> { DatosDeuda("D", TipoDeuda.OTRA, bd("1"), bd("1"), tasaInteresAnual = bd("10000")) }
        assertThrows<ReglaNegocioException> { DatosActivo("  ", TipoActivo.LIQUIDO, bd("1")) }
        assertThrows<ReglaNegocioException> { DatosActivo("A", TipoActivo.LIQUIDO, bd("-0.01")) }
        assertThrows<ReglaNegocioException> { EdicionActivo("A", bd("1000000000000")) }
        assertThrows<ReglaNegocioException> { DatosPasivo("P", bd("-5")) }
        DatosDeuda("D", TipoDeuda.OTRA, bd("0"), bd("0"), tasaInteresAnual = bd("9999.99"))
        DatosActivo("A", TipoActivo.OTRO, bd("999999999999.99"))
    }

    // --- Deudas

    private val deudas = mockk<DeudaRepositorio>()
    private val servicioDeudas = DeudaService(deudas, reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)
    private val deuda = Deuda(7, usuario, bd("5000"), bd("500"), true, "Tarjeta", TipoDeuda.TARJETA_CREDITO, bd("45"))

    @Test
    fun `crear una deuda delega con el propietario recibido y el reloj de negocio`() {
        val datos = DatosDeuda("Tarjeta", TipoDeuda.TARJETA_CREDITO, bd("5000"), bd("500"))
        every { deudas.crear(usuario, datos, ahora) } returns deuda

        assertEquals(deuda, servicioDeudas.crear(usuario, datos))
    }

    @Test
    fun `una deuda ajena o inexistente es indistinguible`() {
        every { deudas.buscar(otro, 7) } returns null
        every { deudas.editar(otro, 7, any(), any()) } returns null
        every { deudas.actualizarSaldo(otro, 7, any(), any()) } returns false

        assertThrows<RecursoNoEncontradoException> { servicioDeudas.obtener(otro, 7) }
        assertThrows<RecursoNoEncontradoException> { servicioDeudas.editar(otro, 7, EdicionDeuda("X", TipoDeuda.OTRA, bd("1"))) }
        assertThrows<RecursoNoEncontradoException> { servicioDeudas.actualizarSaldo(otro, 7, bd("1")) }
    }

    @Test
    fun `el saldo se actualiza solo con importes validos`() {
        every { deudas.actualizarSaldo(usuario, 7, bd("100.50"), ahora) } returns true

        servicioDeudas.actualizarSaldo(usuario, 7, bd("100.50"))

        assertThrows<ReglaNegocioException> { servicioDeudas.actualizarSaldo(usuario, 7, bd("-1")) }
        assertThrows<ReglaNegocioException> { servicioDeudas.actualizarSaldo(usuario, 7, bd("1.001")) }
        verify(exactly = 1) { deudas.actualizarSaldo(any(), any(), any(), any()) }
    }

    @Test
    fun `listar deudas pasa el filtro de activas`() {
        every { deudas.listar(usuario, false) } returns listOf(deuda.copy(activa = false))
        every { deudas.listar(usuario, null) } returns listOf(deuda)

        assertEquals(false, servicioDeudas.listar(usuario, false).single().activa)
        assertEquals(1, servicioDeudas.listar(usuario).size)
    }

    // --- Activos y reserva

    private val activos = mockk<ActivoRepositorio>()
    private val servicioActivos = ActivoService(activos, reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)
    private val liquido = Activo(3, usuario, TipoActivo.LIQUIDO, bd("1000"), false, "Cuenta")
    private val inversion = Activo(4, usuario, TipoActivo.INVERSION, bd("1000"), false, "Fondo")

    @Test
    fun `solo un activo liquido propio puede marcarse como reserva`() {
        every { activos.buscar(usuario, 4) } returns inversion
        every { activos.buscar(usuario, 3) } returnsMany listOf(liquido, liquido.copy(esReservaEmergencia = true))
        every { activos.definirReservaEmergencia(usuario, 3, true, ahora) } returns true

        val error = assertThrows<ReglaNegocioException> { servicioActivos.definirReservaEmergencia(usuario, 4, true) }
        assertEquals("RESERVA_NO_LIQUIDA", error.codigo)
        verify(exactly = 0) { activos.definirReservaEmergencia(usuario, 4, any(), any()) }

        assertEquals(true, servicioActivos.definirReservaEmergencia(usuario, 3, true).esReservaEmergencia)
    }

    @Test
    fun `desmarcar la reserva de un activo no liquido no es un error`() {
        every { activos.buscar(usuario, 4) } returns inversion
        every { activos.definirReservaEmergencia(usuario, 4, false, ahora) } returns true

        servicioActivos.definirReservaEmergencia(usuario, 4, false)

        verify(exactly = 1) { activos.definirReservaEmergencia(usuario, 4, false, ahora) }
    }

    @Test
    fun `un activo ajeno es indistinguible de uno inexistente en todas las operaciones`() {
        every { activos.buscar(otro, 3) } returns null
        every { activos.editar(otro, 3, any(), any()) } returns null
        every { activos.eliminar(otro, 3) } returns false

        assertThrows<RecursoNoEncontradoException> { servicioActivos.obtener(otro, 3) }
        assertThrows<RecursoNoEncontradoException> { servicioActivos.editar(otro, 3, EdicionActivo("X", bd("1"))) }
        assertThrows<RecursoNoEncontradoException> { servicioActivos.eliminar(otro, 3) }
        assertThrows<RecursoNoEncontradoException> { servicioActivos.definirReservaEmergencia(otro, 3, true) }
        verify(exactly = 0) { activos.definirReservaEmergencia(any(), any(), any(), any()) }
    }

    // --- Pasivos

    private val pasivos = mockk<PasivoRepositorio>()
    private val servicioPasivos = PasivoService(pasivos, reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)

    @Test
    fun `un pasivo ajeno es indistinguible de uno inexistente`() {
        every { pasivos.buscar(otro, 5) } returns null
        every { pasivos.editar(otro, 5, any(), any()) } returns null
        every { pasivos.eliminar(otro, 5) } returns false

        assertThrows<RecursoNoEncontradoException> { servicioPasivos.obtener(otro, 5) }
        assertThrows<RecursoNoEncontradoException> { servicioPasivos.editar(otro, 5, DatosPasivo("P", bd("1"))) }
        assertThrows<RecursoNoEncontradoException> { servicioPasivos.eliminar(otro, 5) }
    }

    // --- Consulta con resumen del conjunto filtrado

    @Test
    fun `la consulta resume todo el conjunto filtrado y no la pagina`() {
        val movimientos = mockk<MovimientoRepositorio>()
        val servicio = MovimientoService(movimientos, mockk(), mockk(), reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)
        val filtro = FiltroMovimientos(mes = java.time.YearMonth.of(2026, 11))
        every { movimientos.listar(usuario, filtro, 0, 2) } returns Pagina(emptyList(), total = 5, pagina = 0, tamano = 2)
        every { movimientos.totalesFiltrados(usuario, filtro) } returns listOf(
            TotalMovimientos(TipoMovimiento.GASTO, CategoriaMovimiento.ALIMENTACION, bd("30.00"), 2),
            TotalMovimientos(TipoMovimiento.GASTO, CategoriaMovimiento.TRANSPORTE, bd("30.00"), 1),
            TotalMovimientos(TipoMovimiento.INGRESO, CategoriaMovimiento.SALARIO, bd("1000.00"), 1),
            TotalMovimientos(TipoMovimiento.PAGO_DEUDA, null, bd("50.00"), 1),
        )

        val consulta = servicio.consultar(usuario, filtro, 0, 2)

        assertEquals(5L, consulta.pagina.total)
        assertEquals(bd("60.00"), consulta.resumen.gastosConsumo)
        assertEquals(bd("1000.00"), consulta.resumen.ingresosNetos)
        assertEquals(bd("50.00"), consulta.resumen.pagosDeudaReales)
        assertEquals(5L, consulta.resumen.cantidad)
    }

    @Test
    fun `una consulta sin resultados tiene resumen en cero`() {
        val movimientos = mockk<MovimientoRepositorio>()
        val servicio = MovimientoService(movimientos, mockk(), mockk(), reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)
        every { movimientos.listar(usuario, any(), 0, 20) } returns Pagina(emptyList(), 0, 0, 20)
        every { movimientos.totalesFiltrados(usuario, any()) } returns emptyList()

        val resumen = servicio.consultar(usuario, FiltroMovimientos()).resumen

        assertEquals(0, resumen.gastosConsumo.signum())
        assertEquals(0L, resumen.cantidad)
    }
}
