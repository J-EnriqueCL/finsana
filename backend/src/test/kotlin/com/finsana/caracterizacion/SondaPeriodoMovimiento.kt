package com.finsana.caracterizacion

import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.Deuda
import com.finsana.finanzas.domain.DeudaRepositorio
import com.finsana.finanzas.domain.EdicionDeuda
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.Movimiento
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.Pagina
import com.finsana.finanzas.domain.Periodo
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PosicionActual
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.SaldoPeriodoRepositorio
import com.finsana.finanzas.domain.TotalMovimientos
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource

/**
 * Sonda de SOLO OBSERVACIÓN para la caracterización del grupo G3 (`PeriodoService`, `MovimientoService`; fase 3).
 * Reutiliza [SondaTransaccional.Observador] (observaciones, finalizaciones y fallos inyectados) y envuelve los puertos que
 * usa G3: `PeriodoRepositorio`, `SaldoPeriodoRepositorio`, `PosicionPatrimonialRepositorio`, `MovimientoRepositorio` y
 * `DeudaRepositorio`. No abre, no une ni modifica transacciones.
 *
 * Además de lo que registra el observador común:
 * - [bloqueos]: el mes de cada petición de bloqueo de cabecera (`obtenerOCrearBloqueado`, `buscarBloqueado`), con el hilo,
 *   en el orden en que se PIDE (antes de ejecutarla). Sirve para comprobar el orden ascendente.
 * - [trasOperacion]: gancho que se ejecuta tras la operación real del puerto, todavía dentro de la transacción del llamador;
 *   las pruebas de bloqueo lo usan para sondear desde otra conexión qué cabeceras están bloqueadas, o para pausar un hilo.
 * - [entradas]: cada llamada a `PlatformTransactionManager.getTransaction` de un servicio del dominio
 *   (`com.finsana.finanzas.domain.*`) o de una transacción externa de la prueba (`externa-*`), con si abrió una transacción
 *   nueva o se unió. El gestor se envuelve con [GestorObservado], que solo delega. Las llamadas de los repositorios de Spring
 *   Data no se registran.
 *
 * `PeriodoRepositorio` también lo envuelve `GanchosPruebasConfig`; los envoltorios se encadenan sin alterarse.
 */
object SondaPeriodoMovimiento {

    data class Bloqueo(val hilo: String, val operacion: String, val mes: YearMonth)

    data class Entrada(val nombre: String, val nueva: Boolean, val soloLectura: Boolean, val hilo: String) {
        override fun toString() = "$nombre(${if (nueva) "nueva" else "unida"}, ${if (soloLectura) "ro" else "rw"})"
    }

    val bloqueos = CopyOnWriteArrayList<Bloqueo>()
    val entradas = CopyOnWriteArrayList<Entrada>()

    /** (puerto, operación, mes bloqueado o null). */
    @Volatile var trasOperacion: ((String, String, YearMonth?) -> Unit)? = null

    fun reiniciar() {
        bloqueos.clear()
        entradas.clear()
        trasOperacion = null
    }

    private const val PREFIJO_DOMINIO = "com.finsana.finanzas.domain."

    private fun <T> envolver(o: SondaTransaccional.Observador, puerto: String, operacion: String, mes: YearMonth? = null, delegada: () -> T): T =
        o.envolver(puerto, operacion) {
            if (mes != null) bloqueos += Bloqueo(Thread.currentThread().name, operacion, mes)
            val resultado = delegada()
            trasOperacion?.invoke(puerto, operacion, mes)
            resultado
        }

    class SondaPeriodo(private val p: PeriodoRepositorio, private val o: SondaTransaccional.Observador) : PeriodoRepositorio {
        override fun obtenerOCrearBloqueado(usuarioId: Long, mes: YearMonth, ahora: Instant): Periodo =
            envolver(o, "periodo", "obtenerOCrearBloqueado", mes) { p.obtenerOCrearBloqueado(usuarioId, mes, ahora) }
        override fun buscarBloqueado(usuarioId: Long, mes: YearMonth): Periodo? =
            envolver(o, "periodo", "buscarBloqueado", mes) { p.buscarBloqueado(usuarioId, mes) }
        override fun buscar(usuarioId: Long, mes: YearMonth): Periodo? = envolver(o, "periodo", "buscar") { p.buscar(usuarioId, mes) }
        override fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo> =
            envolver(o, "periodo", "estados") { p.estados(usuarioId, meses) }
        override fun guardarEstado(periodo: Periodo, estado: EstadoPeriodo, cerradoEn: Instant?, ahora: Instant): Periodo =
            envolver(o, "periodo", "guardarEstado") { p.guardarEstado(periodo, estado, cerradoEn, ahora) }
    }

    class SondaSaldo(private val s: SaldoPeriodoRepositorio, private val o: SondaTransaccional.Observador) : SaldoPeriodoRepositorio {
        override fun buscar(usuarioId: Long, mes: YearMonth): SaldoPeriodo? = envolver(o, "saldo", "buscar") { s.buscar(usuarioId, mes) }
        override fun guardar(periodo: Periodo, declaracion: DeclaracionSaldos, ahora: Instant): SaldoPeriodo =
            envolver(o, "saldo", "guardar") { s.guardar(periodo, declaracion, ahora) }
        override fun marcarReconfirmacion(periodo: Periodo) = envolver(o, "saldo", "marcarReconfirmacion") { s.marcarReconfirmacion(periodo) }
    }

