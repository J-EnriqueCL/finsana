package com.finsana.caracterizacion

import com.finsana.GanchosPruebas
import com.finsana.GanchosPruebasConfig
import com.finsana.IntegracionBase
import com.finsana.RelojPruebaConfig
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.GeneradorRecomendaciones
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.RecursoNoEncontradoException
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
import org.springframework.test.annotation.DirtiesContext
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.UnexpectedRollbackException
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.sql.SQLException
import java.time.YearMonth
import javax.sql.DataSource
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * CARACTERIZACIÓN del comportamiento ACTUAL del grupo G4 (`AnalisisService`: `calcular`, `obtener`, `listar`) y del
 * cableado de `IndicadorFinancieroService` y `GeneradorRecomendacionesPorReglas`, antes de extraerlos al núcleo. No cambia
 * producción: fija lo que hoy ocurre para compararlo después.
 *
 * - Solo PostgreSQL desechable de Testcontainers (vía [IntegracionBase]); nunca la base de uso.
 * - Los servicios son los beans reales. Antes de cada llamada se comprueba que la prueba no está en una transacción,
 *   salvo en las pruebas que crean una externa a propósito.
 * - Observa con [SondaPeriodoMovimiento] (puertos de periodos, saldos y movimientos; meses bloqueados; entradas en el
 *   gestor) y [SondaAnalisis] (`AnalisisRepositorio`).
 * - El estado confirmado se lee desde OTRA conexión con autocommit; los bloqueos de cabecera se sondean con
 *   `SELECT ... FOR UPDATE NOWAIT` (`55P03` = bloqueada). Una fila creada por una transacción sin confirmar es invisible
 *   para otra conexión.
 *
 * Escribe un resumen legible y determinista en `build/caracterizacion/transacciones-analisis.md`.
 *
 * `@DirtiesContext` (al terminar la clase): esta combinación de configuraciones crea un contexto de Spring propio, y cada
 * contexto en caché conserva su pool de conexiones contra el mismo PostgreSQL desechable. Con este contexto también en
 * caché, la suite completa superaba el límite de conexiones de ese PostgreSQL (`53300 too many clients`) al crear el
 * contexto de otra prueba. Cerrarlo al terminar deja el pico de conexiones como estaba antes de añadir esta clase.
 */
