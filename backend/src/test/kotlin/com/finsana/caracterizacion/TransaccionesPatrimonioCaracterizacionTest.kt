package com.finsana.caracterizacion

import com.finsana.GanchosPruebasConfig
import com.finsana.IntegracionBase
import com.finsana.RelojPruebaConfig
import com.finsana.finanzas.domain.ActivoService
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.Deuda
import com.finsana.finanzas.domain.Activo
import com.finsana.finanzas.domain.DeudaService
import com.finsana.finanzas.domain.EdicionActivo
import com.finsana.finanzas.domain.EdicionDeuda
import com.finsana.finanzas.domain.Pasivo
import com.finsana.finanzas.domain.PasivoService
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import com.finsana.shared.domain.Transacciones
import com.finsana.shared.infrastructure.TransaccionesSpring
import jakarta.persistence.EntityManagerFactory
import org.hibernate.Session
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.orm.jpa.EntityManagerFactoryUtils
import org.springframework.orm.jpa.EntityManagerHolder
import org.springframework.orm.jpa.JpaTransactionManager
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.UnexpectedRollbackException
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * CARACTERIZACIÓN del comportamiento transaccional ACTUAL de los 16 métodos de `OperacionesPatrimonio.kt`
 * (DeudaService, ActivoService, PasivoService), antes de la fase 1b. No cambia producción: fija lo que hoy ocurre para
 * poder compararlo después.
 *
 * - Solo PostgreSQL desechable de Testcontainers (vía [IntegracionBase]); nunca la base de uso.
 * - Los servicios se usan como beans reales (proxies de Spring). Salvo en las pruebas de participación, que lo hacen a
 *   propósito, ninguna prueba abre una transacción alrededor de la llamada: se comprueba antes de cada llamada.
 * - Observa con [SondaTransaccional] (solo los puertos). Los cambios confirmados se comprueban desde OTRA conexión del
 *   pool con autocommit, que solo ve datos confirmados (READ COMMITTED).
 *
 * Escribe un resumen legible en `build/caracterizacion/transacciones-patrimonio.md`.
 */
@Import(RelojPruebaConfig::class, GanchosPruebasConfig::class, SondaTransaccionalConfig::class)
class TransaccionesPatrimonioCaracterizacionTest : IntegracionBase() {

    @Autowired lateinit var deudaService: DeudaService
    @Autowired lateinit var activoService: ActivoService
    @Autowired lateinit var pasivoService: PasivoService
    @Autowired lateinit var txManager: PlatformTransactionManager
    @Autowired lateinit var dataSource: DataSource
    @Autowired lateinit var emf: EntityManagerFactory
    @Autowired lateinit var contexto: ApplicationContext

    @BeforeEach
    fun limpiar() = SondaTransaccional.reiniciar()

    @AfterEach
    fun limpiarAlTerminar() = SondaTransaccional.reiniciar()

    // ------------------------------------------------------------------ catálogo de los 16 métodos

    /** Un método del servicio, con su recurso, la operación de puerto que escribe y cómo leer el estado. */
    private inner class Metodo(
        val clase: Class<*>,
        val nombre: String,
        val soloLecturaDeclarado: Boolean,
        val recurso: String,
        /** Operación del puerto tras la cual se inyecta el fallo en C2 (solo escrituras). */
        val operacionEscritura: String?,
        /** Crea el recurso previo por JDBC (fuera de la sonda y de cualquier transacción). null si no hace falta. */
        val preparar: (Long) -> Long?,
        val invocar: (Long, Long?) -> Any?,
    ) {
        val etiqueta get() = "${clase.simpleName}.$nombre"
        val nombreTransaccion get() = "${clase.name}.$nombre"

        /** Id del recurso afectado: el preparado o, si se creó en la llamada, el devuelto. */
        fun idAfectado(preparado: Long?, resultado: Any?): Long? = preparado ?: when (resultado) {
            is Deuda -> resultado.id
            is Activo -> resultado.id
            is Pasivo -> resultado.id
            else -> null
        }
    }

    private val sqlEstado = mapOf(
        "deuda" to "SELECT nombre || '|' || saldo_actual || '|' || pago_mensual || '|' || activa FROM deuda WHERE id = ?",
        "activo" to "SELECT nombre || '|' || valor || '|' || es_reserva_emergencia FROM activo WHERE id = ?",
        "pasivo" to "SELECT nombre || '|' || monto FROM pasivo WHERE id = ?",
    )

