package com.finsana.finanzas.infrastructure

import com.finsana.IntegracionBase
import com.finsana.finanzas.domain.ActivoService
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.SaldoPeriodoRepositorio
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Testcontainers(disabledWithoutDocker = true)
class PersistenciaIntegrationTest : IntegracionBase() {

    @Autowired lateinit var movimientos: MovimientoRepositorio
    @Autowired lateinit var periodos: PeriodoRepositorio
    @Autowired lateinit var saldos: SaldoPeriodoRepositorio
    @Autowired lateinit var patrimonio: PosicionPatrimonialRepositorio
    @Autowired lateinit var activoService: ActivoService
    @Autowired lateinit var txManager: PlatformTransactionManager
    @Autowired lateinit var entorno: Environment

    private val ahora = Instant.parse("2026-11-03T19:00:00Z")
    private val octubre = YearMonth.of(2026, 10)

    @BeforeEach
    fun relojPorDefecto() = fijarReloj()

    private fun bd(v: String) = BigDecimal(v)

    private fun gasto(fecha: String, monto: String = "10.00", categoria: CategoriaMovimiento = CategoriaMovimiento.ALIMENTACION) =
        DatosMovimiento(TipoMovimiento.GASTO, bd(monto), LocalDate.parse(fecha), categoria = categoria)

    private fun <T> enTransaccion(bloque: () -> T): T = TransactionTemplate(txManager).execute { bloque() }!!

    @Test
    fun `Hibernate solo valida el esquema, nunca lo modifica`() {
        assertEquals("validate", entorno.getProperty("spring.jpa.hibernate.ddl-auto"))
    }

    // --- Aislamiento por propietario

    @Test
    fun `un usuario no puede ver, editar ni borrar los movimientos de otro`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val delA = movimientos.guardar(a, gasto("2026-10-10"), ahora)

        assertNull(movimientos.buscar(b, delA.id))
        assertNull(movimientos.reemplazar(b, delA.id, gasto("2026-10-11", "999.00"), ahora))
        assertEquals(false, movimientos.eliminar(b, delA.id))
        assertEquals(0L, movimientos.listar(b, FiltroMovimientos(), 0, 50).total)

