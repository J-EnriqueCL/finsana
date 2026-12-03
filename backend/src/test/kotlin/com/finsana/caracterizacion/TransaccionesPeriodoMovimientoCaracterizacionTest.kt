package com.finsana.caracterizacion

import com.finsana.GanchosPruebas
import com.finsana.GanchosPruebasConfig
import com.finsana.IntegracionBase
import com.finsana.RelojPruebaConfig
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.MovimientoService
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.TipoMovimiento
import jakarta.persistence.EntityManagerFactory
import org.hibernate.Session
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.orm.jpa.EntityManagerFactoryUtils
import org.springframework.orm.jpa.EntityManagerHolder
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.UnexpectedRollbackException
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * CARACTERIZACIÓN del comportamiento transaccional ACTUAL del grupo G3 (los 14 métodos de `PeriodoService` y
 * `MovimientoService`), antes de la fase 3. No cambia producción: fija lo que hoy ocurre para compararlo después.
 *
 * - Solo PostgreSQL desechable de Testcontainers (vía [IntegracionBase]); nunca la base de uso.
 * - Los servicios son los beans reales. Antes de cada llamada se comprueba que la prueba no está en una transacción,
 *   salvo en las pruebas que crean una externa a propósito.
 * - Observa con [SondaPeriodoMovimiento] (puertos, meses bloqueados y entradas en el gestor de transacciones).
 * - El estado confirmado se lee desde OTRA conexión del pool con autocommit (solo ve datos confirmados).
 * - Los bloqueos de cabecera se sondean desde otra conexión con `SELECT ... FOR UPDATE NOWAIT`: si la fila está bloqueada,
 *   PostgreSQL responde de inmediato con `55P03`; si no, la toma y la suelta al terminar la sentencia (autocommit).
 *
 * Escribe un resumen legible y determinista en `build/caracterizacion/transacciones-periodo-movimiento.md`.
 */
@Import(RelojPruebaConfig::class, GanchosPruebasConfig::class, SondaPeriodoMovimientoConfig::class)
class TransaccionesPeriodoMovimientoCaracterizacionTest : IntegracionBase() {

    @Autowired lateinit var periodoService: PeriodoService
    @Autowired lateinit var movimientoService: MovimientoService
    @Autowired lateinit var analisisService: AnalisisService
    @Autowired lateinit var txManager: PlatformTransactionManager
    @Autowired lateinit var dataSource: DataSource
    @Autowired lateinit var emf: EntityManagerFactory

    private val agosto = YearMonth.of(2026, 8)
    private val septiembre = YearMonth.of(2026, 9)
    private val octubre = YearMonth.of(2026, 10)

    @BeforeEach
    fun limpiar() {
        fijarReloj() // 2026-11-03 12:00 en Mazatlán: octubre ya terminó
        reiniciarSondas()
        GanchosPruebas.reiniciar()
    }

    @AfterEach
    fun limpiarAlTerminar() {
        reiniciarSondas()
        GanchosPruebas.reiniciar()
        fijarReloj()
    }

    private fun reiniciarSondas() {
        SondaTransaccional.reiniciar()
        SondaPeriodoMovimiento.reiniciar()
    }

    // ------------------------------------------------------------------ datos previos (JDBC, fuera de cualquier transacción)

    private fun cabecera(u: Long, mes: YearMonth, estado: EstadoPeriodo = EstadoPeriodo.ABIERTO): Long = jdbc.queryForObject(
        "INSERT INTO registro_mensual (usuario_id, periodo, estado, cerrado_en) VALUES (?, ?, ?, CASE WHEN ? THEN now() END) RETURNING id",
        Long::class.javaObjectType, u, mes.atDay(1), estado.name, estado == EstadoPeriodo.CERRADO,
    )!!

    private fun saldo(registroId: Long, fecha: LocalDate) {
        jdbc.update(
            "INSERT INTO saldo_periodo (registro_id, fecha_saldo, procedencia, activos_totales, activos_liquidos, inversiones, " +
                "reserva_emergencia, saldo_deudas, pasivos_registrados, cuotas_previstas) " +
                "VALUES (?, ?, 'DECLARADO_USUARIO', 12200.00, 7200.00, 5000.00, 7200.00, 5000.00, 0.00, 900.00)",
            registroId, fecha,
        )
    }

    private fun movimiento(u: Long, fecha: LocalDate, monto: String = "100.00"): Long = jdbc.queryForObject(
        "INSERT INTO movimiento (usuario_id, tipo, categoria, monto, fecha) VALUES (?, 'GASTO', 'SALUD', ?, ?) RETURNING id",
        Long::class.javaObjectType, u, BigDecimal(monto), fecha,
    )!!

    private fun gasto(fecha: LocalDate, monto: String) =
        DatosMovimiento(TipoMovimiento.GASTO, BigDecimal(monto), fecha, CategoriaMovimiento.SALUD)

    private fun declaracion() = DeclaracionSaldos(
        octubre.atEndOfMonth(), ProcedenciaSaldos.DECLARADO_USUARIO,
        PosicionPatrimonial(
            BigDecimal("12200.00"), BigDecimal("7200.00"), BigDecimal("5000.00"), BigDecimal("6000.00"),
            BigDecimal("5000.00"), BigDecimal("0.00"), BigDecimal("900.00"),
        ),
    )

    // ------------------------------------------------------------------ lectura del estado