    private val metodos: List<Metodo> by lazy {
        val d = DeudaService::class.java
        val a = ActivoService::class.java
        val p = PasivoService::class.java
        val deuda = { u: Long -> crearDeuda(u, "5000.00", "900.00") }
        val activo = { u: Long -> crearActivo(u, "LIQUIDO", "1000.00") }
        val pasivo = { u: Long -> crearPasivo(u, "300.00") }
        listOf(
            Metodo(d, "crear", false, "deuda", "crear", { null }) { u, _ -> deudaService.crear(u, DatosDeuda("nueva", TipoDeuda.OTRA, BigDecimal("100.00"), BigDecimal("10.00"))) },
            Metodo(d, "listar", true, "deuda", null, deuda) { u, _ -> deudaService.listar(u, null) },
            Metodo(d, "obtener", true, "deuda", null, deuda) { u, id -> deudaService.obtener(u, id!!) },
            Metodo(d, "editar", false, "deuda", "editar", deuda) { u, id -> deudaService.editar(u, id!!, EdicionDeuda("editada", TipoDeuda.OTRA, BigDecimal("50.00"))) },
            Metodo(d, "actualizarSaldo", false, "deuda", "actualizarSaldo", deuda) { u, id -> deudaService.actualizarSaldo(u, id!!, BigDecimal("1234.00")) },
            Metodo(a, "crear", false, "activo", "crear", { null }) { u, _ -> activoService.crear(u, DatosActivo("nuevo", TipoActivo.LIQUIDO, BigDecimal("100.00"))) },
            Metodo(a, "listar", true, "activo", null, activo) { u, _ -> activoService.listar(u) },
            Metodo(a, "obtener", true, "activo", null, activo) { u, id -> activoService.obtener(u, id!!) },
            Metodo(a, "editar", false, "activo", "editar", activo) { u, id -> activoService.editar(u, id!!, EdicionActivo("editado", BigDecimal("999.00"))) },
            Metodo(a, "eliminar", false, "activo", "eliminar", activo) { u, id -> activoService.eliminar(u, id!!) },
            Metodo(a, "definirReservaEmergencia", false, "activo", "definirReservaEmergencia", activo) { u, id -> activoService.definirReservaEmergencia(u, id!!, true) },
            Metodo(p, "crear", false, "pasivo", "crear", { null }) { u, _ -> pasivoService.crear(u, DatosPasivo("nuevo", BigDecimal("100.00"))) },
            Metodo(p, "listar", true, "pasivo", null, pasivo) { u, _ -> pasivoService.listar(u) },
            Metodo(p, "obtener", true, "pasivo", null, pasivo) { u, id -> pasivoService.obtener(u, id!!) },
            Metodo(p, "editar", false, "pasivo", "editar", pasivo) { u, id -> pasivoService.editar(u, id!!, DatosPasivo("editado", BigDecimal("77.00"))) },
            Metodo(p, "eliminar", false, "pasivo", "eliminar", pasivo) { u, id -> pasivoService.eliminar(u, id!!) },
        )
    }

    // ------------------------------------------------------------------ utilidades de lectura

    /** Estado confirmado: una conexión NUEVA del pool, con autocommit (no la de ninguna transacción en curso). */
    private fun estadoConfirmado(recurso: String, id: Long?): String? = id?.let {
        dataSource.connection.use { c ->
            c.autoCommit = true
            c.prepareStatement(sqlEstado.getValue(recurso)).use { ps ->
                ps.setLong(1, it)
                ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
            }
        }
    }

    /** Estado visto por la transacción EN CURSO (JdbcTemplate usa la conexión ligada a ella). */
    private fun estadoEnLaTransaccion(recurso: String, id: Long): String? =
        jdbc.query(sqlEstado.getValue(recurso), { rs, _ -> rs.getString(1) }, id).firstOrNull()

    /** Cambios de entidades gestionadas por Hibernate aún no enviados a la base. */
    private fun hibernatePendiente(): Boolean =
        requireNotNull(EntityManagerFactoryUtils.getTransactionalEntityManager(emf)) { "no hay EntityManager transaccional" }
            .unwrap(Session::class.java).isDirty

    /** Identidad física de la transacción en curso, por la conexión ligada. */
    private fun idFisicaActual(): String {
        val f = jdbc.queryForMap("SELECT pg_backend_pid() AS pid, transaction_timestamp()::text AS inicio")
        return "${(f["pid"] as Number).toInt()}@${f["inicio"]}"
    }

