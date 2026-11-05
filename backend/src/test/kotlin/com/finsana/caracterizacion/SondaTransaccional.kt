package com.finsana.caracterizacion

import com.finsana.finanzas.domain.Activo
import com.finsana.finanzas.domain.ActivoRepositorio
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.Deuda
import com.finsana.finanzas.domain.DeudaRepositorio
import com.finsana.finanzas.domain.EdicionActivo
import com.finsana.finanzas.domain.EdicionDeuda
import com.finsana.finanzas.domain.Pasivo
import com.finsana.finanzas.domain.PasivoRepositorio
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource

/**
 * SONDA TRANSACCIONAL, solo de prueba (caracterización C1/C2 previa a la fase 1b). No toca producción.
 *
 * Envuelve únicamente los puertos `DeudaRepositorio`, `ActivoRepositorio` y `PasivoRepositorio`. Los servicios siguen
 * siendo los proxies reales de Spring: la sonda **no abre, no une ni modifica transacciones**, solo observa.
 *
 * En cada llamada a un puerto (antes y después) registra:
 * - lo que dice Spring: `isActualTransactionActive`, `isCurrentTransactionReadOnly`, `getCurrentTransactionName`,
 *   `getCurrentTransactionIsolationLevel` y si la conexión JDBC está ligada a la transacción (`hasResource(dataSource)`);
 * - lo que dice PostgreSQL, por la MISMA conexión de la transacción (JdbcTemplate usa la conexión ligada): proceso
 *   (`pg_backend_pid`), inicio de la transacción (`transaction_timestamp`), xid si ya se asignó
 *   (`pg_current_xact_id_if_assigned`, que no lo asigna), `transaction_read_only` y `transaction_isolation`.
 *
 * Una **transacción física** se identifica por `pid@transaction_timestamp`: es constante dentro de una transacción de
 * PostgreSQL y cambia en cada `BEGIN`. Si hay sincronización activa, la sonda registra una sola vez por transacción una
 * `TransactionSynchronization` que anota en `afterCompletion` si se confirmó o se revirtió (no altera el resultado).
 *
 * La consulta de observación es un `SELECT` de funciones del sistema vía JDBC: no toma bloqueos, no asigna xid y no
 * provoca `flush` de Hibernate (JdbcTemplate no pasa por el EntityManager).
 *
 * Fallos inyectados (C2): si [fallo] coincide con el puerto y la operación, tras ejecutar de verdad la operación
 * delegada se llama a [Fallo.inspeccionar] (con el resultado) y se lanza [Fallo.excepcion].
 */
object SondaTransaccional {

    data class Observacion(
        val puerto: String,
        val operacion: String,
        val momento: String,
        val activa: Boolean,
        val sincronizacion: Boolean,
        val soloLecturaSpring: Boolean,
        val nombre: String?,
        val aislamientoSpring: Int?,
        val conexionLigada: Boolean,
        val pid: Int,
        val inicioTransaccion: String,
        val xid: String?,
        val soloLecturaPg: String,
        val aislamientoPg: String,
    ) {
        val idFisica: String get() = "$pid@$inicioTransaccion"
    }

    data class Finalizacion(val idFisica: String, val estado: String)

    class Fallo(
        val puerto: String,
        val operacion: String,
        val excepcion: () -> Throwable,
        val inspeccionar: (Any?) -> Unit = {},
    )

    val observaciones = CopyOnWriteArrayList<Observacion>()
    val finalizaciones = CopyOnWriteArrayList<Finalizacion>()

    @Volatile var fallo: Fallo? = null

    fun reiniciar() {
        observaciones.clear()
        finalizaciones.clear()
        fallo = null
    }

    /** Sincronización de solo observación: anota el resultado final de la transacción física. */
    private class Registro(val idFisica: String) : TransactionSynchronization {
        override fun afterCompletion(status: Int) {
            val estado = when (status) {
                TransactionSynchronization.STATUS_COMMITTED -> "COMMITTED"
                TransactionSynchronization.STATUS_ROLLED_BACK -> "ROLLED_BACK"
                else -> "UNKNOWN"
            }
            finalizaciones += Finalizacion(idFisica, estado)
        }
    }

    class Observador(private val jdbc: ObjectProvider<JdbcTemplate>, private val dataSource: ObjectProvider<DataSource>) {

        fun observar(puerto: String, operacion: String, momento: String): Observacion {
            val fila = jdbc.getObject().queryForMap(
                "SELECT pg_backend_pid() AS pid, transaction_timestamp()::text AS inicio, " +
                    "pg_current_xact_id_if_assigned()::text AS xid, current_setting('transaction_read_only') AS ro, " +
                    "current_setting('transaction_isolation') AS iso",
            )
            val o = Observacion(
                puerto = puerto,
                operacion = operacion,
                momento = momento,
                activa = TransactionSynchronizationManager.isActualTransactionActive(),
                sincronizacion = TransactionSynchronizationManager.isSynchronizationActive(),
                soloLecturaSpring = TransactionSynchronizationManager.isCurrentTransactionReadOnly(),
                nombre = TransactionSynchronizationManager.getCurrentTransactionName(),
                aislamientoSpring = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                conexionLigada = TransactionSynchronizationManager.hasResource(dataSource.getObject()),
                pid = (fila["pid"] as Number).toInt(),
                inicioTransaccion = fila["inicio"] as String,
                xid = fila["xid"] as String?,
                soloLecturaPg = fila["ro"] as String,
                aislamientoPg = fila["iso"] as String,
            )
            observaciones += o
            if (TransactionSynchronizationManager.isSynchronizationActive() &&
                TransactionSynchronizationManager.getSynchronizations().none { it is Registro }
            ) {
                TransactionSynchronizationManager.registerSynchronization(Registro(o.idFisica))
            }
            return o
        }