    class SondaPosicion(private val p: PosicionPatrimonialRepositorio, private val o: SondaTransaccional.Observador) : PosicionPatrimonialRepositorio {
        override fun actual(usuarioId: Long): PosicionActual = envolver(o, "posicion", "actual") { p.actual(usuarioId) }
    }

    class SondaMovimiento(private val m: MovimientoRepositorio, private val o: SondaTransaccional.Observador) : MovimientoRepositorio {
        override fun guardar(usuarioId: Long, datos: DatosMovimiento, ahora: Instant): Movimiento =
            envolver(o, "movimiento", "guardar") { m.guardar(usuarioId, datos, ahora) }
        override fun buscar(usuarioId: Long, id: Long): Movimiento? = envolver(o, "movimiento", "buscar") { m.buscar(usuarioId, id) }
        override fun reemplazar(usuarioId: Long, id: Long, datos: DatosMovimiento, ahora: Instant): Movimiento? =
            envolver(o, "movimiento", "reemplazar") { m.reemplazar(usuarioId, id, datos, ahora) }
        override fun eliminar(usuarioId: Long, id: Long): Boolean = envolver(o, "movimiento", "eliminar") { m.eliminar(usuarioId, id) }
        override fun listar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int, tamano: Int): Pagina<Movimiento> =
            envolver(o, "movimiento", "listar") { m.listar(usuarioId, filtro, pagina, tamano) }
        override fun totales(usuarioId: Long, desde: LocalDate, hastaExclusivo: LocalDate): List<TotalMovimientos> =
            envolver(o, "movimiento", "totales") { m.totales(usuarioId, desde, hastaExclusivo) }
        override fun totalesFiltrados(usuarioId: Long, filtro: FiltroMovimientos): List<TotalMovimientos> =
            envolver(o, "movimiento", "totalesFiltrados") { m.totalesFiltrados(usuarioId, filtro) }
    }

    class SondaDeuda(private val d: DeudaRepositorio, private val o: SondaTransaccional.Observador) : DeudaRepositorio {
        override fun buscar(usuarioId: Long, id: Long): Deuda? = envolver(o, "deuda", "buscar") { d.buscar(usuarioId, id) }
        override fun listar(usuarioId: Long, activa: Boolean?): List<Deuda> = envolver(o, "deuda", "listar") { d.listar(usuarioId, activa) }
        override fun crear(usuarioId: Long, datos: DatosDeuda, ahora: Instant): Deuda = envolver(o, "deuda", "crear") { d.crear(usuarioId, datos, ahora) }
        override fun editar(usuarioId: Long, id: Long, edicion: EdicionDeuda, ahora: Instant): Deuda? =
            envolver(o, "deuda", "editar") { d.editar(usuarioId, id, edicion, ahora) }
        override fun actualizarSaldo(usuarioId: Long, id: Long, nuevoSaldo: BigDecimal, ahora: Instant): Boolean =
            envolver(o, "deuda", "actualizarSaldo") { d.actualizarSaldo(usuarioId, id, nuevoSaldo, ahora) }
    }

    /** Delegación pura del gestor: solo anota las entradas de servicios del dominio y de las transacciones externas de la prueba. */
    class GestorObservado(private val g: PlatformTransactionManager) : PlatformTransactionManager {
        override fun getTransaction(definition: TransactionDefinition?): TransactionStatus {
            val estado = g.getTransaction(definition)
            val nombre = definition?.name
            if (nombre != null && (nombre.startsWith(PREFIJO_DOMINIO) || nombre.startsWith("externa-"))) {
                entradas += Entrada(nombre.removePrefix(PREFIJO_DOMINIO), estado.isNewTransaction, definition.isReadOnly, Thread.currentThread().name)
            }
            return estado
        }

        override fun commit(status: TransactionStatus) = g.commit(status)

        override fun rollback(status: TransactionStatus) = g.rollback(status)
    }
}

/** Activa la sonda de G3 solo en el contexto de la prueba que la importa (BeanPostProcessor no `Ordered`, como las anteriores). */
@TestConfiguration
class SondaPeriodoMovimientoConfig {
    companion object {
        @JvmStatic
        @Bean
        fun sondaPuertosPeriodoMovimiento(jdbc: ObjectProvider<JdbcTemplate>, dataSource: ObjectProvider<DataSource>): BeanPostProcessor =
            object : BeanPostProcessor {
                private val observador by lazy { SondaTransaccional.Observador(jdbc, dataSource) }

                override fun postProcessAfterInitialization(bean: Any, beanName: String): Any = when (bean) {
                    is PeriodoRepositorio -> SondaPeriodoMovimiento.SondaPeriodo(bean, observador)
                    is SaldoPeriodoRepositorio -> SondaPeriodoMovimiento.SondaSaldo(bean, observador)
                    is PosicionPatrimonialRepositorio -> SondaPeriodoMovimiento.SondaPosicion(bean, observador)
                    is MovimientoRepositorio -> SondaPeriodoMovimiento.SondaMovimiento(bean, observador)
                    is DeudaRepositorio -> SondaPeriodoMovimiento.SondaDeuda(bean, observador)
                    is PlatformTransactionManager -> SondaPeriodoMovimiento.GestorObservado(bean)
                    else -> bean
                }
            }
    }
}