@Import(RelojPruebaConfig::class, GanchosPruebasConfig::class, SondaPeriodoMovimientoConfig::class, SondaAnalisisConfig::class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TransaccionesAnalisisCaracterizacionTest : IntegracionBase() {

    @Autowired lateinit var analisisService: AnalisisService
    @Autowired lateinit var txManager: PlatformTransactionManager
    @Autowired lateinit var dataSource: DataSource
    @Autowired lateinit var emf: EntityManagerFactory
    @Autowired lateinit var contexto: ApplicationContext

    private val junio = YearMonth.of(2026, 6)
    private val julio = YearMonth.of(2026, 7)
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
        SondaAnalisis.reiniciar()
    }

    /**
     * En un `@TestFactory`, `@BeforeEach` corre una sola vez por fábrica, no por prueba dinámica: cada prueba dinámica
     * empieza por aquí, para que ningún fallo inyectado ni gancho de la anterior afecte a su preparación.
     */
    private fun nuevoUsuarioLimpio(): Long {
        reiniciarSondas()
        GanchosPruebas.reiniciar()
        return crearUsuario()
    }

    // ------------------------------------------------------------------ estado (otra conexión, sin ids ni marcas de tiempo)

    /** Cabeceras, análisis (resumen de la fotografía) y recomendaciones del usuario. */
    private val sqlEstado =
        "SELECT 'R ' || periodo || ' ' || estado FROM registro_mensual WHERE usuario_id = ? " +
            "UNION ALL SELECT 'A ' || periodo || ' ' || version_modelo || ' ' || huella_modelo || ' salud=' || salud_puntaje || '/' || " +
            "salud_puntaje_original || '/' || salud_nivel || ' riesgo=' || riesgo_puntaje || '/' || riesgo_puntaje_original || '/' || riesgo_nivel || " +
            "' flujo=' || ingresos_netos || '/' || gastos_consumo || '/' || pagos_deuda_reales || '/' || egresos_totales || '/' || excedente || " +
            "' ind=' || tasa_excedente || '/' || carga_deuda || '/' || cobertura_emergencia || '/' || coalesce(deuda_activos::text, '-') || '/' || " +
            "coalesce(deuda_activos_motivo, '-') || ' eval=' || tasa_excedente_evaluada || '/' || carga_deuda_evaluada || '/' || " +
            "cobertura_emergencia_evaluada || ' ref=' || metodo_gasto_referencia || '/' || coalesce(meses_historial, '-') || '/' || " +
            "gasto_esencial_mensual || '/' || cuotas_previstas || '/' || gasto_referencia_mensual || ' saldo=' || fecha_saldo || '/' || " +
            "saldo_procedencia || '/' || reserva_emergencia || '/' || activos_totales || '/' || pasivos_totales || ' traza=' || " +
            "md5(coalesce(traza_inferencia::text, 'null')) FROM analisis_financiero WHERE usuario_id = ? " +
            "UNION ALL SELECT 'X ' || a.periodo || ' ' || r.prioridad || ' ' || r.codigo || ' ' || r.tipo || ' ' || r.categoria || ' ' || " +
            "md5(r.titulo || '|' || r.explicacion) || ' ' || r.evidencia::text " +
            "FROM recomendacion r JOIN analisis_financiero a ON a.id = r.analisis_id WHERE a.usuario_id = ? " +
            "ORDER BY 1"

    private fun estadoConfirmado(u: Long): String = dataSource.connection.use { c ->
        c.autoCommit = true
        c.prepareStatement(sqlEstado).use { ps ->
            (1..3).forEach { ps.setLong(it, u) }
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) }.joinToString("; ") }
        }
    }

    private fun estadoEnLaTransaccion(u: Long): String = jdbc.query(sqlEstado, { rs, _ -> rs.getString(1) }, u, u, u).joinToString("; ")

    private fun filas(estado: String, prefijo: String) = estado.split("; ").filter { it.startsWith(prefijo) }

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

    private fun cabecera(u: Long, mes: YearMonth) {
        jdbc.update("INSERT INTO registro_mensual (usuario_id, periodo, estado) VALUES (?, ?, 'ABIERTO')", u, mes.atDay(1))
    }

    // ------------------------------------------------------------------ catálogo de los 3 métodos

    private inner class Metodo(
        val nombre: String,
        val soloLectura: Boolean,
        /** Operación de `AnalisisRepositorio` tras la que se inyecta el fallo. */
        val operacion: String,
        /** Datos previos (por los servicios reales); devuelve el id de un análisis ya guardado, o null. */
        val preparar: (Long) -> Long?,
        val invocar: (Long, Long?) -> Any?,
    ) {
        val etiqueta get() = "AnalisisService.$nombre"
        val nombreTransaccion get() = "${AnalisisService::class.java.name}.$nombre"
    }

    private val conAnalisis = { u: Long -> prepararPeriodoValido(u); analisisService.calcular(u, octubre).id }

    private val metodos: List<Metodo> by lazy {
        listOf(
            Metodo("calcular", false, "guardar", { u -> prepararPeriodoValido(u); null }) { u, _ -> analisisService.calcular(u, octubre) },
            Metodo("obtener", true, "buscar", conAnalisis) { u, id -> analisisService.obtener(u, id!!) },
            Metodo("listar", true, "listar", conAnalisis) { u, _ -> analisisService.listar(u, octubre) },
        )
    }

    private val entradasCalcular = listOf(
        "AnalisisService.calcular(nueva, rw)", "PeriodoService.evaluarSuficiencia(unida, ro)",
        "ResumenPeriodoService.resumen(unida, ro)", "GastoReferenciaService.calcular(unida, ro)",
    )

    private class Previo(val u: Long, val id: Long?, val antes: String)

    private fun preparado(m: Metodo): Previo {
        val u = nuevoUsuarioLimpio()
        val id = m.preparar(u)
        reiniciarSondas()
        return Previo(u, id, estadoConfirmado(u))
    }

    // ------------------------------------------------------------------ C1: el método solo

    @TestFactory
    fun `G4-C1 cada metodo solo usa su propia transaccion fisica`() = metodos.map { m ->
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
                "G4-C1", m.etiqueta, "operaciones=${operaciones(obs)}, entradas en el gestor=${entradas()}, físicas=${fisicas.size}, " +
                    "nombre=${obs.map { it.nombre }.distinct()}, readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, " +
                    "PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, aislamiento Spring=${obs.map { it.aislamientoSpring }.distinct()}, " +
                    "PG=${obs.map { it.aislamientoPg }.distinct()}, conexión ligada=${obs.all { it.conexionLigada }}, xid asignado=$xid, " +
                    "fin=${fin.map { it.estado }}, meses bloqueados=${mesesPedidos()}, cambio confirmado=${despues != pr.antes}, " +
                    "filas nuevas=${filas(despues, "").minus(filas(pr.antes, "").toSet())}",
            )

            assertTrue(obs.isNotEmpty())
            assertTrue(obs.all { it.activa && it.sincronizacion && it.conexionLigada })
            assertEquals(1, fisicas.size, "${m.etiqueta}: una transacción física")
            assertEquals(listOf<String?>(m.nombreTransaccion), obs.map { it.nombre }.distinct())
            assertEquals(listOf(m.soloLectura), obs.map { it.soloLecturaSpring }.distinct())
            assertEquals(listOf(esperadoPg), obs.map { it.soloLecturaPg }.distinct())
            assertEquals(listOf<Int?>(null), obs.map { it.aislamientoSpring }.distinct())
            assertEquals(listOf("read committed"), obs.map { it.aislamientoPg }.distinct())
            assertEquals(listOf(SondaTransaccional.Finalizacion(fisicas.single(), "COMMITTED")), fin)
            if (m.soloLectura) {
                assertEquals(listOf("${m.etiqueta}(nueva, ro)"), entradas(), "${m.etiqueta}: una sola entrada, sin anidadas")
                assertFalse(xid)
                assertEquals(pr.antes, despues)
                assertEquals(emptyList(), mesesPedidos(), "${m.etiqueta}: una lectura no bloquea cabeceras")
            } else {
                assertEquals(entradasCalcular, entradas(), "calcular abre una transacción y G2/G3 se unen a ella")
                assertTrue(xid)
                assertEquals(listOf(julio, agosto, septiembre, octubre), mesesPedidos(), "ventana bloqueada en orden ascendente")
                assertEquals(1, filas(despues, "A ").size - filas(pr.antes, "A ").size, "un análisis nuevo")
            }
        }
    }

    // ------------------------------------------------------------------ C2: rollback sin cambios parciales

    private class FalloInyectado(mensaje: String) : RuntimeException(mensaje)
    private class ComprobadaInyectada(mensaje: String) : IOException(mensaje)
    private class ErrorInyectado(mensaje: String) : Error(mensaje)

    private inner class CasoFallo(val caso: String, val preparar: (Long) -> Unit, val motorFalla: Boolean)

    private val casosFallo = listOf(
        CasoFallo("fallo tras guardar, con historial", { u -> prepararPeriodoValido(u) }, motorFalla = false),
        CasoFallo("fallo tras guardar, sin cabeceras anteriores (estimado)", { u -> prepararPeriodoValido(u, historial = false, estimado = "1100.00") }, motorFalla = false),
        CasoFallo("fallo del motor, sin cabeceras anteriores (estimado)", { u -> prepararPeriodoValido(u, historial = false, estimado = "1100.00") }, motorFalla = true),
    )

    private class EnElFallo(var pendienteHibernate: Boolean? = null, var enLaTransaccion: String? = null, var confirmado: String? = null)

    @TestFactory
    fun `G4-C2 un fallo dentro de calcular revierte todo, cabeceras creadas, analisis y recomendaciones`() = casosFallo.map { c ->
        DynamicTest.dynamicTest(c.caso) {
            val u = nuevoUsuarioLimpio()
            c.preparar(u)
            reiniciarSondas()
            val antes = estadoConfirmado(u)
            val enFallo = EnElFallo()
            if (c.motorFalla) {
                GanchosPruebas.fallaMotor = true
            } else {
                SondaTransaccional.fallo = SondaTransaccional.Fallo("analisis", "guardar", { FalloInyectado("fallo tras guardar") }) {
                    enFallo.pendienteHibernate = hibernatePendiente()
                    enFallo.enLaTransaccion = estadoEnLaTransaccion(u)
                    enFallo.confirmado = estadoConfirmado(u)
                }
            }
            sinTransaccionEnCurso(c.caso)

            val lanzada = runCatching { analisisService.calcular(u, octubre) }.exceptionOrNull()
            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }
            val tras = estadoConfirmado(u)

            informe += Fila(
                "G4-C2", c.caso, "excepción=${lanzada?.javaClass?.simpleName}, operaciones=${operaciones(obs)}, Hibernate pendiente=${enFallo.pendienteHibernate}, " +
                    "filas nuevas en la transacción=${enFallo.enLaTransaccion?.let { filas(it, "").minus(filas(antes, "").toSet()).map { f -> f.take(40) } }}, " +
                    "confirmado en el fallo = antes: ${enFallo.confirmado?.let { it == antes }}, fin=$fin, después = antes: ${tras == antes}",
            )

            assertEquals(listOf("ROLLED_BACK"), fin)
            assertEquals(antes, tras, "${c.caso}: sin cambios parciales")
            assertEquals(listOf(julio, agosto, septiembre, octubre), mesesPedidos(), "las cabeceras se pidieron (y crearon) antes del fallo")
            if (c.motorFalla) {
                assertTrue(lanzada is MotorDifusoException, "$lanzada")
                assertFalse(operaciones(obs).contains("analisis.guardar"), "con el motor fallido no se llega a guardar")
            } else {
                assertTrue(lanzada is FalloInyectado, "$lanzada")
                assertEquals(false, enFallo.pendienteHibernate)
                assertEquals(1, filas(enFallo.enLaTransaccion!!, "A ").size - filas(antes, "A ").size, "el análisis ya se envió")
                assertTrue(filas(enFallo.enLaTransaccion!!, "X ").size > filas(antes, "X ").size, "las recomendaciones ya se enviaron")
                assertEquals(antes, enFallo.confirmado, "otra conexión aún no las ve")
            }
        }
    }

    // ------------------------------------------------------------------ RC: reglas de rollback y definición por comportamiento

    private class Vista(var nombre: String? = null, var soloLectura: Boolean? = null, var aislamiento: Int? = -99, var conTimeout: Boolean? = null)

    @TestFactory
    fun `G4-RC reglas de rollback y definicion efectivas por comportamiento`() = metodos.flatMap { m ->
        listOf<Pair<String, (String) -> Throwable>>(
            "RuntimeException" to { msg -> FalloInyectado(msg) },
            "IOException" to { msg -> ComprobadaInyectada(msg) },
            "Error" to { msg -> ErrorInyectado(msg) },
        ).map { (tipo, crear) ->
            DynamicTest.dynamicTest("${m.etiqueta} + $tipo") {
                val pr = preparado(m)
                var inyectada: Throwable? = null
                val vista = Vista()
                SondaTransaccional.fallo = SondaTransaccional.Fallo("analisis", m.operacion, { crear("$tipo inyectada en ${m.etiqueta}").also { inyectada = it } }) {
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
                    "G4-RC", "${m.etiqueta} + $tipo", "misma instancia propagada=${lanzada === inyectada}, fin=$fin, cambio confirmado=${tras != pr.antes}, " +
                        "nombre=${vista.nombre}, readOnly=${vista.soloLectura}, aislamiento Spring=${vista.aislamiento}, timeout=${vista.conTimeout}",
                )

                assertNotNull(inyectada)
                assertTrue(lanzada === inyectada, "${m.etiqueta}: se propaga la MISMA instancia ($lanzada)")
                assertEquals(listOf(if (confirma) "COMMITTED" else "ROLLED_BACK"), fin)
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
    fun `G4-P1 dentro de una transaccion externa de escritura se une a ella`() = participacion(metodos, false, "externa-escritura", "G4-P1")

    @TestFactory
    fun `G4-PR las lecturas dentro de una transaccion externa de solo lectura se unen a ella`() =
        participacion(metodos.filter { it.soloLectura }, true, "externa-lectura", "G4-PR")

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
            val ro = if (soloLectura) "ro" else "rw"
            val esperadas = if (m.soloLectura) {
                listOf("$nombreExterna(nueva, $ro)", "${m.etiqueta}(unida, ro)")
            } else {
                listOf("$nombreExterna(nueva, $ro)", "${m.etiqueta}(unida, rw)") + entradasCalcular.drop(1)
            }

            informe += Fila(
                grupo, m.etiqueta, "misma física que la externa=${obs.all { it.idFisica == externa }}, entradas en el gestor=${entradas()}, " +
                    "nombre=${obs.map { it.nombre }.distinct()}, readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, " +
                    "PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, fin durante la externa=$finDurante, fin=${fin.map { it.estado }}, " +
                    "cambio confirmado=${despues != pr.antes}",
            )

            assertTrue(obs.isNotEmpty())
            assertTrue(obs.all { it.idFisica == externa })
            assertEquals(listOf<String?>(nombreExterna), obs.map { it.nombre }.distinct())
            assertEquals(listOf(soloLectura), obs.map { it.soloLecturaSpring }.distinct())
            assertEquals(listOf(if (soloLectura) "on" else "off"), obs.map { it.soloLecturaPg }.distinct())
            assertEquals(0, finDurante)
            assertEquals(listOf(SondaTransaccional.Finalizacion(externa!!, "COMMITTED")), fin)
            assertEquals(esperadas, entradas())
            if (m.soloLectura) assertEquals(pr.antes, despues) else assertNotEquals(pr.antes, despues)
        }
    }

    // ------------------------------------------------------------------ P2: calcular dentro de una externa de solo lectura

    private val rechazoSoloLectura = Regex("cannot execute ([A-Z ]+?) in a read-only transaction")

    @Test
    fun `G4-P2 calcular dentro de una transaccion externa de solo lectura falla en PostgreSQL y no confirma nada`() {
        val m = metodos.first { it.nombre == "calcular" }
        val pr = preparado(m)
        sinTransaccionEnCurso(m.etiqueta)

        val lanzada = runCatching { plantilla(true, "externa-lectura").execute { m.invocar(pr.u, pr.id) } }.exceptionOrNull()
        val obs = SondaTransaccional.observaciones.toList()
        val fin = SondaTransaccional.finalizaciones.map { it.estado }
        val despues = estadoConfirmado(pr.u)
        val fallaEn = obs.lastOrNull()?.takeIf { it.momento == "antes" }?.let { "${it.puerto}.${it.operacion}" }
        val rechazo = generateSequence(lanzada) { it.cause }.mapNotNull { it.message?.let(rechazoSoloLectura::find)?.groupValues?.get(1) }.firstOrNull()

        informe += Fila(
            "G4-P2", m.etiqueta, "excepción=${lanzada?.javaClass?.name}, rechazo de PostgreSQL=$rechazo, falla en=$fallaEn, operaciones=${operaciones(obs)}, " +
                "readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, fin=$fin, " +
                "datos sin cambio=${despues == pr.antes}",
        )

        assertNotNull(lanzada)
        assertEquals("INSERT", rechazo, "$lanzada")
        assertEquals("periodo.obtenerOCrearBloqueado", fallaEn)
        assertEquals(listOf(true), obs.map { it.soloLecturaSpring }.distinct())
        assertEquals(listOf("on"), obs.map { it.soloLecturaPg }.distinct())
        assertEquals(listOf("ROLLED_BACK"), fin)
        assertEquals(pr.antes, despues)
    }

    // ------------------------------------------------------------------ P3: rollback-only al unirse

    @TestFactory
    fun `G4-P3 un fallo en un metodo unido deja la externa rollback-only aunque se capture`() = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val pr = preparado(m)
            SondaTransaccional.fallo = SondaTransaccional.Fallo("analisis", m.operacion, { FalloInyectado("fallo en ${m.etiqueta} unido") })
            sinTransaccionEnCurso(m.etiqueta)
            var capturada: Throwable? = null
            val alConfirmar = runCatching {
                plantilla(false, "externa-que-captura").execute { capturada = runCatching { m.invocar(pr.u, pr.id) }.exceptionOrNull() }
            }.exceptionOrNull()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }
            val despues = estadoConfirmado(pr.u)

            informe += Fila(
                "G4-P3", m.etiqueta, "capturada=${capturada?.javaClass?.simpleName}, al confirmar la externa=${alConfirmar?.javaClass?.simpleName}, " +
                    "fin=$fin, datos sin cambio=${despues == pr.antes}",
            )

            assertTrue(capturada is FalloInyectado)
            assertTrue(alConfirmar is UnexpectedRollbackException, "$alConfirmar")
            assertEquals(listOf("ROLLED_BACK"), fin)
            assertEquals(pr.antes, despues)
        }
    }

    // ------------------------------------------------------------------ K: cabeceras bloqueadas por calcular

    private val mesesSondeados = listOf(junio, julio, agosto, septiembre, octubre)

    /** Estado de la cabecera de cada mes visto desde otra conexión: `bloqueada`, `libre` o `invisible` (no existe confirmada). */
    private fun sondeo(u: Long): Map<YearMonth, String> = dataSource.connection.use { c ->
        c.autoCommit = true
        mesesSondeados.associateWith { mes ->
            try {
                c.prepareStatement("SELECT id FROM registro_mensual WHERE usuario_id = ? AND periodo = ? FOR UPDATE NOWAIT").use { ps ->
                    ps.setLong(1, u)
                    ps.setObject(2, mes.atDay(1))
                    ps.executeQuery().use { rs -> if (rs.next()) "libre" else "invisible" }
                }
            } catch (e: SQLException) {
                if (e.sqlState == "55P03") "bloqueada" else throw e
            }
        }
    }

    private fun esperado(vararg pares: Pair<String, List<YearMonth>>): Map<YearMonth, String> =
        mesesSondeados.associateWith { mes -> pares.firstOrNull { mes in it.second }?.first ?: "libre" }

    private inner class CasoBloqueo(val caso: String, val preparar: (Long) -> Unit, val enLaEscritura: Map<YearMonth, String>)

    private val casosBloqueo by lazy {
        listOf(
            CasoBloqueo("con historial (julio a septiembre cerrados)", { u -> prepararPeriodoValido(u) }, esperado("bloqueada" to listOf(julio, agosto, septiembre, octubre))),
            CasoBloqueo(
                "sin cabeceras anteriores (estimado)", { u -> prepararPeriodoValido(u, historial = false, estimado = "1100.00") },
                esperado("bloqueada" to listOf(octubre), "invisible" to listOf(julio, agosto, septiembre)),
            ),
        )
    }

    private fun preparadoBloqueo(c: CasoBloqueo): Long {
        val u = nuevoUsuarioLimpio()
        c.preparar(u)
        cabecera(u, junio) // fuera de la ventana: no debe bloquearse
        reiniciarSondas()
        return u
    }

    private class Sondeado(var durante: Map<YearMonth, String>? = null)

    private fun sondearAlGuardar(u: Long, s: Sondeado) {
        val hilo = Thread.currentThread().name
        SondaAnalisis.trasOperacion = { op -> if (op == "guardar" && Thread.currentThread().name == hilo) s.durante = sondeo(u) }
    }

    @TestFactory
    fun `G4-K1 en su propia transaccion calcular bloquea la ventana en orden ascendente hasta confirmar`() = casosBloqueo.map { c ->
        DynamicTest.dynamicTest(c.caso) {
            val u = preparadoBloqueo(c)
            val s = Sondeado()
            sondearAlGuardar(u, s)
            sinTransaccionEnCurso(c.caso)

            analisisService.calcular(u, octubre)

            val trasVolver = sondeo(u)
            val orden = mesesPedidos()

            informe += Fila("G4-K1", c.caso, "orden de petición=$orden, al guardar=${s.durante}, tras volver=$trasVolver, fin=${SondaTransaccional.finalizaciones.map { it.estado }}")

            assertEquals(listOf(julio, agosto, septiembre, octubre), orden)
            assertEquals(c.enLaEscritura, s.durante)
            assertEquals(esperado(), trasVolver, "todas libres (y confirmadas) tras confirmar")
        }
    }

    @Test
    fun `G4-K2 unido a una transaccion externa el bloqueo de la ventana dura hasta que la externa confirma`() {
        val c = casosBloqueo.first()
        val u = preparadoBloqueo(c)
        val s = Sondeado()
        sondearAlGuardar(u, s)
        var trasVolver: Map<YearMonth, String>? = null
        sinTransaccionEnCurso(c.caso)

        plantilla(false, "externa-escritura").execute {
            analisisService.calcular(u, octubre)
            trasVolver = sondeo(u)
        }
        val trasConfirmar = sondeo(u)

        informe += Fila("G4-K2", c.caso, "orden de petición=${mesesPedidos()}, al guardar=${s.durante}, tras volver (externa abierta)=$trasVolver, tras confirmar=$trasConfirmar")

        assertEquals(c.enLaEscritura, s.durante)
        assertEquals(c.enLaEscritura, trasVolver, "el bloqueo sigue con la externa abierta")
        assertEquals(esperado(), trasConfirmar)
    }

    // ------------------------------------------------------------------ R: contenido y persistencia del análisis y sus recomendaciones

    private inner class Escenario(val caso: String, val preparar: (Long) -> Unit)

    private val escenarios = listOf(
        Escenario("periodo válido por defecto") { u -> prepararPeriodoValido(u) },
        Escenario("estimado del usuario, sin historial") { u -> prepararPeriodoValido(u, historial = false, estimado = "1100.00") },
        Escenario("excedente negativo") { u -> prepararPeriodoValido(u, consumoOtro = "2500.00") },
        Escenario("reserva de emergencia cero") { u -> prepararPeriodoValido(u, reserva = "0.00") },
        Escenario("carga de deuda elevada") { u -> prepararPeriodoValido(u, cuotas = "1500.00") },
    )

    private fun md5(texto: String) = MessageDigest.getInstance("MD5").digest(texto.toByteArray()).joinToString("") { "%02x".format(it) }

    @TestFactory
    fun `G4-R el analisis guardado y sus recomendaciones coinciden con lo devuelto, en orden`() = escenarios.map { e ->
        DynamicTest.dynamicTest(e.caso) {
            val u = nuevoUsuarioLimpio()
            e.preparar(u)
            reiniciarSondas()

            val devuelto: AnalisisFinanciero = analisisService.calcular(u, octubre)
            val guardado = estadoConfirmado(u)
            val recsDb = filas(guardado, "X ").map { it.split(" ").take(7).drop(2).joinToString(" ") }
            val recsDevueltas = devuelto.contenido.recomendaciones.map { "${it.prioridad} ${it.codigo} ${it.tipo} ${it.categoria} ${md5(it.titulo + "|" + it.explicacion)}" }
            val leido = analisisService.obtener(u, devuelto.id)

            informe += Fila(
                "G4-R", e.caso, "leído = devuelto (fotografía completa): ${leido == devuelto}, recomendaciones leídas = devueltas y en orden: " +
                    "${leido.contenido.recomendaciones == devuelto.contenido.recomendaciones}, guardado=[${filas(guardado, "A ").joinToString()}], " +
                    "recomendaciones=[${filas(guardado, "X ").joinToString(" ¦ ")}]",
            )

            assertEquals(1, filas(guardado, "A ").size)
            assertEquals(recsDevueltas.sorted(), recsDb.sorted(), "las recomendaciones persistidas son las devueltas")
            assertEquals((1..recsDevueltas.size).toList(), devuelto.contenido.recomendaciones.map { it.prioridad }, "prioridades consecutivas")
            assertEquals(devuelto.contenido.recomendaciones, leido.contenido.recomendaciones, "obtener devuelve las mismas recomendaciones, en el mismo orden")
        }
    }

    // ------------------------------------------------------------------ O: propietario

    @Test
    fun `G4-O otro usuario no obtiene, no lista ni analiza el periodo ajeno`() {
        val a = crearUsuario()
        val idA = conAnalisis(a)
        val b = crearUsuario()
        val antesA = estadoConfirmado(a)
        reiniciarSondas()

        val obtener = runCatching { analisisService.obtener(b, idA) }.exceptionOrNull()
        val lista = analisisService.listar(b, octubre)
        val calcular = runCatching { analisisService.calcular(b, octubre) }.exceptionOrNull()
        val fin = SondaTransaccional.finalizaciones.map { it.estado }

        informe += Fila(
            "G4-O", "usuario B sobre el análisis de A", "obtener=${obtener?.javaClass?.simpleName}, listar total=${lista.total}, " +
                "calcular=${calcular?.javaClass?.simpleName}:${(calcular as? ConflictoException)?.codigo}, fin=$fin, " +
                "entradas en el gestor=${entradas()}, A sin cambios=${estadoConfirmado(a) == antesA}, B sin filas=${estadoConfirmado(b).isEmpty()}",
        )

        assertTrue(obtener is RecursoNoEncontradoException)
        assertEquals(0L, lista.total)
        assertTrue(calcular is ConflictoException)
        assertEquals(antesA, estadoConfirmado(a))
        assertEquals("", estadoConfirmado(b), "B no tiene cabeceras: calcular sale antes de crear o bloquear")
    }

    // ------------------------------------------------------------------ B: cableado de los tres servicios

    @Test
    fun `G4-B beans de IndicadorFinancieroService, GeneradorRecomendaciones y AnalisisService`() {
        val indicador = contexto.getBean(IndicadorFinancieroService::class.java)
        val generador = contexto.getBean(GeneradorRecomendaciones::class.java)
        val nombres = listOf(IndicadorFinancieroService::class.java, GeneradorRecomendaciones::class.java, AnalisisService::class.java)
            .associate { it.simpleName to contexto.getBeanNamesForType(it).toList() }

        informe += Fila(
            "G4-B", "beans", "nombres por tipo=$nombres, clase de indicadorFinancieroService=${indicador.javaClass.name}, proxy=${AopUtils.isAopProxy(indicador)}, " +
                "generador (decorado en pruebas)=${generador.javaClass.simpleName}, proxy=${AopUtils.isAopProxy(generador)}",
        )

        assertEquals(listOf("indicadorFinancieroService"), nombres["IndicadorFinancieroService"])
        assertEquals(listOf("generadorRecomendacionesPorReglas"), nombres["GeneradorRecomendaciones"])
        assertEquals(listOf("analisisService"), nombres["AnalisisService"])
        assertEquals(IndicadorFinancieroService::class.java, indicador.javaClass, "sin proxy ni subclase")
    }

    // ------------------------------------------------------------------ informe

    private data class Fila(val prueba: String, val caso: String, val observado: String)

    companion object {
        private val informe = java.util.concurrent.CopyOnWriteArrayList<Fila>()

        @JvmStatic
        @AfterAll
        fun escribirInforme() {
            if (informe.isEmpty()) return
            val ruta = Path.of("build/caracterizacion/transacciones-analisis.md")
            Files.createDirectories(ruta.parent)
            val texto = buildString {
                appendLine("# Caracterización del grupo G4 (AnalisisService) y del cableado de indicadores y recomendaciones")
                appendLine()
                appendLine("| Prueba | Caso | Observado |")
                appendLine("|---|---|---|")
                informe.sortedWith(compareBy({ it.prueba }, { it.caso })).forEach { appendLine("| ${it.prueba} | ${it.caso} | ${it.observado.replace("|", "/")} |") }
            }
            Files.writeString(ruta, texto)
        }
    }
}
