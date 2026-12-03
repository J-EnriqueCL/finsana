package com.finsana.caracterizacion

import com.finsana.GanchosPruebas
import com.finsana.GanchosPruebasConfig
import com.finsana.IntegracionBase
import com.finsana.RelojPruebaConfig
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.Fixtures
import com.finsana.finanzas.domain.GastoReferenciaService
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.ResumenPeriodoService
import com.finsana.finanzas.domain.SaldoPeriodo
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.orm.jpa.EntityManagerHolder
import org.springframework.orm.jpa.JpaTransactionManager
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.UnexpectedRollbackException
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import java.io.IOException
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * CARACTERIZACIÓN del comportamiento transaccional ACTUAL del grupo G2 (`ResumenPeriodoService.resumen` y
 * `GastoReferenciaService.calcular`), antes de la fase 2. No cambia producción.
 *
 * - Solo PostgreSQL desechable de Testcontainers (vía [IntegracionBase]); nunca la base de uso.
 * - Los servicios son los beans reales. Antes de cada llamada se comprueba que la prueba no está en una transacción,
 *   salvo en P1, PR y P3, que la crean a propósito.
 * - Observa con [SondaConsultaPeriodo] (puertos `MovimientoRepositorio` y `PeriodoRepositorio`).
 *
 * Escribe un resumen legible en `build/caracterizacion/transacciones-consulta-periodo.md`.
 */
@Import(RelojPruebaConfig::class, GanchosPruebasConfig::class, SondaConsultaPeriodoConfig::class)
class TransaccionesConsultaPeriodoCaracterizacionTest : IntegracionBase() {

    @Autowired lateinit var resumenPeriodoService: ResumenPeriodoService
    @Autowired lateinit var gastoReferenciaService: GastoReferenciaService
    @Autowired lateinit var analisisService: AnalisisService
    @Autowired lateinit var txManager: PlatformTransactionManager

    private val octubre = YearMonth.of(2026, 10)

    @BeforeEach
    fun limpiar() {
        SondaTransaccional.reiniciar()
        GanchosPruebas.reiniciar()
    }

    @AfterEach
    fun limpiarAlTerminar() {
        SondaTransaccional.reiniciar()
        GanchosPruebas.reiniciar()
    }

    // ------------------------------------------------------------------ los dos métodos

    private inner class Metodo(
        val clase: Class<*>,
        val nombre: String,
        /** Operación de puerto tras la que se inyecta un fallo en RC y P3. */
        val puerto: String,
        val operacion: String,
        val preparar: (Long) -> Unit,
        val invocar: (Long) -> Any?,
    ) {
        val etiqueta get() = "${clase.simpleName}.$nombre"
        val nombreTransaccion get() = "${clase.name}.$nombre"
    }

    /** Saldo del periodo (objeto de dominio, no se persiste): GastoReferenciaService solo lee sus cuotas y su estimado. */
    private fun saldo() = SaldoPeriodo(
        periodoId = 1, fechaSaldo = octubre.atEndOfMonth(), capturadoEn = Instant.EPOCH,
        procedencia = ProcedenciaSaldos.DECLARADO_USUARIO, posicion = Fixtures.posicion(cuotas = "900.00"),
        gastoEsencialEstimado = BigDecimal("1500.00"), requiereReconfirmacion = false,
    )

    /** Cierra julio, agosto y septiembre para que `calcular` recorra también los totales de los 3 meses. */
    private fun cerrarTresMesesAnteriores(u: Long) = (3 downTo 1).forEach { periodoServiceBase.cerrar(u, octubre.minusMonths(it.toLong())) }

    private val metodos: List<Metodo> by lazy {
        listOf(
            Metodo(ResumenPeriodoService::class.java, "resumen", "movimiento", "totales", { }) { u -> resumenPeriodoService.resumen(u, octubre) },
            Metodo(GastoReferenciaService::class.java, "calcular", "periodo", "estados", ::cerrarTresMesesAnteriores) { u ->
                gastoReferenciaService.calcular(u, octubre, saldo())
            },
        )
    }

