package com.finsana.finanzas.domain

import com.finsana.IntegracionBase
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.RecursoNoEncontradoException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Flujo completo de captura, cierre, saldos declarados y reapertura sobre PostgreSQL real, con los
 * servicios reales (transacciones incluidas). Cada prueba usa usuarios propios.
 */
@Testcontainers(disabledWithoutDocker = true)
class CicloPeriodoIntegrationTest : IntegracionBase() {

    @Autowired lateinit var movimientoService: MovimientoService
    @Autowired lateinit var resumenService: ResumenPeriodoService
    @Autowired lateinit var periodoService: PeriodoService
    @Autowired lateinit var gastoReferenciaService: GastoReferenciaService
    @Autowired lateinit var indicadores: IndicadorFinancieroService
    @Autowired lateinit var deudaService: DeudaService
    @Autowired lateinit var activoService: ActivoService
    @Autowired lateinit var txManager: PlatformTransactionManager

    private val julio = YearMonth.of(2026, 7)
    private val agosto = YearMonth.of(2026, 8)
    private val septiembre = YearMonth.of(2026, 9)
    private val octubre = YearMonth.of(2026, 10)

    @BeforeEach
    fun relojPorDefecto() = fijarReloj() // 2026-11-03 12:00 en Mazatlán

    private fun bd(v: String) = BigDecimal(v)

    private fun ingreso(fecha: String, monto: String) =
        DatosMovimiento(TipoMovimiento.INGRESO, bd(monto), LocalDate.parse(fecha), CategoriaMovimiento.SALARIO)

    private fun gasto(fecha: String, monto: String, categoria: CategoriaMovimiento) =
        DatosMovimiento(TipoMovimiento.GASTO, bd(monto), LocalDate.parse(fecha), categoria)

    private fun pago(fecha: String, monto: String, deudaId: Long) =
        DatosMovimiento(TipoMovimiento.PAGO_DEUDA, bd(monto), LocalDate.parse(fecha), deudaId = deudaId)

    private fun valor(c: Calculo): BigDecimal = assertIs<Calculo.Valor>(c).valor

    private fun declaracionDe(u: Long, fecha: LocalDate, estimado: String? = null): DeclaracionSaldos {
        val ofrecida = periodoService.ofrecerSaldosActuales(u).posicion
        return DeclaracionSaldos(fecha, ProcedenciaSaldos.CONFIRMADO_USUARIO, ofrecida, estimado?.let { bd(it) })
    }

    // --- Escenario completo