    /** Estado del usuario sin identificadores ni marcas de tiempo: cabeceras, saldos y movimientos. */
    private val sqlEstado =
        "SELECT 'R ' || periodo || ' ' || estado || ' ' || (cerrado_en IS NOT NULL) FROM registro_mensual WHERE usuario_id = ? " +
            "UNION ALL SELECT 'S ' || r.periodo || ' ' || s.fecha_saldo || ' ' || s.requiere_reconfirmacion || ' ' || s.reserva_emergencia " +
            "FROM saldo_periodo s JOIN registro_mensual r ON r.id = s.registro_id WHERE r.usuario_id = ? " +
            "UNION ALL SELECT 'M ' || fecha || ' ' || tipo || ' ' || monto FROM movimiento WHERE usuario_id = ? " +
            "ORDER BY 1"

    /** Estado confirmado: una conexión NUEVA del pool, con autocommit (no la de ninguna transacción en curso). */
    private fun estadoConfirmado(u: Long): String = dataSource.connection.use { c ->
        c.autoCommit = true
        c.prepareStatement(sqlEstado).use { ps ->
            (1..3).forEach { ps.setLong(it, u) }
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) }.joinToString("; ") }
        }
    }

    /** Estado visto por la transacción EN CURSO (JdbcTemplate usa la conexión ligada a ella). */
    private fun estadoEnLaTransaccion(u: Long): String = jdbc.query(sqlEstado, { rs, _ -> rs.getString(1) }, u, u, u).joinToString("; ")

    private fun hibernatePendiente(): Boolean =
        requireNotNull(EntityManagerFactoryUtils.getTransactionalEntityManager(emf)) { "no hay EntityManager transaccional" }
            .unwrap(Session::class.java).isDirty

    private fun idFisicaActual(): String {
        val f = jdbc.queryForMap("SELECT pg_backend_pid() AS pid, transaction_timestamp()::text AS inicio")
        return "${(f["pid"] as Number).toInt()}@${f["inicio"]}"
    }

    private fun sinTransaccionEnCurso(etiqueta: String) =
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "$etiqueta: la prueba no debe llamar dentro de una transacción")

    private fun plantilla(soloLectura: Boolean, nombre: String) = TransactionTemplate(txManager).apply {
        isReadOnly = soloLectura
        setName(nombre)
    }

    private fun operaciones(obs: List<SondaTransaccional.Observacion>) = obs.filter { it.momento == "antes" }.map { "${it.puerto}.${it.operacion}" }

    private fun entradas() = SondaPeriodoMovimiento.entradas.map { it.toString() }

    private fun mesesPedidos(hilo: String = Thread.currentThread().name) = SondaPeriodoMovimiento.bloqueos.filter { it.hilo == hilo }.map { it.mes }

    // ------------------------------------------------------------------ catálogo de los 14 métodos

    private inner class Metodo(
        val clase: Class<*>,
        val nombre: String,
        val soloLectura: Boolean,
        /** Puerto y operación tras los que se inyecta el fallo: la escritura final, o una lectura en los de solo lectura. */
        val puerto: String,
        val operacion: String,
        /** Datos previos por JDBC; devuelve el id que necesita la llamada (movimiento o deuda), o null. */
        val preparar: (Long) -> Long?,
        val invocar: (Long, Long?) -> Any?,
    ) {
        val etiqueta get() = "${clase.simpleName}.$nombre"
        val nombreTransaccion get() = "${clase.name}.$nombre"
    }

    private val metodos: List<Metodo> by lazy {
        val p = PeriodoService::class.java
        val m = MovimientoService::class.java
        val cerradoConSaldo = { u: Long -> saldo(cabecera(u, octubre, EstadoPeriodo.CERRADO), octubre.atEndOfMonth()); null }
        val conMovimiento = { u: Long -> cabecera(u, octubre); movimiento(u, octubre.atDay(10)) }
        val filtro = FiltroMovimientos(mes = octubre)
        listOf(
            Metodo(p, "estado", true, "periodo", "buscar", { u -> cabecera(u, octubre); null }) { u, _ -> periodoService.estado(u, octubre) },
            Metodo(p, "consultar", true, "saldo", "buscar", cerradoConSaldo) { u, _ -> periodoService.consultar(u, octubre) },
            Metodo(p, "cerrar", false, "periodo", "guardarEstado", { null }) { u, _ -> periodoService.cerrar(u, octubre) },
            Metodo(p, "reabrir", false, "periodo", "guardarEstado", cerradoConSaldo) { u, _ -> periodoService.reabrir(u, octubre) },
            Metodo(p, "ofrecerSaldosActuales", true, "posicion", "actual", { u -> crearActivo(u, "LIQUIDO", "1000.00"); null }) { u, _ ->
                periodoService.ofrecerSaldosActuales(u)
            },
            Metodo(p, "declararSaldos", false, "saldo", "guardar", { null }) { u, _ -> periodoService.declararSaldos(u, octubre, declaracion()) },
            Metodo(p, "saldos", true, "saldo", "buscar", cerradoConSaldo) { u, _ -> periodoService.saldos(u, octubre) },
            Metodo(p, "evaluarSuficiencia", true, "saldo", "buscar", cerradoConSaldo) { u, _ -> periodoService.evaluarSuficiencia(u, octubre) },
            Metodo(m, "crear", false, "movimiento", "guardar", { u -> crearDeuda(u, "5000.00", "900.00") }) { u, deuda ->
                movimientoService.crear(u, DatosMovimiento(TipoMovimiento.PAGO_DEUDA, BigDecimal("100.00"), octubre.atDay(10), deudaId = deuda))
            },
            Metodo(m, "obtener", true, "movimiento", "buscar", conMovimiento) { u, id -> movimientoService.obtener(u, id!!) },
            // Edición entre meses: de octubre a septiembre (septiembre sin cabecera: se crea).
            Metodo(m, "actualizar", false, "movimiento", "reemplazar", conMovimiento) { u, id ->
                movimientoService.actualizar(u, id!!, gasto(septiembre.atDay(10), "150.00"))
            },
            Metodo(m, "eliminar", false, "movimiento", "eliminar", conMovimiento) { u, id -> movimientoService.eliminar(u, id!!) },
            Metodo(m, "listar", true, "movimiento", "listar", conMovimiento) { u, _ -> movimientoService.listar(u, filtro) },
            Metodo(m, "consultar", true, "movimiento", "totalesFiltrados", conMovimiento) { u, _ -> movimientoService.consultar(u, filtro) },
        )
    }

    private val escrituras get() = metodos.filter { !it.soloLectura }

    private class Previo(val u: Long, val id: Long?, val antes: String)

    /** Usuario nuevo con sus datos previos; las sondas se reinician DESPUÉS de prepararlos. */
    private fun preparado(m: Metodo): Previo {
        val u = crearUsuario()
        val id = m.preparar(u)
        reiniciarSondas()
        return Previo(u, id, estadoConfirmado(u))
    }

    // ------------------------------------------------------------------ C1: el método solo

    @TestFactory
    fun `G3-C1 cada metodo solo usa su propia transaccion fisica`() = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val pr = preparado(m)
            sinTransaccionEnCurso(m.etiqueta)

            m.invocar(pr.u, pr.id)

            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.toList()
            val fisicas = obs.map { it.idFisica }.distinct()
            val despues = estadoConfirmado(pr.u)
            val xid = obs.any { it.xid != null }
            val esperadoPg = if (m.soloLectura) "on" else "off"

            informe += Fila(
                "G3-C1", m.etiqueta, "operaciones=${operaciones(obs)}, entradas en el gestor=${entradas()}, físicas=${fisicas.size}, " +
                    "nombre=${obs.map { it.nombre }.distinct()}, readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, " +
                    "PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, aislamiento Spring=${obs.map { it.aislamientoSpring }.distinct()}, " +
                    "PG=${obs.map { it.aislamientoPg }.distinct()}, conexión ligada=${obs.all { it.conexionLigada }}, xid asignado=$xid, " +
                    "fin=${fin.map { it.estado }}, meses bloqueados=${mesesPedidos()}, antes=[${pr.antes}], después=[$despues]",
            )

            assertTrue(obs.isNotEmpty(), "${m.etiqueta}: llegó a los puertos")
            assertTrue(obs.all { it.activa && it.sincronizacion && it.conexionLigada }, "${m.etiqueta}: transacción activa y conexión ligada")
            assertEquals(1, fisicas.size, "${m.etiqueta}: una transacción física")
            assertEquals(listOf<String?>(m.nombreTransaccion), obs.map { it.nombre }.distinct(), "${m.etiqueta}: nombre")
            assertEquals(listOf(m.soloLectura), obs.map { it.soloLecturaSpring }.distinct(), "${m.etiqueta}: readOnly de Spring")
            assertEquals(listOf(esperadoPg), obs.map { it.soloLecturaPg }.distinct(), "${m.etiqueta}: transaction_read_only")
            assertEquals(listOf<Int?>(null), obs.map { it.aislamientoSpring }.distinct())
            assertEquals(listOf("read committed"), obs.map { it.aislamientoPg }.distinct())
            assertEquals(listOf(SondaTransaccional.Finalizacion(fisicas.single(), "COMMITTED")), fin)
            assertEquals(
                listOf("${m.etiqueta}(nueva, ${if (m.soloLectura) "ro" else "rw"})"), entradas(),
                "${m.etiqueta}: UNA sola entrada en el gestor, que abre la transacción (sin entradas anidadas)",
            )
            if (m.soloLectura) {
                assertFalse(xid, "${m.etiqueta}: una lectura no asigna xid")
                assertEquals(pr.antes, despues, "${m.etiqueta}: una lectura no cambia datos")
            } else {
                assertTrue(xid, "${m.etiqueta}: la escritura asigna xid")
                assertNotEquals(pr.antes, despues, "${m.etiqueta}: el cambio queda confirmado y visible desde otra conexión")
            }
        }
    }

    // ------------------------------------------------------------------ C2: rollback tras una escritura real

    private class FalloInyectado(mensaje: String) : RuntimeException(mensaje)
    private class ComprobadaInyectada(mensaje: String) : IOException(mensaje)
    private class ErrorInyectado(mensaje: String) : Error(mensaje)

    private class EnElFallo(var pendienteHibernate: Boolean? = null, var enLaTransaccion: String? = null, var confirmado: String? = null)

    @TestFactory
    fun `G3-C2 un fallo despues de la escritura enviada revierte todo, cabeceras creadas incluidas`() = escrituras.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val pr = preparado(m)
            val enFallo = EnElFallo()
            SondaTransaccional.fallo = SondaTransaccional.Fallo(m.puerto, m.operacion, { FalloInyectado("fallo tras ${m.operacion}") }) {
                enFallo.pendienteHibernate = hibernatePendiente()
                enFallo.enLaTransaccion = estadoEnLaTransaccion(pr.u)
                enFallo.confirmado = estadoConfirmado(pr.u)
            }
            sinTransaccionEnCurso(m.etiqueta)

            val lanzada = runCatching { m.invocar(pr.u, pr.id) }.exceptionOrNull()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }
            val tras = estadoConfirmado(pr.u)

            informe += Fila(
                "G3-C2", m.etiqueta, "excepción=${lanzada?.javaClass?.simpleName}, Hibernate pendiente=${enFallo.pendienteHibernate}, " +
                    "antes=[${pr.antes}], en la transacción=[${enFallo.enLaTransaccion}], confirmado en el fallo = antes: ${enFallo.confirmado == pr.antes}, " +
                    "fin=$fin, después=[$tras]",
            )

            assertTrue(lanzada is FalloInyectado, "${m.etiqueta}: se propaga la excepción inyectada ($lanzada)")
            assertEquals(false, enFallo.pendienteHibernate, "${m.etiqueta}: sin cambios pendientes en Hibernate")
            assertNotEquals(pr.antes, enFallo.enLaTransaccion, "${m.etiqueta}: el SQL ya se envió")
            assertEquals(pr.antes, enFallo.confirmado, "${m.etiqueta}: otra conexión aún no lo ve")
            assertEquals(listOf("ROLLED_BACK"), fin)
            assertEquals(pr.antes, tras, "${m.etiqueta}: no queda ningún cambio, tampoco cabeceras creadas")
        }
    }

    // ------------------------------------------------------------------ RC: reglas de rollback y definición por comportamiento

    private class Vista(var nombre: String? = null, var soloLectura: Boolean? = null, var aislamiento: Int? = -99, var conTimeout: Boolean? = null)

    @TestFactory
    fun `G3-RC reglas de rollback y definicion efectivas por comportamiento`() = metodos.flatMap { m ->
        listOf<Pair<String, (String) -> Throwable>>(
            "RuntimeException" to { msg -> FalloInyectado(msg) },
            "IOException" to { msg -> ComprobadaInyectada(msg) },
            "Error" to { msg -> ErrorInyectado(msg) },
        ).map { (tipo, crear) ->
            DynamicTest.dynamicTest("${m.etiqueta} + $tipo") {
                val pr = preparado(m)
                var inyectada: Throwable? = null
                val vista = Vista()
                SondaTransaccional.fallo = SondaTransaccional.Fallo(m.puerto, m.operacion, { crear("$tipo inyectada en ${m.etiqueta}").also { inyectada = it } }) {
                    vista.nombre = TransactionSynchronizationManager.getCurrentTransactionName()
                    vista.soloLectura = TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                    vista.aislamiento = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel()
                    vista.conTimeout = (TransactionSynchronizationManager.getResource(emf) as EntityManagerHolder).hasTimeout()
                }
                sinTransaccionEnCurso(m.etiqueta)

                val lanzada = runCatching { m.invocar(pr.u, pr.id) }.exceptionOrNull()
                val fin = SondaTransaccional.finalizaciones.map { it.estado }
                val tras = estadoConfirmado(pr.u)
                val confirma = tipo == "IOException"

                informe += Fila(
                    "G3-RC", "${m.etiqueta} + $tipo", "misma instancia propagada=${lanzada === inyectada}, fin=$fin, cambio confirmado=${tras != pr.antes}, " +
                        "nombre=${vista.nombre}, readOnly=${vista.soloLectura}, aislamiento Spring=${vista.aislamiento}, timeout=${vista.conTimeout}",
                )

                assertNotNull(inyectada, "${m.etiqueta}: el fallo llegó a inyectarse")
                assertTrue(lanzada === inyectada, "${m.etiqueta}: se propaga la MISMA instancia ($lanzada)")
                assertEquals(listOf(if (confirma) "COMMITTED" else "ROLLED_BACK"), fin, "${m.etiqueta} + $tipo: desenlace")
                if (confirma && !m.soloLectura) assertNotEquals(pr.antes, tras) else assertEquals(pr.antes, tras)
                assertEquals(m.nombreTransaccion, vista.nombre)
                assertEquals(m.soloLectura, vista.soloLectura)
                assertNull(vista.aislamiento)
                assertEquals(false, vista.conTimeout)
            }
        }
    }

    // ------------------------------------------------------------------ P1 / PR: dentro de una transacción externa

    @TestFactory
    fun `G3-P1 dentro de una transaccion externa de escritura se une a ella`() = participacion(metodos, soloLectura = false, nombreExterna = "externa-escritura", grupo = "G3-P1")

    @TestFactory
    fun `G3-PR las lecturas dentro de una transaccion externa de solo lectura se unen a ella`() =
        participacion(metodos.filter { it.soloLectura }, soloLectura = true, nombreExterna = "externa-lectura", grupo = "G3-PR")

    private fun participacion(lista: List<Metodo>, soloLectura: Boolean, nombreExterna: String, grupo: String) = lista.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val pr = preparado(m)
            var externa: String? = null
            var finDurante: Int? = null
            sinTransaccionEnCurso(m.etiqueta)
            plantilla(soloLectura, nombreExterna).execute {
                externa = idFisicaActual()
                m.invocar(pr.u, pr.id)
                finDurante = SondaTransaccional.finalizaciones.size
            }
            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.toList()
            val despues = estadoConfirmado(pr.u)
            val pgEsperado = if (soloLectura) "on" else "off"
            val ro = if (soloLectura) "ro" else "rw"

            informe += Fila(
                grupo, m.etiqueta, "misma física que la externa=${obs.all { it.idFisica == externa }}, entradas en el gestor=${entradas()}, " +
                    "nombre=${obs.map { it.nombre }.distinct()}, readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, " +
                    "PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, fin durante la externa=$finDurante, fin=${fin.map { it.estado }}, " +
                    "cambio confirmado=${despues != pr.antes}",
            )

            assertTrue(obs.isNotEmpty())
            assertTrue(obs.all { it.idFisica == externa }, "${m.etiqueta}: se une a la transacción física externa")
            assertEquals(listOf<String?>(nombreExterna), obs.map { it.nombre }.distinct())
            assertEquals(listOf(soloLectura), obs.map { it.soloLecturaSpring }.distinct(), "${m.etiqueta}: hereda el modo de la externa")
            assertEquals(listOf(pgEsperado), obs.map { it.soloLecturaPg }.distinct())
            assertEquals(0, finDurante, "${m.etiqueta}: no confirma por su cuenta")
            assertEquals(listOf(SondaTransaccional.Finalizacion(externa!!, "COMMITTED")), fin)
            assertEquals(
                listOf("$nombreExterna(nueva, $ro)", "${m.etiqueta}(unida, ${if (m.soloLectura) "ro" else "rw"})"), entradas(),
                "${m.etiqueta}: una entrada que se une, sin anidadas",
            )
            if (m.soloLectura) assertEquals(pr.antes, despues) else assertNotEquals(pr.antes, despues)
        }
    }

    // ------------------------------------------------------------------ P2: escrituras dentro de una externa de solo lectura

    /**
     * Puerto que falla y sentencia que PostgreSQL rechaza en solo lectura. `PESSIMISTIC_WRITE` lo traduce Hibernate en
     * PostgreSQL a `FOR NO KEY UPDATE` (observado en la caracterización previa; hallazgo H7), no a `FOR UPDATE`.
     */
    private fun esperadoP2(m: Metodo) =
        if (m.nombre == "reabrir") "periodo.buscarBloqueado" to "SELECT FOR NO KEY UPDATE" else "periodo.obtenerOCrearBloqueado" to "INSERT"

    private val rechazoSoloLectura = Regex("cannot execute ([A-Z ]+?) in a read-only transaction")

    @TestFactory
    fun `G3-P2 una escritura dentro de una transaccion externa de solo lectura falla en PostgreSQL y no confirma nada`() = escrituras.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val pr = preparado(m)
            sinTransaccionEnCurso(m.etiqueta)

            val lanzada = runCatching { plantilla(true, "externa-lectura").execute { m.invocar(pr.u, pr.id) } }.exceptionOrNull()
            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }
            val despues = estadoConfirmado(pr.u)
            val ultima = obs.lastOrNull()
            val fallaEn = ultima?.takeIf { it.momento == "antes" }?.let { "${it.puerto}.${it.operacion}" }
            val rechazo = generateSequence(lanzada) { it.cause }.mapNotNull { it.message?.let(rechazoSoloLectura::find)?.groupValues?.get(1) }.firstOrNull()
            val (fallaEsperada, rechazoEsperado) = esperadoP2(m)

            informe += Fila(
                "G3-P2", m.etiqueta, "excepción=${lanzada?.javaClass?.name}, rechazo de PostgreSQL=$rechazo, falla en=$fallaEn, " +
                    "operaciones=${operaciones(obs)}, readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, " +
                    "PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, fin=$fin, datos sin cambio=${despues == pr.antes}",
            )

            assertNotNull(lanzada, "${m.etiqueta}: la escritura falla")
            assertEquals(rechazoEsperado, rechazo, "${m.etiqueta}: sentencia rechazada por PostgreSQL ($lanzada)")
            assertEquals(fallaEsperada, fallaEn, "${m.etiqueta}: puerto en el que falla")
            assertEquals(listOf(true), obs.map { it.soloLecturaSpring }.distinct())
            assertEquals(listOf("on"), obs.map { it.soloLecturaPg }.distinct())
            assertEquals(listOf("ROLLED_BACK"), fin)
            assertEquals(pr.antes, despues, "${m.etiqueta}: nada confirmado")
        }
    }

    // ------------------------------------------------------------------ P3: rollback-only al unirse

    @TestFactory
    fun `G3-P3 un fallo en un metodo unido deja la externa rollback-only aunque se capture`() = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val pr = preparado(m)
            SondaTransaccional.fallo = SondaTransaccional.Fallo(m.puerto, m.operacion, { FalloInyectado("fallo en ${m.etiqueta} unido") })
            sinTransaccionEnCurso(m.etiqueta)
            var capturada: Throwable? = null
            val alConfirmar = runCatching {
                plantilla(false, "externa-que-captura").execute { capturada = runCatching { m.invocar(pr.u, pr.id) }.exceptionOrNull() }
            }.exceptionOrNull()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }
            val despues = estadoConfirmado(pr.u)

            informe += Fila(
                "G3-P3", m.etiqueta, "capturada=${capturada?.javaClass?.simpleName}, al confirmar la externa=${alConfirmar?.javaClass?.simpleName}, " +
                    "fin=$fin, datos sin cambio=${despues == pr.antes}",
            )

            assertTrue(capturada is FalloInyectado)
            assertTrue(alConfirmar is UnexpectedRollbackException, "la externa no puede confirmar: $alConfirmar")
            assertEquals(listOf("ROLLED_BACK"), fin)
            assertEquals(pr.antes, despues)
        }
    }

    // ------------------------------------------------------------------ K: bloqueos de cabecera

    private val mesesSondeados = listOf(agosto, septiembre, octubre)

    /** Cabeceras (de agosto a octubre) que otra transacción tiene bloqueadas ahora mismo. Exige que existan confirmadas. */
    private fun cabecerasBloqueadas(u: Long): List<YearMonth> = dataSource.connection.use { c ->
        c.autoCommit = true
        mesesSondeados.filter { mes ->
            try {
                c.prepareStatement("SELECT id FROM registro_mensual WHERE usuario_id = ? AND periodo = ? FOR UPDATE NOWAIT").use { ps ->
                    ps.setLong(1, u)
                    ps.setObject(2, mes.atDay(1))
                    ps.executeQuery().use { rs -> check(rs.next()) { "la cabecera de $mes debe existir confirmada" } }
                }
                false
            } catch (e: SQLException) {
                if (e.sqlState == "55P03") true else throw e
            }
        }
    }

    private inner class CasoBloqueo(
        val caso: String,
        /** Puerto y operación de la escritura final, en la que se sondean los bloqueos. */
        val puerto: String,
        val operacion: String,
        val esperadas: List<YearMonth>,
        /** Datos previos además de las tres cabeceras abiertas; devuelve el id de movimiento o null. */
        val preparar: (Long) -> Long?,
        val invocar: (Long, Long?) -> Any?,
    )

    private val casosBloqueo: List<CasoBloqueo> by lazy {
        val sepOct = listOf(septiembre, octubre)
        listOf(
            CasoBloqueo("PeriodoService.cerrar", "periodo", "guardarEstado", listOf(octubre), { null }) { u, _ -> periodoService.cerrar(u, octubre) },
            CasoBloqueo("PeriodoService.reabrir", "periodo", "guardarEstado", listOf(octubre), { u ->
                jdbc.update("UPDATE registro_mensual SET estado = 'CERRADO', cerrado_en = now() WHERE usuario_id = ? AND periodo = ?", u, octubre.atDay(1))
                saldo(jdbc.queryForObject("SELECT id FROM registro_mensual WHERE usuario_id = ? AND periodo = ?", Long::class.javaObjectType, u, octubre.atDay(1))!!, octubre.atEndOfMonth())
                null
            }) { u, _ -> periodoService.reabrir(u, octubre) },
            CasoBloqueo("PeriodoService.declararSaldos", "saldo", "guardar", listOf(octubre), { null }) { u, _ -> periodoService.declararSaldos(u, octubre, declaracion()) },
            CasoBloqueo("MovimientoService.crear", "movimiento", "guardar", listOf(octubre), { null }) { u, _ -> movimientoService.crear(u, gasto(octubre.atDay(10), "100.00")) },
            CasoBloqueo("MovimientoService.eliminar", "movimiento", "eliminar", listOf(octubre), { u -> movimiento(u, octubre.atDay(10)) }) { u, id -> movimientoService.eliminar(u, id!!) },
            CasoBloqueo("MovimientoService.actualizar en el mismo mes", "movimiento", "reemplazar", listOf(octubre), { u -> movimiento(u, octubre.atDay(10)) }) { u, id ->
                movimientoService.actualizar(u, id!!, gasto(octubre.atDay(20), "150.00"))
            },
            CasoBloqueo("MovimientoService.actualizar de octubre a septiembre", "movimiento", "reemplazar", sepOct, { u -> movimiento(u, octubre.atDay(10)) }) { u, id ->
                movimientoService.actualizar(u, id!!, gasto(septiembre.atDay(20), "150.00"))
            },
            CasoBloqueo("MovimientoService.actualizar de septiembre a octubre", "movimiento", "reemplazar", sepOct, { u -> movimiento(u, septiembre.atDay(10)) }) { u, id ->
                movimientoService.actualizar(u, id!!, gasto(octubre.atDay(20), "150.00"))
            },
        )
    }

    private class Sondeo(var durante: List<YearMonth>? = null)

    /** Usuario con las cabeceras de agosto, septiembre y octubre abiertas y confirmadas, más los datos del caso. */
    private fun preparadoBloqueo(c: CasoBloqueo): Pair<Long, Long?> {
        val u = crearUsuario()
        mesesSondeados.forEach { cabecera(u, it) }
        val id = c.preparar(u)
        reiniciarSondas()
        return u to id
    }

    private fun sondearEnLaEscritura(c: CasoBloqueo, u: Long, sondeo: Sondeo) {
        val hilo = Thread.currentThread().name
        SondaPeriodoMovimiento.trasOperacion = { puerto, operacion, _ ->
            if (puerto == c.puerto && operacion == c.operacion && Thread.currentThread().name == hilo) sondeo.durante = cabecerasBloqueadas(u)
        }
    }

    @TestFactory
    fun `G3-K1 en su propia transaccion cada escritura bloquea exactamente sus cabeceras, en orden ascendente, hasta confirmar`() = casosBloqueo.map { c ->
        DynamicTest.dynamicTest(c.caso) {
            val (u, id) = preparadoBloqueo(c)
            val sondeo = Sondeo()
            sondearEnLaEscritura(c, u, sondeo)
            sinTransaccionEnCurso(c.caso)

            c.invocar(u, id)

            val trasVolver = cabecerasBloqueadas(u)
            val orden = mesesPedidos()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }

            informe += Fila(
                "G3-K1", c.caso, "orden de petición=$orden, bloqueadas en la escritura=${sondeo.durante}, bloqueadas tras volver=$trasVolver, " +
                    "entradas en el gestor=${entradas()}, fin=$fin",
            )

            assertEquals(c.esperadas, orden, "${c.caso}: meses pedidos, en orden ascendente")
            assertEquals(c.esperadas, sondeo.durante, "${c.caso}: exactamente esas cabeceras bloqueadas durante la escritura")
            assertEquals(emptyList(), trasVolver, "${c.caso}: el bloqueo se libera al confirmar su transacción")
            assertEquals(listOf("COMMITTED"), fin)
        }
    }

    @TestFactory
    fun `G3-K2 unida a una transaccion externa el bloqueo dura hasta que la externa confirma`() = casosBloqueo.map { c ->
        DynamicTest.dynamicTest(c.caso) {
            val (u, id) = preparadoBloqueo(c)
            val sondeo = Sondeo()
            sondearEnLaEscritura(c, u, sondeo)
            var trasVolver: List<YearMonth>? = null
            sinTransaccionEnCurso(c.caso)

            plantilla(false, "externa-escritura").execute {
                c.invocar(u, id)
                trasVolver = cabecerasBloqueadas(u)
            }

            val trasConfirmar = cabecerasBloqueadas(u)
            val orden = mesesPedidos()

            informe += Fila(
                "G3-K2", c.caso, "orden de petición=$orden, bloqueadas en la escritura=${sondeo.durante}, " +
                    "bloqueadas tras volver (externa abierta)=$trasVolver, bloqueadas tras confirmar la externa=$trasConfirmar, entradas en el gestor=${entradas()}",
            )

            assertEquals(c.esperadas, orden)
            assertEquals(c.esperadas, sondeo.durante)
            assertEquals(c.esperadas, trasVolver, "${c.caso}: el método volvió, pero el bloqueo sigue con la externa")
            assertEquals(emptyList(), trasConfirmar, "${c.caso}: se libera al confirmar la externa")
        }
    }

    // ------------------------------------------------------------------ K5: modo efectivo del bloqueo de cabecera

    /** ¿Rechaza PostgreSQL de inmediato (`55P03`) este modo de bloqueo sobre la cabecera, pedido desde otra conexión? */
    private fun modoRechazado(u: Long, mes: YearMonth, modo: String): Boolean = dataSource.connection.use { c ->
        c.autoCommit = true
        try {
            c.prepareStatement("SELECT id FROM registro_mensual WHERE usuario_id = ? AND periodo = ? $modo NOWAIT").use { ps ->
                ps.setLong(1, u)
                ps.setObject(2, mes.atDay(1))
                ps.executeQuery().use { rs -> check(rs.next()) { "la cabecera de $mes debe existir confirmada" } }
            }
            false
        } catch (e: SQLException) {
            if (e.sqlState == "55P03") true else throw e
        }
    }

    private val modos = listOf("FOR UPDATE", "FOR NO KEY UPDATE", "FOR SHARE", "FOR KEY SHARE")

    /**
     * Con la cabecera retenida por G3 (método unido a una externa abierta, en el mismo hilo: sin esperas), se piden los cuatro
     * modos de bloqueo de fila desde otra conexión. Un caso por cada operación de bloqueo del adaptador.
     */
    @TestFactory
    fun `G3-K5 la cabecera retenida choca con FOR UPDATE, FOR NO KEY UPDATE y FOR SHARE pero no con FOR KEY SHARE`() =
        casosBloqueo.filter { it.caso == "MovimientoService.crear" || it.caso == "PeriodoService.reabrir" }.map { c ->
            DynamicTest.dynamicTest(c.caso) {
                val (u, id) = preparadoBloqueo(c)
                var rechazados: Map<String, Boolean>? = null
                sinTransaccionEnCurso(c.caso)

                plantilla(false, "externa-escritura").execute {
                    c.invocar(u, id)
                    rechazados = modos.associateWith { modoRechazado(u, octubre, it) }
                }
                val trasConfirmar = modos.associateWith { modoRechazado(u, octubre, it) }
                val operacion = SondaPeriodoMovimiento.bloqueos.map { it.operacion }.distinct()

                informe += Fila("G3-K5", c.caso, "operación de bloqueo=$operacion, rechazado con la cabecera retenida=$rechazados, rechazado tras confirmar=$trasConfirmar")

                assertEquals(
                    mapOf("FOR UPDATE" to true, "FOR NO KEY UPDATE" to true, "FOR SHARE" to true, "FOR KEY SHARE" to false), rechazados,
                    "${c.caso}: modo efectivo FOR NO KEY UPDATE",
                )
                assertEquals(modos.associateWith { false }, trasConfirmar, "${c.caso}: nada retenido tras confirmar")
            }
        }

    // ------------------------------------------------------------------ K4: ediciones cruzadas simultáneas entre dos meses

    /** Backends de la base que esperan un bloqueo en una sentencia sobre `registro_mensual`. */
    private fun esperandoBloqueoDeCabecera(): Int = jdbc.queryForObject(
        "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND state = 'active' " +
            "AND wait_event_type = 'Lock' AND query ILIKE '%registro_mensual%'",
        Int::class.javaObjectType,
    )!!

    @Test
    fun `G3-K4 dos ediciones cruzadas simultaneas entre dos meses se serializan sin interbloqueo`() {
        val u = crearUsuario()
        mesesSondeados.forEach { cabecera(u, it) }
        val a = movimiento(u, septiembre.atDay(10), "111.00") // A: septiembre -> octubre
        val b = movimiento(u, octubre.atDay(10), "222.00") // B: octubre -> septiembre
        reiniciarSondas()

        val t1TieneSeptiembre = CountDownLatch(1)
        val liberarT1 = CountDownLatch(1)
        // T1 se detiene justo después de bloquear septiembre (su primer mes), antes de pedir octubre.
        SondaPeriodoMovimiento.trasOperacion = { _, operacion, mes ->
            if (Thread.currentThread().name == "k4-t1" && operacion == "obtenerOCrearBloqueado" && mes == septiembre && t1TieneSeptiembre.count > 0) {
                t1TieneSeptiembre.countDown()
                liberarT1.await(30, TimeUnit.SECONDS)
            }
        }
        val ejecutor1 = Executors.newSingleThreadExecutor { Thread(it, "k4-t1") }
        val ejecutor2 = Executors.newSingleThreadExecutor { Thread(it, "k4-t2") }
        try {
            sinTransaccionEnCurso("K4")
            val t1 = ejecutor1.submit<Any> { movimientoService.actualizar(u, a, gasto(octubre.atDay(12), "111.00")) }
            assertTrue(t1TieneSeptiembre.await(30, TimeUnit.SECONDS), "T1 debía bloquear septiembre")

            val t2 = ejecutor2.submit<Any> { movimientoService.actualizar(u, b, gasto(septiembre.atDay(12), "222.00")) }
            // Coordinación explícita: se espera a que PostgreSQL muestre a T2 esperando un bloqueo de cabecera (con plazo máximo).
            val limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            var t2Espera = false
            while (!t2.isDone && System.nanoTime() < limite) {
                if (esperandoBloqueoDeCabecera() == 1) {
                    t2Espera = true
                    break
                }
                Thread.onSpinWait()
            }
            val pedidosT2AlEsperar = mesesPedidos("k4-t2")
            val t2TerminoAntes = t2.isDone

            liberarT1.countDown()
            val error1 = runCatching { t1.get(30, TimeUnit.SECONDS) }.exceptionOrNull()
            val error2 = runCatching { t2.get(30, TimeUnit.SECONDS) }.exceptionOrNull()
            val final = estadoConfirmado(u)

            informe += Fila(
                "G3-K4", "MovimientoService.actualizar cruzado", "T2 esperó el bloqueo=$t2Espera, T2 terminó antes de liberar a T1=$t2TerminoAntes, " +
                    "meses pedidos por T2 al esperar=$pedidosT2AlEsperar, orden T1=${mesesPedidos("k4-t1")}, orden T2=${mesesPedidos("k4-t2")}, " +
                    "error T1=${error1?.javaClass?.simpleName}, error T2=${error2?.javaClass?.simpleName}, " +
                    "fin=${SondaTransaccional.finalizaciones.map { it.estado }}, estado final=[$final]",
            )

            assertTrue(t2Espera, "T2 debía quedar esperando el bloqueo de septiembre")
            assertFalse(t2TerminoAntes)
            assertEquals(listOf(septiembre), pedidosT2AlEsperar, "T2 pide primero septiembre (orden ascendente) y no toma octubre antes")
            assertNull(error1, "T1 sin error: $error1")
            assertNull(error2, "T2 sin error (sin interbloqueo): $error2")
            assertEquals(listOf(septiembre, octubre), mesesPedidos("k4-t1"))
            assertEquals(listOf(septiembre, octubre), mesesPedidos("k4-t2"))
            assertEquals(listOf("COMMITTED", "COMMITTED"), SondaTransaccional.finalizaciones.map { it.estado })
            assertTrue(final.contains("M 2026-09-12 GASTO 222.00") && final.contains("M 2026-10-12 GASTO 111.00"), final)
        } finally {
            liberarT1.countDown()
            ejecutor1.shutdownNow()
            ejecutor2.shutdownNow()
        }
    }

    // ------------------------------------------------------------------ A: dentro de AnalisisService.calcular real (G4, se queda en el backend)

    @Test
    fun `G3-A evaluarSuficiencia se une a la transaccion del analisis real`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        reiniciarSondas()
        sinTransaccionEnCurso("G3-A")

        analisisService.calcular(u, octubre)

        val obs = SondaTransaccional.observaciones.toList()
        val fin = SondaTransaccional.finalizaciones.map { it.estado }
        val e = entradas()

        informe += Fila(
            "G3-A", "AnalisisService.calcular", "entradas en el gestor=$e, físicas=${obs.map { it.idFisica }.distinct().size}, " +
                "meses bloqueados=${mesesPedidos()}, operaciones=${operaciones(obs)}, fin=$fin",
        )

        assertEquals("AnalisisService.calcular(nueva, rw)", e.first())
        assertTrue("PeriodoService.evaluarSuficiencia(unida, ro)" in e, "evaluarSuficiencia se une: $e")
        assertEquals(1, obs.map { it.idFisica }.distinct().size)
        assertEquals(listOf(YearMonth.of(2026, 7), agosto, septiembre, octubre), mesesPedidos())
        assertEquals(listOf("COMMITTED"), fin)
    }

    // ------------------------------------------------------------------ informe

    private data class Fila(val prueba: String, val caso: String, val observado: String)

    companion object {
        private val informe = java.util.concurrent.CopyOnWriteArrayList<Fila>()

        @JvmStatic
        @AfterAll
        fun escribirInforme() {
            if (informe.isEmpty()) return
            val ruta = Path.of("build/caracterizacion/transacciones-periodo-movimiento.md")
            Files.createDirectories(ruta.parent)
            val texto = buildString {
                appendLine("# Caracterización transaccional del grupo G3 (PeriodoService, MovimientoService)")
                appendLine()
                appendLine("| Prueba | Caso | Observado |")
                appendLine("|---|---|---|")
                informe.sortedWith(compareBy({ it.prueba }, { it.caso })).forEach { appendLine("| ${it.prueba} | ${it.caso} | ${it.observado.replace("|", "/")} |") }
            }
            Files.writeString(ruta, texto)
        }
    }
}