    private fun sinTransaccionEnCurso(etiqueta: String) =
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "$etiqueta: la prueba no debe llamar dentro de una transacción")

    private fun idFisicaActual(): String {
        val f = jdbc.queryForMap("SELECT pg_backend_pid() AS pid, transaction_timestamp()::text AS inicio")
        return "${(f["pid"] as Number).toInt()}@${f["inicio"]}"
    }

    private fun plantilla(soloLectura: Boolean, nombre: String) = TransactionTemplate(txManager).apply {
        isReadOnly = soloLectura
        setName(nombre)
    }

    /** Usuario nuevo con los datos previos que necesita el método; la sonda se reinicia DESPUÉS de prepararlos. */
    private fun preparado(m: Metodo): Long {
        val u = crearUsuario()
        m.preparar(u)
        SondaTransaccional.reiniciar()
        return u
    }

    // ------------------------------------------------------------------ C1: el método solo

    @TestFactory
    fun `G2-C1 cada metodo solo usa su propia transaccion de solo lectura`() = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val u = preparado(m)
            sinTransaccionEnCurso(m.etiqueta)
            m.invocar(u)
            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.toList()
            val fisicas = obs.map { it.idFisica }.distinct()

            informe += Fila(
                "G2-C1", m.etiqueta, "operaciones=${obs.filter { it.momento == "antes" }.map { "${it.puerto}.${it.operacion}" }}, físicas=${fisicas.size}, " +
                    "nombre=${obs.map { it.nombre }.distinct()}, readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, " +
                    "PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, aislamiento Spring=${obs.map { it.aislamientoSpring }.distinct()}, " +
                    "PG=${obs.map { it.aislamientoPg }.distinct()}, conexión ligada=${obs.all { it.conexionLigada }}, xid asignado=${obs.any { it.xid != null }}, " +
                    "fin=${fin.map { it.estado }}",
            )

            assertTrue(obs.isNotEmpty(), "${m.etiqueta}: llegó a los puertos")
            assertTrue(obs.all { it.activa && it.sincronizacion && it.conexionLigada })
            assertEquals(1, fisicas.size, "${m.etiqueta}: una transacción física")
            assertEquals(listOf<String?>(m.nombreTransaccion), obs.map { it.nombre }.distinct())
            assertEquals(listOf(true), obs.map { it.soloLecturaSpring }.distinct())
            assertEquals(listOf("on"), obs.map { it.soloLecturaPg }.distinct())
            assertEquals(listOf<Int?>(null), obs.map { it.aislamientoSpring }.distinct())
            assertEquals(listOf("read committed"), obs.map { it.aislamientoPg }.distinct())
            assertFalse(obs.any { it.xid != null }, "${m.etiqueta}: sin xid (solo lectura)")
            assertEquals(listOf(SondaTransaccional.Finalizacion(fisicas.single(), "COMMITTED")), fin)
        }
    }

    // ------------------------------------------------------------------ P1 / PR: dentro de una transacción externa

    @TestFactory
    fun `G2-P1 dentro de una transaccion externa de escritura se une a ella`() = participacion(soloLectura = false, nombreExterna = "externa-escritura", grupo = "G2-P1")

    @TestFactory
    fun `G2-PR dentro de una transaccion externa de solo lectura se une a ella`() = participacion(soloLectura = true, nombreExterna = "externa-lectura", grupo = "G2-PR")

    private fun participacion(soloLectura: Boolean, nombreExterna: String, grupo: String) = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val u = preparado(m)
            var externa: String? = null
            var finDurante: Int? = null
            sinTransaccionEnCurso(m.etiqueta)
            plantilla(soloLectura, nombreExterna).execute {
                externa = idFisicaActual()
                m.invocar(u)
                finDurante = SondaTransaccional.finalizaciones.size
            }
            val obs = SondaTransaccional.observaciones.toList()
            val fin = SondaTransaccional.finalizaciones.toList()
            val pgEsperado = if (soloLectura) "on" else "off"

            informe += Fila(
                grupo, m.etiqueta, "misma física que la externa=${obs.all { it.idFisica == externa }}, nombre=${obs.map { it.nombre }.distinct()}, " +
                    "readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, " +
                    "fin durante la externa=$finDurante, fin=${fin.map { it.estado }}",
            )

            assertTrue(obs.isNotEmpty())
            assertTrue(obs.all { it.idFisica == externa }, "${m.etiqueta}: se une a la transacción física externa")
            assertEquals(listOf<String?>(nombreExterna), obs.map { it.nombre }.distinct())
            assertEquals(listOf(soloLectura), obs.map { it.soloLecturaSpring }.distinct(), "${m.etiqueta}: hereda el modo de la externa")
            assertEquals(listOf(pgEsperado), obs.map { it.soloLecturaPg }.distinct())
            assertEquals(0, finDurante, "${m.etiqueta}: no confirma por su cuenta")
            assertEquals(listOf(SondaTransaccional.Finalizacion(externa!!, "COMMITTED")), fin)
        }
    }

    // ------------------------------------------------------------------ A: dentro de AnalisisService.calcular real

    @Test
    fun `G2-A dentro del analisis real las lecturas de G2 ocurren en su transaccion despues de tomar los bloqueos`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        SondaTransaccional.reiniciar()
        sinTransaccionEnCurso("G2-A")

        analisisService.calcular(u, octubre)

        val obs = SondaTransaccional.observaciones.toList()
        val fin = SondaTransaccional.finalizaciones.toList()
        val ops = obs.map { "${it.puerto}.${it.operacion}" }
        val ultimoBloqueo = obs.indexOfLast { it.operacion == "obtenerOCrearBloqueado" }
        val g2 = obs.withIndex().filter { it.value.operacion == "estados" || it.value.operacion == "totales" }
        val bloqueos = obs.count { it.operacion == "obtenerOCrearBloqueado" && it.momento == "antes" }
        val estados = obs.count { it.operacion == "estados" && it.momento == "antes" }
        val totales = obs.count { it.operacion == "totales" && it.momento == "antes" }

        informe += Fila(
            "G2-A", "AnalisisService.calcular", "físicas=${obs.map { it.idFisica }.distinct().size}, nombre=${obs.map { it.nombre }.distinct()}, " +
                "readOnly Spring=${obs.map { it.soloLecturaSpring }.distinct()}, PG read_only=${obs.map { it.soloLecturaPg }.distinct()}, " +
                "bloqueos=$bloqueos, estados=$estados, totales=$totales, lecturas G2 después del último bloqueo=${g2.all { it.index > ultimoBloqueo }}, " +
                "fin=${fin.map { it.estado }}, secuencia=${ops.filterIndexed { i, _ -> obs[i].momento == "antes" }}",
        )

        assertEquals(1, obs.map { it.idFisica }.distinct().size, "todo el análisis, G2 incluido, en UNA transacción física")
        assertEquals(listOf<String?>("com.finsana.finanzas.domain.AnalisisService.calcular"), obs.map { it.nombre }.distinct())
        assertEquals(listOf(false), obs.map { it.soloLecturaSpring }.distinct(), "el readOnly de G2 no cambia la escritura del análisis")
        assertEquals(listOf("off"), obs.map { it.soloLecturaPg }.distinct())
        assertEquals(4, bloqueos, "3 meses anteriores + el analizado")
        assertEquals(1, estados, "GastoReferenciaService consulta los estados una vez")
        assertEquals(4, totales, "ResumenPeriodoService (1) + GastoReferenciaService con 3 meses cerrados (3)")
        assertTrue(g2.isNotEmpty() && g2.all { it.index > ultimoBloqueo }, "las lecturas de G2 ocurren con los bloqueos ya tomados")
        assertEquals(listOf("COMMITTED"), fin.map { it.estado }, "una sola confirmación, la del análisis")
    }

    // ------------------------------------------------------------------ RC: reglas de rollback por comportamiento

    private class FalloInyectado(mensaje: String) : RuntimeException(mensaje)
    private class ComprobadaInyectada(mensaje: String) : IOException(mensaje)
    private class ErrorInyectado(mensaje: String) : Error(mensaje)

    private class Vista(var nombre: String? = null, var soloLectura: Boolean? = null, var aislamiento: Int? = -99, var conTimeout: Boolean? = null)

    @TestFactory
    fun `G2-RC reglas de rollback y definicion efectivas por comportamiento`() = metodos.flatMap { m ->
        listOf<Pair<String, (String) -> Throwable>>(
            "RuntimeException" to { msg -> FalloInyectado(msg) },
            "IOException" to { msg -> ComprobadaInyectada(msg) },
            "Error" to { msg -> ErrorInyectado(msg) },
        ).map { (tipo, crear) ->
            DynamicTest.dynamicTest("${m.etiqueta} + $tipo") {
                val u = preparado(m)
                var inyectada: Throwable? = null
                val vista = Vista()
                val clave = (txManager as JpaTransactionManager).entityManagerFactory!!
                SondaTransaccional.fallo = SondaTransaccional.Fallo(m.puerto, m.operacion, { crear("$tipo inyectada en ${m.etiqueta}").also { inyectada = it } }) {
                    vista.nombre = TransactionSynchronizationManager.getCurrentTransactionName()
                    vista.soloLectura = TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                    vista.aislamiento = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel()
                    vista.conTimeout = (TransactionSynchronizationManager.getResource(clave) as EntityManagerHolder).hasTimeout()
                }
                sinTransaccionEnCurso(m.etiqueta)

                val lanzada = runCatching { m.invocar(u) }.exceptionOrNull()
                val fin = SondaTransaccional.finalizaciones.map { it.estado }
                val esperado = if (tipo == "IOException") "COMMITTED" else "ROLLED_BACK"

                informe += Fila(
                    "G2-RC", "${m.etiqueta} + $tipo", "misma instancia propagada=${lanzada === inyectada}, fin=$fin, nombre=${vista.nombre}, " +
                        "readOnly=${vista.soloLectura}, aislamiento Spring=${vista.aislamiento}, timeout=${vista.conTimeout}",
                )

                assertNotNull(inyectada)
                assertTrue(lanzada === inyectada, "${m.etiqueta}: se propaga la MISMA instancia ($lanzada)")
                assertEquals(listOf(esperado), fin, "${m.etiqueta} + $tipo: desenlace")
                assertEquals(m.nombreTransaccion, vista.nombre)
                assertEquals(true, vista.soloLectura)
                assertNull(vista.aislamiento)
                assertEquals(false, vista.conTimeout)
            }
        }
    }

    // ------------------------------------------------------------------ P3: rollback-only al unirse

    @TestFactory
    fun `G2-P3 un fallo en un metodo unido deja la externa rollback-only aunque se capture`() = metodos.map { m ->
        DynamicTest.dynamicTest(m.etiqueta) {
            val u = preparado(m)
            SondaTransaccional.fallo = SondaTransaccional.Fallo(m.puerto, m.operacion, { FalloInyectado("fallo en ${m.etiqueta} unido") })
            sinTransaccionEnCurso(m.etiqueta)
            var capturada: Throwable? = null
            val alConfirmar = runCatching {
                plantilla(false, "externa-que-captura").execute { capturada = runCatching { m.invocar(u) }.exceptionOrNull() }
            }.exceptionOrNull()
            val fin = SondaTransaccional.finalizaciones.map { it.estado }

            informe += Fila("G2-P3", m.etiqueta, "capturada=${capturada?.javaClass?.simpleName}, al confirmar la externa=${alConfirmar?.javaClass?.simpleName}, fin=$fin")

            assertTrue(capturada is FalloInyectado)
            assertTrue(alConfirmar is UnexpectedRollbackException, "la externa no puede confirmar: $alConfirmar")
            assertEquals(listOf("ROLLED_BACK"), fin)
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
            val ruta = Path.of("build/caracterizacion/transacciones-consulta-periodo.md")
            Files.createDirectories(ruta.parent)
            val texto = buildString {
                appendLine("# Caracterización transaccional del grupo G2 (ResumenPeriodoService, GastoReferenciaService)")
                appendLine()
                appendLine("| Prueba | Caso | Observado |")
                appendLine("|---|---|---|")
                informe.sortedWith(compareBy({ it.prueba }, { it.caso })).forEach { appendLine("| ${it.prueba} | ${it.caso} | ${it.observado.replace("|", "/")} |") }
            }
            Files.writeString(ruta, texto)
        }
    }
}