    @Test
    fun `captura, cierre, saldos declarados, reapertura y nuevo cierre de un mes`() {
        val u = crearUsuario()
        val deuda = crearDeuda(u, "20000", "900")
        val cuenta = crearActivo(u, "LIQUIDO", "7200")
        crearActivo(u, "INVERSION", "5000")
        activoService.definirReservaEmergencia(u, cuenta, true)

        // 1) Captura: los totales salen de los movimientos, sin capturar ningún total.
        movimientoService.crear(u, ingreso("2026-10-05", "3000"))
        val vivienda = movimientoService.crear(u, gasto("2026-10-06", "800", CategoriaMovimiento.VIVIENDA))
        movimientoService.crear(u, gasto("2026-10-10", "700", CategoriaMovimiento.ENTRETENIMIENTO))
        movimientoService.crear(u, pago("2026-10-15", "900", deuda))

        val abierto = resumenService.resumen(u, octubre)
        assertEquals(EstadoPeriodo.ABIERTO, abierto.estado)
        assertTrue(abierto.parcial)
        assertEquals(0, bd("3000").compareTo(abierto.flujo.ingresosNetos))
        assertEquals(0, bd("1500").compareTo(abierto.flujo.gastosConsumo))
        assertEquals(0, bd("900").compareTo(abierto.flujo.pagosDeudaReales))
        assertEquals(0, bd("2400").compareTo(abierto.flujo.egresosTotales))
        assertEquals(0, bd("600").compareTo(abierto.flujo.excedente))
        assertEquals(bd("20.00"), valor(indicadores.tasaExcedente(abierto.flujo)))

        // 2) Un pago no toca el saldo de la deuda; el saldo cambia solo con la operación explícita.
        assertEquals(0, bd("20000").compareTo(saldoDeuda(deuda)))
        deudaService.actualizarSaldo(u, deuda, bd("19100"))
        assertEquals(0, bd("19100").compareTo(saldoDeuda(deuda)))

        // 3) Cierre: el mes terminó. Bloquea los movimientos y no exige saldos.
        assertEquals(EstadoPeriodo.CERRADO, periodoService.cerrar(u, octubre).estado)
        val cerrado = resumenService.resumen(u, octubre)
        assertFalse(cerrado.parcial)
        val conflicto = assertThrows<ConflictoException> { movimientoService.crear(u, gasto("2026-10-20", "50", CategoriaMovimiento.SALUD)) }
        assertEquals("PERIODO_CERRADO", conflicto.codigo)
        assertThrows<ConflictoException> { movimientoService.actualizar(u, vivienda.id, gasto("2026-10-06", "999", CategoriaMovimiento.VIVIENDA)) }
        assertThrows<ConflictoException> { movimientoService.eliminar(u, vivienda.id) }
        assertEquals(0, bd("800").compareTo(movimientoService.obtener(u, vivienda.id).datos.monto)) // intacto

        // 4) Sin saldos declarados: consultable y cerrado, pero sin datos suficientes. Los saldos actuales
        //    se ofrecen como ayuda y NO se guardan solos.
        val ofrecida = periodoService.ofrecerSaldosActuales(u)
        assertEquals(0, bd("7200").compareTo(ofrecida.posicion.reservaEmergencia))
        assertEquals(null, periodoService.saldos(u, octubre))
        assertEquals(
            SuficienciaPeriodo.Insuficiente(listOf(MotivoInsuficiencia.SALDOS_NO_DECLARADOS)),
            periodoService.evaluarSuficiencia(u, octubre),
        )

        // 5) El usuario confirma los saldos al cierre del mes (31 de octubre) con un estimado de gasto.
        val fechaCierre = octubre.atEndOfMonth()
        val saldo = periodoService.declararSaldos(u, octubre, declaracionDe(u, fechaCierre, estimado = "1500"))
        assertEquals(fechaCierre, saldo.fechaSaldo)
        assertEquals(ProcedenciaSaldos.CONFIRMADO_USUARIO, saldo.procedencia)
        assertEquals(java.time.Instant.parse("2026-11-03T19:00:00Z"), saldo.capturadoEn) // distinto de fecha_saldo
        val suficiente = assertIs<SuficienciaPeriodo.Suficiente>(periodoService.evaluarSuficiencia(u, octubre))

        // 6) Sin tres meses anteriores confirmados, la referencia es el estimado; la cobertura sale de ahí.
        val referencia = assertIs<ReferenciaGasto.Disponible>(gastoReferenciaService.calcular(u, octubre, suficiente.saldo))
        assertEquals(MetodoGastoReferencia.ESTIMADO_USUARIO, referencia.metodo)
        assertEquals(0, bd("2400").compareTo(referencia.gastoReferenciaMensual)) // 1500 esencial + 900 cuotas
        val calculados = indicadores.calcular(cerrado.flujo, suficiente.saldo.posicion, referencia)
        assertEquals(bd("3.00"), valor(calculados.coberturaEmergencia)) // 7200 / 2400
        assertEquals(bd("30.00"), valor(calculados.cargaDeuda)) // cuotas 900 / ingresos 3000
        assertEquals(bd("20.00"), valor(calculados.tasaExcedente))

        // 7) Reabrir: no borra saldos; exige reconfirmarlos. Ya se pueden corregir movimientos.
        assertEquals(EstadoPeriodo.ABIERTO, periodoService.reabrir(u, octubre).estado)
        val tras = assertNotNull(periodoService.saldos(u, octubre)) // conservados
        assertTrue(tras.requiereReconfirmacion)
        assertEquals(
            SuficienciaPeriodo.Insuficiente(listOf(MotivoInsuficiencia.PERIODO_NO_CERRADO, MotivoInsuficiencia.SALDOS_REQUIEREN_RECONFIRMACION)),
            periodoService.evaluarSuficiencia(u, octubre),
        )
        movimientoService.actualizar(u, vivienda.id, gasto("2026-10-06", "850", CategoriaMovimiento.VIVIENDA))

        // 8) Cerrar de nuevo no basta: los saldos viejos siguen sin reconfirmar hasta que se declaren otra vez.
        periodoService.cerrar(u, octubre)
        assertEquals(
            SuficienciaPeriodo.Insuficiente(listOf(MotivoInsuficiencia.SALDOS_REQUIEREN_RECONFIRMACION)),
            periodoService.evaluarSuficiencia(u, octubre),
        )
        periodoService.declararSaldos(u, octubre, declaracionDe(u, fechaCierre, estimado = "1500"))
        assertIs<SuficienciaPeriodo.Suficiente>(periodoService.evaluarSuficiencia(u, octubre))
    }

