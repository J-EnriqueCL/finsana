package com.finsana.finanzas.domain

import com.finsana.GanchosPruebas
import com.finsana.IntegracionBase
import com.finsana.shared.domain.ConflictoException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.YearMonth
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Consistencia del análisis frente a operaciones concurrentes. Cada prueba PAUSA el análisis justo después de que
 * toma sus bloqueos (gancho de prueba) y comprueba que la operación concurrente espera. Son esperas
 * deterministas: el análisis permanece pausado hasta que la prueba lo libera.
 *
 * Qué demuestran: que, con este protocolo, las operaciones listadas no pueden alterar los meses de la ventana mientras
 * el análisis lee. NO demuestran ausencia de interbloqueos en general: ordenar los bloqueos los reduce, y si PostgreSQL
 * detecta uno, aborta una transacción y la API responde 409 `OPERACION_CONCURRENTE`.
 */
@Testcontainers(disabledWithoutDocker = true)
class AnalisisConcurrenciaIntegrationTest : IntegracionBase() {

    @Autowired lateinit var analisis: AnalisisService
    @Autowired lateinit var txManager: PlatformTransactionManager

    private val julio = YearMonth.of(2026, 7)
    private val agosto = YearMonth.of(2026, 8)
    private val septiembre = YearMonth.of(2026, 9)
    private val octubre = YearMonth.of(2026, 10)

    private val ejecutor = Executors.newFixedThreadPool(4)

    @BeforeEach
    fun prepararEntorno() {
        fijarReloj()
        GanchosPruebas.reiniciar()
    }

    @AfterEach
    fun limpiarEntorno() {
        GanchosPruebas.reiniciar()
        ejecutor.shutdownNow()
        fijarReloj()
    }

    private class Pausa(val dentro: CountDownLatch, val liberar: CountDownLatch)

    /** El próximo análisis se detiene tras tomar sus bloqueos y antes de leer los estados de los meses anteriores. */
    private fun pausarElProximoAnalisis(): Pausa {
        val pausa = Pausa(CountDownLatch(1), CountDownLatch(1))
        GanchosPruebas.antesDeEstados = {
            GanchosPruebas.antesDeEstados = null // solo la primera vez
            pausa.dentro.countDown()
            pausa.liberar.await(30, TimeUnit.SECONDS)
        }
        return pausa
    }

    private fun esperarSinTerminar(f: Future<*>, mensaje: String) {
        Thread.sleep(700)
        assertFalse(f.isDone, mensaje)
    }

    private fun filasAnalisis(usuario: Long): Int =
        jdbc.queryForObject("SELECT count(*) FROM analisis_financiero WHERE usuario_id = ?", Int::class.javaObjectType, usuario)!!

    /** Analiza en un hilo, espera a que esté pausado y devuelve las piezas para operar en paralelo. */
    private fun analisisPausado(usuario: Long): Pair<Future<AnalisisFinanciero>, Pausa> {
        val pausa = pausarElProximoAnalisis()
        val futuro = ejecutor.submit<AnalisisFinanciero> { analisis.calcular(usuario, octubre) }
        assertTrue(pausa.dentro.await(30, TimeUnit.SECONDS), "el análisis debía llegar a la pausa")
        return futuro to pausa
    }

    // ------------------------------------------------------------------ operaciones que deben esperar

    @Test
    fun `reabrir el periodo analizado espera a que termine el analisis y el analisis queda intacto`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val (analisisFuturo, pausa) = analisisPausado(u)

        val reapertura = ejecutor.submit<Periodo> { periodoServiceBase.reabrir(u, octubre) }
        esperarSinTerminar(reapertura, "reabrir debía esperar mientras el análisis conserva sus bloqueos")
        pausa.liberar.countDown()