        val intacto = assertNotNull(movimientos.buscar(a, delA.id))
        assertEquals(LocalDate.parse("2026-10-10"), intacto.datos.fecha)
        assertEquals(0, bd("10.00").compareTo(intacto.datos.monto))
    }

    // --- Filtros, bordes de mes, orden y paginacion

    @Test
    fun `filtra por mes con limites exactos, por tipo y por categoria`() {
        val u = crearUsuario()
        movimientos.guardar(u, gasto("2026-09-30"), ahora) // fuera: mes anterior
        val primero = movimientos.guardar(u, gasto("2026-10-01"), ahora)
        val ultimo = movimientos.guardar(u, gasto("2026-10-31"), ahora)
        movimientos.guardar(u, gasto("2026-11-01"), ahora) // fuera: mes siguiente
        val ingreso = movimientos.guardar(
            u, DatosMovimiento(TipoMovimiento.INGRESO, bd("3000"), LocalDate.parse("2026-10-15"), CategoriaMovimiento.SALARIO), ahora,
        )

        val deOctubre = movimientos.listar(u, FiltroMovimientos(mes = octubre), 0, 50)
        assertEquals(setOf(primero.id, ultimo.id, ingreso.id), deOctubre.elementos.map { it.id }.toSet())

        val gastosDeOctubre = movimientos.listar(u, FiltroMovimientos(mes = octubre, tipo = TipoMovimiento.GASTO), 0, 50)
        assertEquals(listOf(ultimo.id, primero.id), gastosDeOctubre.elementos.map { it.id }) // fecha descendente

        val salarios = movimientos.listar(u, FiltroMovimientos(categoria = CategoriaMovimiento.SALARIO), 0, 50)
        assertEquals(listOf(ingreso.id), salarios.elementos.map { it.id })

        assertEquals(5L, movimientos.listar(u, FiltroMovimientos(), 0, 50).total)
    }

    @Test
    fun `ordena por fecha e id descendentes y pagina sin repetir ni omitir`() {
        val u = crearUsuario()
        val ids = (1..5).map { movimientos.guardar(u, gasto("2026-10-10"), ahora).id }

        val paginas = (0..2).map { movimientos.listar(u, FiltroMovimientos(), it, 2) }

        assertEquals(5L, paginas[0].total)
        assertEquals(listOf(2, 2, 1), paginas.map { it.elementos.size })
        assertEquals(ids.reversed(), paginas.flatMap { it.elementos }.map { it.id })
    }

    // --- Totales calculados desde movimientos

    @Test
    fun `los totales son exactos con BigDecimal y respetan los limites del periodo`() {
        val u = crearUsuario()
        movimientos.guardar(u, gasto("2026-10-05", "10.10", CategoriaMovimiento.VIVIENDA), ahora)
        movimientos.guardar(u, gasto("2026-10-06", "20.20", CategoriaMovimiento.VIVIENDA), ahora)
        movimientos.guardar(u, gasto("2026-10-07", "0.01", CategoriaMovimiento.VIVIENDA), ahora)
        movimientos.guardar(u, gasto("2026-09-30", "500.00", CategoriaMovimiento.VIVIENDA), ahora) // fuera
        movimientos.guardar(u, gasto("2026-11-01", "500.00", CategoriaMovimiento.VIVIENDA), ahora) // fuera
        val deuda = crearDeuda(u, "1000", "100")
        movimientos.guardar(u, DatosMovimiento(TipoMovimiento.PAGO_DEUDA, bd("90.00"), LocalDate.parse("2026-10-20"), deudaId = deuda), ahora)

        val totales = movimientos.totales(u, LocalDate.parse("2026-10-01"), LocalDate.parse("2026-11-01"))

        val vivienda = totales.single { it.categoria == CategoriaMovimiento.VIVIENDA }
        assertEquals(bd("30.31"), vivienda.total)
        assertEquals(3L, vivienda.cantidad)
        val pagos = totales.single { it.tipo == TipoMovimiento.PAGO_DEUDA }
        assertNull(pagos.categoria)
        assertEquals(bd("90.00"), pagos.total)
    }

    @Test
    fun `los totales filtrados cubren todo el conjunto que cumple el filtro y solo del propietario`() {
        val u = crearUsuario()
        val otro = crearUsuario()
        val deuda = crearDeuda(u, "1000", "100")
        movimientos.guardar(u, gasto("2026-10-05", "10.10", CategoriaMovimiento.ALIMENTACION), ahora)
        movimientos.guardar(u, gasto("2026-10-06", "20.20", CategoriaMovimiento.ALIMENTACION), ahora)
        movimientos.guardar(u, gasto("2026-11-01", "5.05", CategoriaMovimiento.TRANSPORTE), ahora)
        movimientos.guardar(u, DatosMovimiento(TipoMovimiento.INGRESO, bd("1000.00"), LocalDate.parse("2026-10-07"), CategoriaMovimiento.SALARIO), ahora)
        movimientos.guardar(u, DatosMovimiento(TipoMovimiento.PAGO_DEUDA, bd("50.00"), LocalDate.parse("2026-10-09"), deudaId = deuda), ahora)
        movimientos.guardar(otro, gasto("2026-10-05", "999.00", CategoriaMovimiento.ALIMENTACION), ahora) // ajeno: nunca cuenta

        fun suma(filtro: FiltroMovimientos, tipo: TipoMovimiento): BigDecimal =
            movimientos.totalesFiltrados(u, filtro).filter { it.tipo == tipo }.fold(BigDecimal.ZERO) { a, t -> a + t.total }

        assertEquals(bd("35.35"), suma(FiltroMovimientos(), TipoMovimiento.GASTO))
        assertEquals(bd("30.30"), suma(FiltroMovimientos(mes = octubre), TipoMovimiento.GASTO))
        assertEquals(bd("30.30"), suma(FiltroMovimientos(categoria = CategoriaMovimiento.ALIMENTACION), TipoMovimiento.GASTO))
        assertEquals(bd("1000.00"), suma(FiltroMovimientos(mes = octubre), TipoMovimiento.INGRESO))
        assertEquals(bd("50.00"), suma(FiltroMovimientos(tipo = TipoMovimiento.PAGO_DEUDA), TipoMovimiento.PAGO_DEUDA))
        // Un filtro por tipo excluye a los demás tipos del resumen.
        assertEquals(0, suma(FiltroMovimientos(tipo = TipoMovimiento.GASTO), TipoMovimiento.INGRESO).signum())
        assertEquals(5L, movimientos.totalesFiltrados(u, FiltroMovimientos()).sumOf { it.cantidad })
        assertEquals(0L, movimientos.totalesFiltrados(u, FiltroMovimientos(mes = YearMonth.of(2026, 9))).sumOf { it.cantidad })
    }

    @Test
    fun `los totales filtrados coinciden con la suma del listado completo bajo el mismo filtro`() {
        val u = crearUsuario()
        listOf("2026-10-30" to "10.10", "2026-10-31" to "20.20", "2026-11-01" to "30.30", "2026-11-02" to "40.40").forEach { (f, m) ->
            movimientos.guardar(u, gasto(f, m, CategoriaMovimiento.SALUD), ahora)
        }
        listOf(FiltroMovimientos(), FiltroMovimientos(mes = octubre), FiltroMovimientos(tipo = TipoMovimiento.GASTO)).forEach { filtro ->
            val listados = movimientos.listar(u, filtro, 0, 100).elementos
            val total = movimientos.totalesFiltrados(u, filtro)

            assertEquals(0, listados.fold(BigDecimal.ZERO) { a, m -> a + m.datos.monto }.compareTo(total.fold(BigDecimal.ZERO) { a, t -> a + t.total }), "filtro $filtro")
            assertEquals(listados.size.toLong(), total.sumOf { it.cantidad })
        }
    }

    // --- Cabecera del periodo

    @Test
    fun `la cabecera se crea una sola vez por usuario y mes`() {
        val a = crearUsuario()
        val b = crearUsuario()

        val primera = enTransaccion { periodos.obtenerOCrearBloqueado(a, octubre, ahora) }
        val segunda = enTransaccion { periodos.obtenerOCrearBloqueado(a, octubre, ahora) }
        val deOtro = enTransaccion { periodos.obtenerOCrearBloqueado(b, octubre, ahora) }

        assertEquals(primera.id, segunda.id)
        assertNotEquals(primera.id, deOtro.id)
        assertEquals(EstadoPeriodo.ABIERTO, primera.estado)
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM registro_mensual WHERE usuario_id = ?", Int::class.javaObjectType, a))
    }

    @Test
    fun `los estados solo incluyen los meses con cabecera`() {
        val u = crearUsuario()
        val cabecera = enTransaccion { periodos.obtenerOCrearBloqueado(u, octubre, ahora) }
        enTransaccion { periodos.guardarEstado(cabecera, EstadoPeriodo.CERRADO, ahora, ahora) }

        val estados = periodos.estados(u, listOf(octubre, YearMonth.of(2026, 9)))

        assertEquals(mapOf(octubre to EstadoPeriodo.CERRADO), estados) // septiembre sin cabecera: ausente, no "cero"
    }

    // --- Saldos del periodo: propiedad indirecta

    private fun posicion() = PosicionPatrimonial(bd("10000"), bd("4000"), bd("2000"), bd("3000"), bd("500"), bd("100"), bd("250"))

    /** Compara importes por valor numérico (10000 == 10000.00), no por escala. */
    private fun assertMismaPosicion(esperada: PosicionPatrimonial, real: PosicionPatrimonial) {
        fun igual(nombre: String, e: BigDecimal, r: BigDecimal) = assertEquals(0, e.compareTo(r), "$nombre: esperado $e, real $r")
        igual("activosTotales", esperada.activosTotales, real.activosTotales)
        igual("activosLiquidos", esperada.activosLiquidos, real.activosLiquidos)
        igual("inversiones", esperada.inversiones, real.inversiones)
        igual("reservaEmergencia", esperada.reservaEmergencia, real.reservaEmergencia)
        igual("saldoDeudas", esperada.saldoDeudas, real.saldoDeudas)
        igual("pasivosRegistrados", esperada.pasivosRegistrados, real.pasivosRegistrados)
        igual("cuotasPrevistas", esperada.cuotasPrevistas, real.cuotasPrevistas)
    }

    @Test
    fun `los saldos de un periodo solo los ve su propietario`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val cabeceraA = enTransaccion { periodos.obtenerOCrearBloqueado(a, octubre, ahora) }
        enTransaccion { periodos.obtenerOCrearBloqueado(b, octubre, ahora) }
        val declaracion = DeclaracionSaldos(LocalDate.parse("2026-10-31"), ProcedenciaSaldos.CONFIRMADO_USUARIO, posicion(), bd("1500"))
        enTransaccion { saldos.guardar(cabeceraA, declaracion, ahora) }

        val deA = assertNotNull(saldos.buscar(a, octubre))
        assertMismaPosicion(posicion(), deA.posicion)
        assertEquals(0, bd("1500").compareTo(assertNotNull(deA.gastoEsencialEstimado)))
        assertEquals(ProcedenciaSaldos.CONFIRMADO_USUARIO, deA.procedencia)
        assertEquals(ahora, deA.capturadoEn)
        assertEquals(LocalDate.parse("2026-10-31"), deA.fechaSaldo)
        assertEquals(false, deA.requiereReconfirmacion)
        assertNull(saldos.buscar(b, octubre)) // mismo mes, otro usuario: no ve nada
    }

    @Test
    fun `marcar reconfirmacion conserva los saldos y volver a declararlos limpia la marca`() {
        val u = crearUsuario()
        val cabecera = enTransaccion { periodos.obtenerOCrearBloqueado(u, octubre, ahora) }
        val declaracion = DeclaracionSaldos(LocalDate.parse("2026-10-31"), ProcedenciaSaldos.DECLARADO_USUARIO, posicion())
        enTransaccion { saldos.guardar(cabecera, declaracion, ahora) }

        enTransaccion { saldos.marcarReconfirmacion(cabecera) }
        val marcado = assertNotNull(saldos.buscar(u, octubre))
        assertTrue(marcado.requiereReconfirmacion)
        assertMismaPosicion(posicion(), marcado.posicion) // los valores no se tocaron

        enTransaccion { saldos.guardar(cabecera, declaracion, ahora) }
        assertEquals(false, assertNotNull(saldos.buscar(u, octubre)).requiereReconfirmacion)
    }

    // --- Posicion patrimonial: la reserva no duplica dinero

    @Test
    fun `la posicion actual suma cada peso una sola vez y excluye las deudas inactivas`() {
        val u = crearUsuario()
        val reserva = crearActivo(u, "LIQUIDO", "1000", reserva = true)
        crearActivo(u, "LIQUIDO", "500")
        crearActivo(u, "INVERSION", "2000")
        crearActivo(u, "INMUEBLE", "10000")
        crearDeuda(u, "3000", "200")
        crearDeuda(u, "5000", "100", activa = false) // inactiva: no cuenta
        crearPasivo(u, "400")
        jdbc.update("UPDATE activo SET actualizado_en = ? WHERE id = ?", java.sql.Timestamp.from(Instant.parse("2026-09-01T00:00:00Z")), reserva)

        val actual = patrimonio.actual(u)
        val p = actual.posicion

        assertEquals(bd("13500.00"), p.activosTotales) // la reserva ya está incluida: no se suma otra vez
        assertEquals(bd("1500.00"), p.activosLiquidos)
        assertEquals(bd("2000.00"), p.inversiones)
        assertEquals(bd("1000.00"), p.reservaEmergencia)
        assertEquals(bd("3000.00"), p.saldoDeudas)
        assertEquals(bd("200.00"), p.cuotasPrevistas)
        assertEquals(bd("400.00"), p.pasivosRegistrados)
        assertEquals(bd("3400.00"), p.pasivosTotales)
        assertEquals(bd("10100.00"), p.patrimonio)
        assertEquals(Instant.parse("2026-09-01T00:00:00Z"), actual.actualizadoMasAntiguo)
    }

    @Test
    fun `un usuario sin datos tiene posicion en cero`() {
        val actual = patrimonio.actual(crearUsuario())

        assertEquals(0, actual.posicion.activosTotales.signum())
        assertEquals(0, actual.posicion.patrimonio.signum())
        assertNull(actual.actualizadoMasAntiguo)
    }

    @Test
    fun `la posicion de un usuario no incluye los datos de otro`() {
        val a = crearUsuario()
        val b = crearUsuario()
        crearActivo(a, "LIQUIDO", "1000", reserva = true)
        crearDeuda(a, "500", "50")

        assertEquals(0, patrimonio.actual(b).posicion.activosTotales.signum())
        assertEquals(0, patrimonio.actual(b).posicion.saldoDeudas.signum())
    }

    // --- Reserva de emergencia

    @Test
    fun `solo un activo liquido propio puede marcarse como reserva`() {
        val u = crearUsuario()
        val otro = crearUsuario()
        val liquido = crearActivo(u, "LIQUIDO", "1000")
        val inversion = crearActivo(u, "INVERSION", "1000")

        activoService.definirReservaEmergencia(u, liquido, true)
        assertEquals(bd("1000.00"), patrimonio.actual(u).posicion.reservaEmergencia)

        assertThrows<ReglaNegocioException> { activoService.definirReservaEmergencia(u, inversion, true) }
        assertThrows<RecursoNoEncontradoException> { activoService.definirReservaEmergencia(otro, liquido, false) }
        assertEquals(bd("1000.00"), patrimonio.actual(u).posicion.reservaEmergencia) // el ajeno no la quitó

        activoService.definirReservaEmergencia(u, liquido, false)
        assertEquals(0, patrimonio.actual(u).posicion.reservaEmergencia.signum())
    }
}