    @Test
    fun `un mes en curso no se cierra y su resumen es parcial`() {
        val u = crearUsuario()
        movimientoService.crear(u, ingreso("2026-11-01", "100"))

        assertTrue(resumenService.resumen(u, YearMonth.of(2026, 11)).parcial)
        assertEquals("PERIODO_NO_TERMINADO", assertThrows<ConflictoException> { periodoService.cerrar(u, YearMonth.of(2026, 11)) }.codigo)
    }

    @Test
    fun `una fecha de saldo distinta del cierre de mes se conserva pero no habilita el analisis definitivo`() {
        val u = crearUsuario()
        crearActivo(u, "LIQUIDO", "100")
        periodoService.cerrar(u, octubre)

        val saldo = periodoService.declararSaldos(u, octubre, declaracionDe(u, LocalDate.parse("2026-11-02")))

        assertEquals(LocalDate.parse("2026-11-02"), saldo.fechaSaldo) // no se sustituye por el 31
        assertEquals(
            SuficienciaPeriodo.Insuficiente(listOf(MotivoInsuficiencia.SALDOS_NO_SON_DEL_CIERRE_DEL_MES)),
            periodoService.evaluarSuficiencia(u, octubre),
        )
    }

    // --- Referencia de gasto con historial real

    private fun cerrarMesConGastosEsenciales(u: Long, mes: YearMonth, esencial: String) {
        movimientoService.crear(u, gasto(mes.atDay(5).toString(), esencial, CategoriaMovimiento.VIVIENDA))
        movimientoService.crear(u, gasto(mes.atDay(6).toString(), "5000", CategoriaMovimiento.ENTRETENIMIENTO)) // no esencial
        periodoService.cerrar(u, mes)
    }