        val resultado = analisisFuturo.get(30, TimeUnit.SECONDS)
        assertEquals(EstadoPeriodo.ABIERTO, reapertura.get(30, TimeUnit.SECONDS).estado)
        assertEquals(1, filasAnalisis(u))
        // El análisis describe el periodo tal como estaba cerrado, y no cambia por la reapertura posterior.
        assertEquals(bd("20.00"), resultado.contenido.indicadores.tasaExcedente)
        assertEquals(EstadoPeriodo.ABIERTO, periodoServiceBase.estado(u, octubre))
        assertEquals(resultado.contenido.indicadores.tasaExcedente, analisis.obtener(u, resultado.id).contenido.indicadores.tasaExcedente)
    }

    @Test
    fun `reabrir un mes de la ventana de historial tambien espera`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val (analisisFuturo, pausa) = analisisPausado(u)

        val reapertura = ejecutor.submit<Periodo> { periodoServiceBase.reabrir(u, septiembre) }
        esperarSinTerminar(reapertura, "reabrir septiembre debía esperar: está en la ventana del análisis")
        pausa.liberar.countDown()

        val resultado = analisisFuturo.get(30, TimeUnit.SECONDS)
        reapertura.get(30, TimeUnit.SECONDS)
        // El análisis usó septiembre cerrado, tal como estaba al tomar sus bloqueos.
        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, resultado.contenido.referencia.metodo)
        assertEquals(listOf(julio, agosto, septiembre), resultado.contenido.referencia.mesesUtilizados)
        assertEquals(EstadoPeriodo.ABIERTO, periodoServiceBase.estado(u, septiembre))
    }

    @Test
    fun `declarar saldos del periodo espera y el analisis usa los saldos que tenia al empezar`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, reserva = "7200.00")
        val (analisisFuturo, pausa) = analisisPausado(u)

        val declaracion = ejecutor.submit<SaldoPeriodo> {
            declararSaldosDe(u, octubre, reserva = "100.00", cuotas = "900.00", saldoDeudas = "5000.00", estimado = null, fecha = octubre.atEndOfMonth())
        }
        esperarSinTerminar(declaracion, "declarar saldos debía esperar mientras el análisis conserva sus bloqueos")
        pausa.liberar.countDown()

        val resultado = analisisFuturo.get(30, TimeUnit.SECONDS)
        declaracion.get(30, TimeUnit.SECONDS)
        assertEquals(0, bd("7200").compareTo(resultado.contenido.posicion.reservaEmergencia), "usó la reserva anterior, no la nueva")
        assertEquals(bd("3.60"), resultado.contenido.indicadores.coberturaEmergencia)
        // Los saldos nuevos quedaron guardados después, sin alterar el análisis.
        assertEquals(0, bd("100").compareTo(periodoServiceBase.saldos(u, octubre)!!.posicion.reservaEmergencia))
    }

    @Test
    fun `una escritura de movimientos en un mes de la ventana espera y luego es rechazada por estar cerrado`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val (analisisFuturo, pausa) = analisisPausado(u)

        val escritura = ejecutor.submit<Movimiento> {
            movimientoServiceBase.crear(
                u, DatosMovimiento(TipoMovimiento.GASTO, bd("5000.00"), septiembre.atDay(20), CategoriaMovimiento.VIVIENDA),
            )
        }
        esperarSinTerminar(escritura, "la escritura debía esperar el bloqueo de septiembre")
        pausa.liberar.countDown()

        val resultado = analisisFuturo.get(30, TimeUnit.SECONDS)
        val fallo = assertFailsWith<ExecutionException> { escritura.get(30, TimeUnit.SECONDS) }
        assertEquals("PERIODO_CERRADO", assertIs<ConflictoException>(fallo.cause).codigo)
        assertEquals(bd("1100.00"), resultado.contenido.referencia.gastoEsencialMensual) // sin el gasto de 5000
    }

    // ------------------------------------------------------------------ cabecera anterior inexistente

    @Test
    fun `una cabecera anterior inexistente se crea y se bloquea, y un cierre concurrente espera`() {
        val u = crearUsuario()
        // Sin historial: no existe ninguna cabecera de julio, agosto ni septiembre; el usuario dio un estimado.
        prepararPeriodoValido(u, historial = false, estimado = "1500.00")
        assertEquals(
            0, jdbc.queryForObject("SELECT count(*) FROM registro_mensual WHERE usuario_id = ? AND periodo IN ('2026-07-01','2026-08-01','2026-09-01')", Int::class.javaObjectType, u),
        )
        val (analisisFuturo, pausa) = analisisPausado(u)

        // FOR UPDATE no bloquea una fila ausente: por eso el análisis la creó y la bloqueó antes de leer.
        val cierre = ejecutor.submit<Periodo> { periodoServiceBase.cerrar(u, agosto) }
        esperarSinTerminar(cierre, "cerrar agosto debía esperar: el análisis creó y bloqueó esa cabecera")
        pausa.liberar.countDown()

        val resultado = analisisFuturo.get(30, TimeUnit.SECONDS)
        assertEquals(EstadoPeriodo.CERRADO, cierre.get(30, TimeUnit.SECONDS).estado)
        // La fotografía es coherente con el estado que tenía el historial al leerlo: sin tres meses cerrados, usó el estimado.
        assertEquals(MetodoGastoReferencia.ESTIMADO_USUARIO, resultado.contenido.referencia.metodo)
        assertTrue(resultado.contenido.referencia.mesesUtilizados.isEmpty())
        assertEquals(bd("1500.00"), resultado.contenido.referencia.gastoEsencialMensual)
        // Y un segundo análisis posterior ve el estado actualizado del historial (agosto cerrado, julio y septiembre aún no).
        assertEquals(MetodoGastoReferencia.ESTIMADO_USUARIO, analisis.calcular(u, octubre).contenido.referencia.metodo)
    }

    @Test
    fun `el analisis espera a un cierre en curso de un mes anterior y luego lo ve confirmado`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        periodoServiceBase.reabrir(u, agosto) // agosto vuelve a estar abierto: sin él no hay tres meses confirmados
        val dentro = CountDownLatch(1)
        val liberar = CountDownLatch(1)

        val escritor = ejecutor.submit {
            TransactionTemplate(txManager).execute {
                periodoServiceBase.cerrar(u, agosto) // el cierre queda sin confirmar, con el bloqueo tomado
                dentro.countDown()
                liberar.await(30, TimeUnit.SECONDS)
            }
        }
        assertTrue(dentro.await(30, TimeUnit.SECONDS))

        val analisisFuturo = ejecutor.submit<AnalisisFinanciero> { analisis.calcular(u, octubre) }
        esperarSinTerminar(analisisFuturo, "el análisis debía esperar al cierre en curso de agosto")
        liberar.countDown()
        escritor.get(30, TimeUnit.SECONDS)

        val resultado = analisisFuturo.get(30, TimeUnit.SECONDS)
        // Vio agosto ya cerrado y confirmado: no una mezcla con el estado anterior.
        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, resultado.contenido.referencia.metodo)
        assertEquals(listOf(julio, agosto, septiembre), resultado.contenido.referencia.mesesUtilizados)
        assertEquals(bd("1100.00"), resultado.contenido.referencia.gastoEsencialMensual)
    }

    // ------------------------------------------------------------------ análisis simultáneos

    @Test
    fun `dos analisis simultaneos del mismo periodo se serializan y ambos quedan consistentes`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)

        val a = ejecutor.submit<AnalisisFinanciero> { analisis.calcular(u, octubre) }
        val b = ejecutor.submit<AnalisisFinanciero> { analisis.calcular(u, octubre) }

        val ra = a.get(30, TimeUnit.SECONDS)
        val rb = b.get(30, TimeUnit.SECONDS)
        assertTrue(ra.id != rb.id)
        assertEquals(2, filasAnalisis(u))
        assertEquals(ra.contenido.indicadores, rb.contenido.indicadores)
        assertEquals(ra.contenido.salud.puntajeOriginal, rb.contenido.salud.puntajeOriginal)
    }

    private fun bd(v: String) = BigDecimal(v)
}