        fun <T> envolver(puerto: String, operacion: String, delegada: () -> T): T {
            observar(puerto, operacion, "antes")
            val resultado = delegada()
            observar(puerto, operacion, "despues")
            val f = fallo
            if (f != null && f.puerto == puerto && f.operacion == operacion) {
                f.inspeccionar(resultado)
                throw f.excepcion()
            }
            return resultado
        }
    }

    class SondaDeuda(private val d: DeudaRepositorio, private val o: Observador) : DeudaRepositorio {
        override fun buscar(usuarioId: Long, id: Long): Deuda? = o.envolver("deuda", "buscar") { d.buscar(usuarioId, id) }
        override fun listar(usuarioId: Long, activa: Boolean?): List<Deuda> = o.envolver("deuda", "listar") { d.listar(usuarioId, activa) }
        override fun crear(usuarioId: Long, datos: DatosDeuda, ahora: Instant): Deuda = o.envolver("deuda", "crear") { d.crear(usuarioId, datos, ahora) }
        override fun editar(usuarioId: Long, id: Long, edicion: EdicionDeuda, ahora: Instant): Deuda? =
            o.envolver("deuda", "editar") { d.editar(usuarioId, id, edicion, ahora) }
        override fun actualizarSaldo(usuarioId: Long, id: Long, nuevoSaldo: BigDecimal, ahora: Instant): Boolean =
            o.envolver("deuda", "actualizarSaldo") { d.actualizarSaldo(usuarioId, id, nuevoSaldo, ahora) }
    }

    class SondaActivo(private val a: ActivoRepositorio, private val o: Observador) : ActivoRepositorio {
        override fun buscar(usuarioId: Long, id: Long): Activo? = o.envolver("activo", "buscar") { a.buscar(usuarioId, id) }
        override fun listar(usuarioId: Long): List<Activo> = o.envolver("activo", "listar") { a.listar(usuarioId) }
        override fun crear(usuarioId: Long, datos: DatosActivo, ahora: Instant): Activo = o.envolver("activo", "crear") { a.crear(usuarioId, datos, ahora) }
        override fun editar(usuarioId: Long, id: Long, edicion: EdicionActivo, ahora: Instant): Activo? =
            o.envolver("activo", "editar") { a.editar(usuarioId, id, edicion, ahora) }
        override fun eliminar(usuarioId: Long, id: Long): Boolean = o.envolver("activo", "eliminar") { a.eliminar(usuarioId, id) }
        override fun definirReservaEmergencia(usuarioId: Long, id: Long, esReserva: Boolean, ahora: Instant): Boolean =
            o.envolver("activo", "definirReservaEmergencia") { a.definirReservaEmergencia(usuarioId, id, esReserva, ahora) }
    }

    class SondaPasivo(private val p: PasivoRepositorio, private val o: Observador) : PasivoRepositorio {
        override fun buscar(usuarioId: Long, id: Long): Pasivo? = o.envolver("pasivo", "buscar") { p.buscar(usuarioId, id) }
        override fun listar(usuarioId: Long): List<Pasivo> = o.envolver("pasivo", "listar") { p.listar(usuarioId) }
        override fun crear(usuarioId: Long, datos: DatosPasivo, ahora: Instant): Pasivo = o.envolver("pasivo", "crear") { p.crear(usuarioId, datos, ahora) }
        override fun editar(usuarioId: Long, id: Long, datos: DatosPasivo, ahora: Instant): Pasivo? =
            o.envolver("pasivo", "editar") { p.editar(usuarioId, id, datos, ahora) }
        override fun eliminar(usuarioId: Long, id: Long): Boolean = o.envolver("pasivo", "eliminar") { p.eliminar(usuarioId, id) }
    }
}

/**
 * Activa la sonda solo en el contexto de la prueba que la importa. El BeanPostProcessor no es `Ordered`: se aplica
 * después del de traducción de excepciones de `@Repository`, así que el delegado conserva esa traducción.
 */
@TestConfiguration
class SondaTransaccionalConfig {
    companion object {
        @JvmStatic
        @Bean
        fun sondaPuertosPatrimonio(jdbc: ObjectProvider<JdbcTemplate>, dataSource: ObjectProvider<DataSource>): BeanPostProcessor =
            object : BeanPostProcessor {
                private val observador by lazy { SondaTransaccional.Observador(jdbc, dataSource) }

                override fun postProcessAfterInitialization(bean: Any, beanName: String): Any = when (bean) {
                    is DeudaRepositorio -> SondaTransaccional.SondaDeuda(bean, observador)
                    is ActivoRepositorio -> SondaTransaccional.SondaActivo(bean, observador)
                    is PasivoRepositorio -> SondaTransaccional.SondaPasivo(bean, observador)
                    else -> bean
                }
            }
    }
}