    @Test
    fun `con tres meses anteriores cerrados el gasto esencial es el promedio y respeta el cero confirmado`() {
        val u = crearUsuario()
        cerrarMesConGastosEsenciales(u, julio, "1200")
        cerrarMesConGastosEsenciales(u, agosto, "1000")
        cerrarMesConGastosEsenciales(u, septiembre, "1100")
        crearDeuda(u, "1000", "100")
        periodoService.cerrar(u, octubre)
        val saldo = periodoService.declararSaldos(u, octubre, declaracionDe(u, octubre.atEndOfMonth()))

        val r = assertIs<ReferenciaGasto.Disponible>(gastoReferenciaService.calcular(u, octubre, saldo))

        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, r.metodo)
        assertEquals(listOf(julio, agosto, septiembre), r.mesesUtilizados)
        assertEquals(0, bd("1100").compareTo(r.gastoEsencialMensual))
        assertEquals(0, bd("100").compareTo(r.cuotasPrevistas))
        assertEquals(0, bd("1200").compareTo(r.gastoReferenciaMensual))
    }

    @Test
    fun `un mes anterior reabierto deja de contar y sin estimado no hay referencia`() {
        val u = crearUsuario()
        cerrarMesConGastosEsenciales(u, julio, "1200")
        cerrarMesConGastosEsenciales(u, agosto, "1000")
        cerrarMesConGastosEsenciales(u, septiembre, "1100")
        periodoService.reabrir(u, agosto) // vuelve a ser ausencia de dato confirmado
        periodoService.cerrar(u, octubre)
        val saldo = periodoService.declararSaldos(u, octubre, declaracionDe(u, octubre.atEndOfMonth()))

        assertEquals(
            ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO),
            gastoReferenciaService.calcular(u, octubre, saldo),
        )
    }

    // --- Aislamiento por propietario en los servicios

    @Test
    fun `un usuario no puede alterar los datos de otro a traves de los servicios`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val deudaDeA = crearDeuda(a, "5000", "500")
        val cuentaDeA = crearActivo(a, "LIQUIDO", "1000")
        val delA = movimientoService.crear(a, gasto("2026-10-10", "100", CategoriaMovimiento.SALUD))

        assertThrows<RecursoNoEncontradoException> { movimientoService.obtener(b, delA.id) }
        assertThrows<RecursoNoEncontradoException> { movimientoService.actualizar(b, delA.id, gasto("2026-10-10", "1", CategoriaMovimiento.SALUD)) }
        assertThrows<RecursoNoEncontradoException> { movimientoService.eliminar(b, delA.id) }
        assertThrows<RecursoNoEncontradoException> { movimientoService.crear(b, pago("2026-10-10", "50", deudaDeA)) } // deuda ajena
        assertThrows<RecursoNoEncontradoException> { deudaService.actualizarSaldo(b, deudaDeA, bd("1")) }
        assertThrows<RecursoNoEncontradoException> { activoService.definirReservaEmergencia(b, cuentaDeA, true) }

        assertEquals(0, bd("100").compareTo(movimientoService.obtener(a, delA.id).datos.monto))
        assertEquals(0, bd("5000").compareTo(saldoDeuda(deudaDeA)))
        assertEquals(0L, movimientoService.listar(b, FiltroMovimientos()).total)
        assertEquals(0L, resumenService.resumen(b, octubre).cantidadMovimientos)
    }

    @Test
    fun `cerrar el periodo de un usuario no cierra el de otro`() {
        val a = crearUsuario()
        val b = crearUsuario()

        periodoService.cerrar(a, octubre)

        assertEquals(EstadoPeriodo.CERRADO, periodoService.estado(a, octubre))
        assertEquals(EstadoPeriodo.ABIERTO, periodoService.estado(b, octubre))
        movimientoService.crear(b, gasto("2026-10-10", "10", CategoriaMovimiento.SALUD)) // b sigue pudiendo capturar
        assertThrows<ConflictoException> { movimientoService.crear(a, gasto("2026-10-10", "10", CategoriaMovimiento.SALUD)) }
    }

    // --- Consistencia transaccional

    @Test
    fun `una edicion rechazada no deja cambios parciales`() {
        val u = crearUsuario()
        periodoService.cerrar(u, octubre)
        val deNoviembre = movimientoService.crear(u, gasto("2026-11-02", "100", CategoriaMovimiento.SALUD))

        // Mover el movimiento a un mes cerrado debe fallar sin tocar nada.
        assertThrows<ConflictoException> { movimientoService.actualizar(u, deNoviembre.id, gasto("2026-10-20", "999", CategoriaMovimiento.SALUD)) }

        val despues = movimientoService.obtener(u, deNoviembre.id).datos
        assertEquals(LocalDate.parse("2026-11-02"), despues.fecha)
        assertEquals(0, bd("100").compareTo(despues.monto))
        assertEquals(0L, resumenService.resumen(u, octubre).cantidadMovimientos)
    }

    @Test
    fun `un cierre espera a una escritura en curso aunque la cabecera del mes ya exista`() {
        // Este es el caso que depende del bloqueo de fila (SELECT ... FOR UPDATE): la cabecera ya está
        // confirmada, así que ni el INSERT ni la lectura se bloquean entre sí sin ese bloqueo explícito.
        val u = crearUsuario()
        movimientoService.crear(u, gasto("2026-10-09", "10", CategoriaMovimiento.SALUD)) // crea y confirma la cabecera

        cierreContraEscrituraConcurrente(u, movimientosPrevios = 1L)
    }

    @Test
    fun `un cierre espera a una escritura en curso que crea la cabecera del mes`() {
        cierreContraEscrituraConcurrente(crearUsuario(), movimientosPrevios = 0L)
    }

    private fun cierreContraEscrituraConcurrente(u: Long, movimientosPrevios: Long) {
        val ejecutor = Executors.newFixedThreadPool(2)
        val escrituraIniciada = CountDownLatch(1)
        val liberarEscritura = CountDownLatch(1)
        try {
            // Transacción A: crea un movimiento de octubre y NO termina todavía (mantiene el bloqueo de la cabecera).
            val escritura = ejecutor.submit {
                TransactionTemplate(txManager).execute {
                    movimientoService.crear(u, gasto("2026-10-10", "100", CategoriaMovimiento.SALUD))
                    escrituraIniciada.countDown()
                    liberarEscritura.await(30, TimeUnit.SECONDS)
                }
            }
            assertTrue(escrituraIniciada.await(30, TimeUnit.SECONDS))

            // Transacción B: intenta cerrar el mismo mes; debe quedar esperando a A.
            val cierre = ejecutor.submit<Periodo> { periodoService.cerrar(u, octubre) }
            Thread.sleep(700)
            assertFalse(cierre.isDone, "El cierre no debería completarse mientras la escritura no confirma")

            liberarEscritura.countDown()
            escritura.get(30, TimeUnit.SECONDS)
            assertEquals(EstadoPeriodo.CERRADO, cierre.get(30, TimeUnit.SECONDS).estado)

            // El movimiento entró antes del cierre; el siguiente ya es rechazado.
            assertEquals(movimientosPrevios + 1, resumenService.resumen(u, octubre).cantidadMovimientos)
            assertThrows<ConflictoException> { movimientoService.crear(u, gasto("2026-10-11", "50", CategoriaMovimiento.SALUD)) }
            assertEquals(movimientosPrevios + 1, resumenService.resumen(u, octubre).cantidadMovimientos)
        } finally {
            liberarEscritura.countDown()
            ejecutor.shutdownNow()
        }
    }

    @AfterEach
    fun restaurarReloj() = fijarReloj()
}