    private fun sinTransaccionEnCurso(etiqueta: String) =
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "$etiqueta: la prueba no debe llamar dentro de una transacción")

    // ------------------------------------------------------------------ C1: transacción efectiva de cada método

    @TestFactory
    fun `C1 cada metodo usa su propia transaccion fisica con la marca y el aislamiento observados`() = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            SondaTransaccional.reiniciar()
            val u = crearUsuario()
            val preparado = m.preparar(u)
            val antes = estadoConfirmado(m.recurso, preparado)
            sinTransaccionEnCurso(m.etiqueta)

            val resultado = m.invocar(u, preparado)

            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.toList()
            val id = m.idAfectado(preparado, resultado)
            val despues = estadoConfirmado(m.recurso, id)
            val fisicas = obs.map { it.idFisica }.distinct()
            val esperadoPg = if (m.soloLecturaDeclarado) "on" else "off"
            val xidAsignado = obs.any { it.xid != null }

            informe += Fila(
                "C1", m.etiqueta, "transacción activa=${obs.all { it.activa }}, físicas=${fisicas.size}, nombre=${obs.map { it.nombre }.distinct()}, " +
                    "readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, " +
                    "aislamiento Spring=${obs.map { it.aislamientoSpring }.distinct()}, PG=${obs.map { it.aislamientoPg }.distinct()}, " +
                    "conexión ligada=${obs.all { it.conexionLigada }}, xid asignado=$xidAsignado, fin=${fin.map { it.estado }}, " +
                    "observaciones=${obs.size}, cambio confirmado visible desde otra conexión=${antes != despues}",
            )

            assertTrue(obs.isNotEmpty(), "${m.etiqueta}: el método no llegó al puerto")
            assertTrue(obs.all { it.activa && it.sincronizacion && it.conexionLigada }, "${m.etiqueta}: transacción activa y conexión ligada")
            assertEquals(1, fisicas.size, "${m.etiqueta}: todas las llamadas al puerto en UNA transacción física")
            assertEquals(listOf(m.nombreTransaccion), obs.map { it.nombre }.distinct(), "${m.etiqueta}: nombre de la transacción")
            assertEquals(listOf(m.soloLecturaDeclarado), obs.map { it.soloLecturaSpring }.distinct(), "${m.etiqueta}: readOnly de Spring")
            assertEquals(listOf(esperadoPg), obs.map { it.soloLecturaPg }.distinct(), "${m.etiqueta}: transaction_read_only de PostgreSQL")
            assertEquals(listOf<Int?>(null), obs.map { it.aislamientoSpring }.distinct(), "${m.etiqueta}: aislamiento por defecto en Spring")
            assertEquals(listOf("read committed"), obs.map { it.aislamientoPg }.distinct(), "${m.etiqueta}: aislamiento efectivo en PostgreSQL")
            assertEquals(listOf(SondaTransaccional.Finalizacion(fisicas.single(), "COMMITTED")), fin, "${m.etiqueta}: una confirmación de esa transacción")
            if (m.soloLecturaDeclarado) {
                assertFalse(xidAsignado, "${m.etiqueta}: una lectura no asigna xid")
                assertEquals(antes, despues, "${m.etiqueta}: una lectura no cambia datos")
            } else {
                assertTrue(xidAsignado, "${m.etiqueta}: la escritura asigna xid dentro de la transacción")
                assertNotEquals(antes, despues, "${m.etiqueta}: el cambio queda confirmado y visible desde otra conexión")
            }
        }
    }

    // ------------------------------------------------------------------ C2: rollback tras una escritura real

    private class FalloInyectado(mensaje: String) : RuntimeException(mensaje)

    private class EstadoEnElFallo(var pendienteHibernate: Boolean? = null, var enLaTransaccion: String? = null, var confirmado: String? = null, var id: Long? = null)

    @TestFactory
    fun `C2 un fallo despues de una escritura enviada revierte todo`() = metodos.filter { it.operacionEscritura != null }.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            SondaTransaccional.reiniciar()
            val u = crearUsuario()
            val preparado = m.preparar(u)
            val antes = estadoConfirmado(m.recurso, preparado)
            val enFallo = EstadoEnElFallo()
            SondaTransaccional.fallo = SondaTransaccional.Fallo(m.recurso, m.operacionEscritura!!, { FalloInyectado("fallo inyectado tras ${m.operacionEscritura}") }) { resultado ->
                val id = m.idAfectado(preparado, resultado)
                enFallo.id = id
                enFallo.pendienteHibernate = hibernatePendiente()
                enFallo.enLaTransaccion = id?.let { estadoEnLaTransaccion(m.recurso, it) }
                enFallo.confirmado = estadoConfirmado(m.recurso, id)
            }
            sinTransaccionEnCurso(m.etiqueta)

            val lanzada = runCatching { m.invocar(u, preparado) }.exceptionOrNull()
            val fin = SondaTransaccional.finalizaciones.toList()
            val tras = estadoConfirmado(m.recurso, enFallo.id ?: preparado)

            informe += Fila(
                "C2", m.etiqueta, "excepción=${lanzada?.javaClass?.simpleName}, Hibernate pendiente=${enFallo.pendienteHibernate}, " +
                    "SQL enviado (visto en la transacción)=${enFallo.enLaTransaccion != antes}, confirmado en el fallo=${enFallo.confirmado != antes}, " +
                    "fin=${fin.map { it.estado }}, estado posterior = anterior: ${tras == antes}",
            )

            assertTrue(lanzada is FalloInyectado, "${m.etiqueta}: se propaga la excepción inyectada, no otra (${lanzada})")
            assertEquals(false, enFallo.pendienteHibernate, "${m.etiqueta}: no quedan cambios pendientes en Hibernate (el adaptador hace flush)")
            assertNotEquals(antes, enFallo.enLaTransaccion, "${m.etiqueta}: el SQL ya se envió: la propia transacción ve el cambio")
            assertEquals(antes, enFallo.confirmado, "${m.etiqueta}: otra conexión aún no ve el cambio (no confirmado)")
            assertEquals(listOf("ROLLED_BACK"), fin.map { it.estado }, "${m.etiqueta}: la transacción física se revierte")
            assertEquals(antes, tras, "${m.etiqueta}: desde una transacción nueva no queda ningún cambio")
        }
    }

    @Test
    fun `C2 una excepcion comprobada tras la escritura CONFIRMA la transaccion y se propaga sin envolver`() {
        val u = crearUsuario()
        val id = crearDeuda(u, "5000.00", "900.00")
        val antes = estadoConfirmado("deuda", id)
        SondaTransaccional.fallo = SondaTransaccional.Fallo("deuda", "editar", { IOException("comprobada inyectada") })
        sinTransaccionEnCurso("editar con IOException")

        val lanzada = runCatching { deudaService.editar(u, id, EdicionDeuda("editada", TipoDeuda.OTRA, BigDecimal("50.00"))) }.exceptionOrNull()
        val fin = SondaTransaccional.finalizaciones.map { it.estado }
        val tras = estadoConfirmado("deuda", id)
        informe += Fila("C2", "DeudaService.editar + IOException", "excepción=${lanzada?.javaClass?.name}, fin=$fin, cambio confirmado=${tras != antes}")

        assertTrue(lanzada is IOException, "se propaga la IOException tal cual (proxy CGLIB de clase Kotlin): $lanzada")
        assertEquals(listOf("COMMITTED"), fin, "con las reglas por defecto una excepción comprobada NO revierte")
        assertNotEquals(antes, tras, "el cambio queda confirmado")
    }

    @Test
    fun `C2 un Error tras la escritura revierte la transaccion`() {
        val u = crearUsuario()
        val id = crearDeuda(u, "5000.00", "900.00")
        val antes = estadoConfirmado("deuda", id)
        SondaTransaccional.fallo = SondaTransaccional.Fallo("deuda", "editar", { AssertionError("error inyectado") })
        sinTransaccionEnCurso("editar con Error")

        val lanzada = runCatching { deudaService.editar(u, id, EdicionDeuda("editada", TipoDeuda.OTRA, BigDecimal("50.00"))) }.exceptionOrNull()
        val fin = SondaTransaccional.finalizaciones.map { it.estado }
        informe += Fila("C2", "DeudaService.editar + Error", "excepción=${lanzada?.javaClass?.name}, fin=$fin, estado igual=${estadoConfirmado("deuda", id) == antes}")

        assertTrue(lanzada is AssertionError)
        assertEquals(listOf("ROLLED_BACK"), fin)
        assertEquals(antes, estadoConfirmado("deuda", id))
    }

    // ------------------------------------------------------------------ participación en una transacción externa

    private fun plantilla(soloLectura: Boolean, nombre: String) = TransactionTemplate(txManager).apply {
        isReadOnly = soloLectura
        setName(nombre)
    }

    @TestFactory
    fun `P1 dentro de una transaccion externa de escritura cada metodo se une a ella`() = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            SondaTransaccional.reiniciar()
            val u = crearUsuario()
            val preparado = m.preparar(u)
            val antes = estadoConfirmado(m.recurso, preparado)
            var externa: String? = null
            var finDuranteLaExterna: Int? = null
            var resultado: Any? = null
            sinTransaccionEnCurso(m.etiqueta)

            plantilla(false, "externa-escritura").execute {
                externa = idFisicaActual()
                resultado = m.invocar(u, preparado)
                finDuranteLaExterna = SondaTransaccional.finalizaciones.size
            }
            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.toList()
            val despues = estadoConfirmado(m.recurso, m.idAfectado(preparado, resultado))

            informe += Fila(
                "P1", m.etiqueta, "misma física que la externa=${obs.all { it.idFisica == externa }}, nombre=${obs.map { it.nombre }.distinct()}, " +
                    "readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, " +
                    "fin durante la externa=$finDuranteLaExterna, fin=${fin.map { it.estado }}",
            )

            assertTrue(obs.isNotEmpty())
            assertTrue(obs.all { it.idFisica == externa }, "${m.etiqueta}: se une a la transacción física externa")
            assertEquals(listOf<String?>("externa-escritura"), obs.map { it.nombre }.distinct(), "${m.etiqueta}: no abre otra (el nombre sigue siendo el de la externa)")
            assertEquals(listOf(false), obs.map { it.soloLecturaSpring }.distinct(), "${m.etiqueta}: su readOnly declarado no cambia la externa")
            assertEquals(listOf("off"), obs.map { it.soloLecturaPg }.distinct())
            assertEquals(0, finDuranteLaExterna, "${m.etiqueta}: el método no confirma por su cuenta")
            assertEquals(listOf(SondaTransaccional.Finalizacion(externa!!, "COMMITTED")), fin, "${m.etiqueta}: solo la externa confirma")
            if (m.soloLecturaDeclarado) assertEquals(antes, despues) else assertNotEquals(antes, despues)
        }
    }

    @TestFactory
    fun `P2 una escritura dentro de una transaccion externa de solo lectura no confirma cambios`() = metodos.filter { !it.soloLecturaDeclarado }.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            SondaTransaccional.reiniciar()
            val u = crearUsuario()
            val preparado = m.preparar(u)
            val antesPorUsuario = filasDelUsuario(m.recurso, u)
            val antes = estadoConfirmado(m.recurso, preparado)
            var resultado: Any? = null
            sinTransaccionEnCurso(m.etiqueta)

            val lanzada = runCatching { plantilla(true, "externa-lectura").execute { resultado = m.invocar(u, preparado) } }.exceptionOrNull()
            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }
            val despues = estadoConfirmado(m.recurso, preparado)
            val despuesPorUsuario = filasDelUsuario(m.recurso, u)

            informe += Fila(
                "P2", m.etiqueta, "excepción=${lanzada?.let { "${it.javaClass.simpleName}: ${it.message?.lineSequence()?.firstOrNull()?.take(110)}" }}, " +
                    "readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, " +
                    "fin=$fin, resultado devuelto=${resultado != null}, datos sin cambio=${antes == despues && antesPorUsuario == despuesPorUsuario}",
            )

            assertTrue(obs.isNotEmpty())
            assertEquals(listOf(true), obs.map { it.soloLecturaSpring }.distinct(), "${m.etiqueta}: hereda el readOnly de la externa")
            assertEquals(listOf("on"), obs.map { it.soloLecturaPg }.distinct(), "${m.etiqueta}: PostgreSQL está en solo lectura")
            assertEquals(antes, despues, "${m.etiqueta}: no se confirma ningún cambio del recurso")
            assertEquals(antesPorUsuario, despuesPorUsuario, "${m.etiqueta}: no aparecen ni desaparecen filas")
        }
    }

    private fun filasDelUsuario(recurso: String, u: Long): Int =
        jdbc.queryForObject("SELECT count(*) FROM $recurso WHERE usuario_id = ?", Int::class.javaObjectType, u)!!

    @Test
    fun `P3 un fallo dentro de un metodo unido deja la externa rollback-only aunque se capture`() {
        val u = crearUsuario()
        val id = crearDeuda(u, "5000.00", "900.00")
        val antes = estadoConfirmado("deuda", id)
        SondaTransaccional.fallo = SondaTransaccional.Fallo("deuda", "editar", { FalloInyectado("fallo en un método unido") })
        sinTransaccionEnCurso("P3")

        var capturada: Throwable? = null
        val alConfirmar = runCatching {
            plantilla(false, "externa-que-captura").execute {
                capturada = runCatching { deudaService.editar(u, id, EdicionDeuda("editada", TipoDeuda.OTRA, BigDecimal("50.00"))) }.exceptionOrNull()
            }
        }.exceptionOrNull()
        val fin = SondaTransaccional.finalizaciones.map { it.estado }
        informe += Fila("P3", "DeudaService.editar unido y capturado", "capturada=${capturada?.javaClass?.simpleName}, al confirmar la externa=${alConfirmar?.javaClass?.simpleName}, fin=$fin, estado igual=${estadoConfirmado("deuda", id) == antes}")

        assertTrue(capturada is FalloInyectado)
        assertTrue(alConfirmar is UnexpectedRollbackException, "la externa no puede confirmar: $alConfirmar")
        assertEquals(listOf("ROLLED_BACK"), fin)
        assertEquals(antes, estadoConfirmado("deuda", id))
    }

    // ------------------------------------------------------------------ reglas efectivas del proyecto

    @Test
    fun `R gestor de transacciones unico y su configuracion efectiva`() {
        val gestores = contexto.getBeansOfType(PlatformTransactionManager::class.java)
        val g = txManager as AbstractPlatformTransactionManager
        informe += Fila(
            "R", "gestor", "beans=${gestores.mapValues { it.value.javaClass.name }}, globalRollbackOnParticipationFailure=${g.isGlobalRollbackOnParticipationFailure}, " +
                "rollbackOnCommitFailure=${g.isRollbackOnCommitFailure}, validateExistingTransaction=${g.isValidateExistingTransaction}, " +
                "defaultTimeout=${g.defaultTimeout}, nestedTransactionAllowed=${g.isNestedTransactionAllowed}, transactionSynchronization=${g.transactionSynchronization}, " +
                "failEarlyOnGlobalRollbackOnly=${g.isFailEarlyOnGlobalRollbackOnly}",
        )
        assertEquals(1, gestores.size, "un solo PlatformTransactionManager")
        assertTrue(txManager is JpaTransactionManager)
        assertTrue(g.isGlobalRollbackOnParticipationFailure)
        assertFalse(g.isRollbackOnCommitFailure)
        assertFalse(g.isValidateExistingTransaction)
        assertEquals(TransactionDefinition.TIMEOUT_DEFAULT, g.defaultTimeout)
        assertEquals(AbstractPlatformTransactionManager.SYNCHRONIZATION_ALWAYS, g.transactionSynchronization)
        assertFalse(g.isFailEarlyOnGlobalRollbackOnly)
        // Fase 1b: los servicios ya no son proxies con @Transactional; el límite lo pone el puerto Transacciones, implementado
        // con este mismo gestor. Las reglas efectivas por método se comprueban por comportamiento en las pruebas RC.
        listOf(deudaService, activoService, pasivoService).forEach { assertFalse(AopUtils.isAopProxy(it), "${it.javaClass}: sin proxy de Spring") }
        val transacciones = contexto.getBean(Transacciones::class.java)
        assertTrue(transacciones is TransaccionesSpring, "Transacciones implementado con TransaccionesSpring: ${transacciones.javaClass}")
        assertEquals(1, contexto.getBeansOfType(Transacciones::class.java).size, "una sola implementación de Transacciones")
    }

    // ------------------------------------------------------------------ reglas efectivas por COMPORTAMIENTO (independientes del mecanismo)

    private class ComprobadaInyectada(mensaje: String) : IOException(mensaje)
    private class ErrorInyectado(mensaje: String) : Error(mensaje)

    /** Operación de puerto tras la que se inyecta el fallo: la de escritura, o la de lectura en los métodos de solo lectura. */
    private fun operacionObservada(m: Metodo): String = m.operacionEscritura ?: if (m.nombre == "listar") "listar" else "buscar"

    private class DefinicionVista(var nombre: String? = null, var soloLectura: Boolean? = null, var aislamiento: Int? = -99, var conTimeout: Boolean? = null)

    @TestFactory
    fun `RC reglas de rollback y definicion efectivas de cada metodo por comportamiento`() = metodos.flatMap { m ->
        listOf<Pair<String, (String) -> Throwable>>(
            "RuntimeException" to { msg -> FalloInyectado(msg) },
            "IOException" to { msg -> ComprobadaInyectada(msg) },
            "Error" to { msg -> ErrorInyectado(msg) },
        ).map { (tipo, crearExcepcion) ->
            DynamicTest.dynamicTest("${m.etiqueta} + $tipo") {
                SondaTransaccional.reiniciar()
                val u = crearUsuario()
                val preparado = m.preparar(u)
                val antes = estadoConfirmado(m.recurso, preparado)
                var inyectada: Throwable? = null
                var idAfectado: Long? = preparado
                val vista = DefinicionVista()
                val claveRecurso = (txManager as JpaTransactionManager).entityManagerFactory!!
                SondaTransaccional.fallo = SondaTransaccional.Fallo(m.recurso, operacionObservada(m), { crearExcepcion("$tipo inyectada en ${m.etiqueta}").also { inyectada = it } }) { resultado ->
                    idAfectado = m.idAfectado(preparado, resultado)
                    vista.nombre = TransactionSynchronizationManager.getCurrentTransactionName()
                    vista.soloLectura = TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                    vista.aislamiento = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel()
                    vista.conTimeout = (TransactionSynchronizationManager.getResource(claveRecurso) as EntityManagerHolder).hasTimeout()
                }
                sinTransaccionEnCurso(m.etiqueta)

                val lanzada = runCatching { m.invocar(u, preparado) }.exceptionOrNull()
                val fin = SondaTransaccional.finalizaciones.map { it.estado }
                val tras = estadoConfirmado(m.recurso, idAfectado)
                val confirma = tipo == "IOException"

                informe += Fila(
                    "RC", "${m.etiqueta} + $tipo", "misma instancia propagada=${lanzada === inyectada}, fin=$fin, cambio confirmado=${tras != antes}, " +
                        "nombre=${vista.nombre}, readOnly=${vista.soloLectura}, aislamiento Spring=${vista.aislamiento}, timeout=${vista.conTimeout}",
                )

                assertNotNull(inyectada, "${m.etiqueta}: el fallo llegó a inyectarse")
                assertTrue(lanzada === inyectada, "${m.etiqueta}: se propaga la MISMA instancia, sin envolver ($lanzada)")
                assertEquals(listOf(if (confirma) "COMMITTED" else "ROLLED_BACK"), fin, "${m.etiqueta} + $tipo: desenlace")
                if (confirma && !m.soloLecturaDeclarado) {
                    assertNotEquals(antes, tras, "${m.etiqueta}: con excepción comprobada el cambio se confirma")
                } else {
                    assertEquals(antes, tras, "${m.etiqueta} + $tipo: no queda ningún cambio")
                }
                assertEquals(m.nombreTransaccion, vista.nombre, "${m.etiqueta}: nombre de la transacción")
                assertEquals(m.soloLecturaDeclarado, vista.soloLectura, "${m.etiqueta}: readOnly")
                assertNull(vista.aislamiento, "${m.etiqueta}: aislamiento por defecto")
                assertEquals(false, vista.conTimeout, "${m.etiqueta}: sin timeout")
            }
        }
    }

    // ------------------------------------------------------------------ informe

    private data class Fila(val prueba: String, val caso: String, val observado: String)

    companion object {
        private val informe = java.util.concurrent.CopyOnWriteArrayList<Fila>()

        @JvmStatic
        @AfterAll
        fun escribirInforme() {
            if (informe.isEmpty()) return
            val ruta = Path.of("build/caracterizacion/transacciones-patrimonio.md")
            Files.createDirectories(ruta.parent)
            val texto = buildString {
                appendLine("# Caracterización transaccional de OperacionesPatrimonio.kt (código actual)")
                appendLine()
                appendLine("| Prueba | Caso | Observado |")
                appendLine("|---|---|---|")
                informe.sortedWith(compareBy({ it.prueba }, { it.caso })).forEach { appendLine("| ${it.prueba} | ${it.caso} | ${it.observado.replace("|", "/")} |") }
            }
            Files.writeString(ruta, texto)
        }
    }
}
