package com.finsana.finanzas.domain

import com.finsana.GanchosPruebas
import com.finsana.IntegracionBase
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.finanzas.infrastructure.AnalisisEntity
import com.finsana.finanzas.infrastructure.RecomendacionEntity
import com.finsana.finanzas.infrastructure.RecomendacionJpaRepository
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.DatosInsuficientesException
import com.finsana.shared.domain.RecursoNoEncontradoException
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Análisis de extremo a extremo con los servicios reales, jFuzzyLogic real y PostgreSQL de Testcontainers.
 * No se fijan puntajes esperados: se comprueban los indicadores (aritmética exacta) y las propiedades del resultado.
 */
@Testcontainers(disabledWithoutDocker = true)
class AnalisisServicioIntegrationTest : IntegracionBase() {

    @Autowired lateinit var analisis: AnalisisService
    @Autowired lateinit var motor: MotorDifusoService
    @Autowired lateinit var recomendacionesJpa: RecomendacionJpaRepository
    @Autowired lateinit var entityManager: EntityManager
    @Autowired lateinit var txManager: PlatformTransactionManager

    private val julio = YearMonth.of(2026, 7)
    private val agosto = YearMonth.of(2026, 8)
    private val septiembre = YearMonth.of(2026, 9)
    private val octubre = YearMonth.of(2026, 10)

    @BeforeEach
    fun prepararEntorno() {
        fijarReloj()
        GanchosPruebas.reiniciar()
    }

    @AfterEach
    fun limpiarEntorno() {
        fijarReloj()
        GanchosPruebas.reiniciar()
    }

    private fun bd(v: String) = BigDecimal(v)

    private fun filasAnalisis(usuario: Long): Int =
        jdbc.queryForObject("SELECT count(*) FROM analisis_financiero WHERE usuario_id = ?", Int::class.javaObjectType, usuario)!!

    private fun filaAnalisis(id: Long): String =
        jdbc.queryForObject("SELECT row_to_json(t)::text FROM analisis_financiero t WHERE id = ?", String::class.java, id)!!

    private fun filasRecomendaciones(id: Long): String =
        jdbc.queryForObject("SELECT coalesce(json_agg(r ORDER BY prioridad)::text, '[]') FROM recomendacion r WHERE analisis_id = ?", String::class.java, id)!!

    // ------------------------------------------------------------------ análisis completo

    @Test
    fun `analisis completo de un periodo valido`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)

        val a = analisis.calcular(u, octubre)
        val c = a.contenido

        // Aritmética exacta de los indicadores originales.
        assertEquals(bd("20.00"), c.indicadores.tasaExcedente)
        assertEquals(bd("30.00"), c.indicadores.cargaDeuda)
        assertEquals(bd("3.60"), c.indicadores.coberturaEmergencia)
        // Flujo: consumo y pagos reales por separado.
        assertEquals(0, bd("3000").compareTo(c.flujo.ingresosNetos))
        assertEquals(0, bd("1500").compareTo(c.flujo.gastosConsumo))
        assertEquals(0, bd("900").compareTo(c.flujo.pagosDeudaReales))
        assertEquals(0, bd("2400").compareTo(c.flujo.egresosTotales))
        assertEquals(0, bd("600").compareTo(c.flujo.excedente))
        // Referencia de gasto: promedio de los 3 meses anteriores + cuotas previstas (componentes separados).
        assertEquals(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, c.referencia.metodo)
        assertEquals(listOf(julio, agosto, septiembre), c.referencia.mesesUtilizados)
        assertEquals(bd("1100.00"), c.referencia.gastoEsencialMensual)
        assertEquals(bd("900.00"), c.referencia.cuotasPrevistas)
        assertEquals(bd("2000.00"), c.referencia.gastoReferenciaMensual)
        // Origen de los saldos.
        assertEquals(octubre.atEndOfMonth(), c.saldos.fechaSaldo)
        assertEquals(ProcedenciaSaldos.CONFIRMADO_USUARIO, c.saldos.procedencia)
        assertNotNull(c.periodoCerradoEn)
        // Versión completa y huella del FCL.
        assertEquals(VersionModelo.completa, c.versionModelo)
        assertEquals(motor.huellaModelo, c.huellaModelo)
        // Resultado del motor real: propiedades, no valores esperados.
        assertTrue(c.salud.puntaje in BigDecimal.ZERO..BigDecimal(100) && c.riesgo.puntaje in BigDecimal.ZERO..BigDecimal(100))
        assertEquals(Niveles.salud(c.salud.puntaje), c.salud.nivel)
        assertEquals(Niveles.riesgo(c.riesgo.puntaje), c.riesgo.nivel)
        assertEquals(ParametrosModelo.puntajeMostrado(c.salud.puntajeOriginal.toDouble()), c.salud.puntaje)
        assertTrue(c.traza!!.isNotEmpty() && c.traza!!.all { it.grado > 0.0 })
        println("ANALISIS-REAL salud=${c.salud} riesgo=${c.riesgo} traza=${c.traza}")

        // Se guardó y se recupera igual por id.
        val leido = analisis.obtener(u, a.id).contenido
        assertEquals(c.indicadores.tasaExcedente, leido.indicadores.tasaExcedente)
        assertEquals(c.salud.puntaje, leido.salud.puntaje)
        assertEquals(c.traza, leido.traza)
        assertEquals(c.referencia.mesesUtilizados, leido.referencia.mesesUtilizados)
        assertEquals(c.recomendaciones.map { it.codigo }, leido.recomendaciones.map { it.codigo })
    }

    @Test
    fun `las recomendaciones guardadas son las del generador, con sus datos`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)

        val a = analisis.calcular(u, octubre).contenido
        val codigos = a.recomendaciones.map { it.codigo }

        // Sin alertas ni acciones y con patrimonio positivo, 'mantener el plan' depende del nivel del puntaje.
        assertTrue(codigos.none { it == CodigoRecomendacion.EXCEDENTE_NEGATIVO || it == CodigoRecomendacion.CARGA_DEUDA_ELEVADA || it == CodigoRecomendacion.COBERTURA_INSUFICIENTE })
        assertEquals(
            a.salud.nivel >= NivelSalud.MEDIA && a.riesgo.nivel != NivelRiesgo.ALTO,
            CodigoRecomendacion.MANTENER_PLAN in codigos,
        )
        a.recomendaciones.forEach { assertTrue(it.evidencia.isNotEmpty() && "condicion" in it.evidencia) }
    }

    // ------------------------------------------------------------------ precondiciones

    @Test
    fun `un periodo abierto no se analiza y no crea nada`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, cerrar = false, declararSaldos = false)

        val error = assertThrows<ConflictoException> { analisis.calcular(u, octubre) }

        assertEquals("ANALISIS_PERIODO_ABIERTO", error.codigo)
        assertEquals(0, filasAnalisis(u))
    }

    @Test
    fun `el mes en curso y un mes futuro no se analizan`() {
        val u = crearUsuario()

        assertThrows<ConflictoException> { analisis.calcular(u, YearMonth.of(2026, 11)) }
        assertThrows<ConflictoException> { analisis.calcular(u, YearMonth.of(2027, 5)) }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM registro_mensual WHERE usuario_id = ?", Int::class.javaObjectType, u))
    }

    @Test
    fun `saldos faltantes, pendientes de reconfirmar o de otra fecha son datos insuficientes`() {
        val faltantes = crearUsuario()
        prepararPeriodoValido(faltantes, declararSaldos = false)
        assertEquals(listOf("SALDOS_NO_DECLARADOS"), assertThrows<DatosInsuficientesException> { analisis.calcular(faltantes, octubre) }.motivos.map { it.codigo })

        val reconfirmar = crearUsuario()
        prepararPeriodoValido(reconfirmar)
        periodoServiceBase.reabrir(reconfirmar, octubre)
        periodoServiceBase.cerrar(reconfirmar, octubre)
        assertEquals(listOf("SALDOS_REQUIEREN_RECONFIRMACION"), assertThrows<DatosInsuficientesException> { analisis.calcular(reconfirmar, octubre) }.motivos.map { it.codigo })

        val otraFecha = crearUsuario()
        prepararPeriodoValido(otraFecha, fechaSaldo = java.time.LocalDate.of(2026, 11, 2))
        assertEquals(listOf("SALDOS_NO_SON_DEL_CIERRE_DEL_MES"), assertThrows<DatosInsuficientesException> { analisis.calcular(otraFecha, octubre) }.motivos.map { it.codigo })

        listOf(faltantes, reconfirmar, otraFecha).forEach { assertEquals(0, filasAnalisis(it), "no se guardó nada") }
    }

    @Test
    fun `ingresos cero deja sin calcular tasa y carga y no se evalua`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, ingresos = "0.00")

        val error = assertThrows<DatosInsuficientesException> { analisis.calcular(u, octubre) }

        assertEquals(listOf("INGRESOS_NETOS_CERO"), error.motivos.map { it.codigo })
        assertEquals(0, filasAnalisis(u))
    }

    @Test
    fun `sin tres meses cerrados ni estimado no hay referencia de gasto`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, historial = false, estimado = null)

        val error = assertThrows<DatosInsuficientesException> { analisis.calcular(u, octubre) }

        assertEquals(listOf("SIN_REFERENCIA_DE_GASTO"), error.motivos.map { it.codigo })
        assertEquals(0, filasAnalisis(u))
    }

    @Test
    fun `con estimado del usuario se analiza y se avisa que la referencia es estimada`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, historial = false, estimado = "1500.00")

        val c = analisis.calcular(u, octubre).contenido

        assertEquals(MetodoGastoReferencia.ESTIMADO_USUARIO, c.referencia.metodo)
        assertTrue(c.referencia.mesesUtilizados.isEmpty())
        assertEquals(bd("1500.00"), c.referencia.gastoEsencialMensual)
        assertEquals(bd("2400.00"), c.referencia.gastoReferenciaMensual)
        assertEquals(bd("3.00"), c.indicadores.coberturaEmergencia) // 7200 / 2400
        assertTrue(CodigoRecomendacion.REFERENCIA_ESTIMADA in c.recomendaciones.map { it.codigo })
    }

    // ------------------------------------------------------------------ casos límite válidos

    @Test
    fun `reserva cero con referencia positiva es una cobertura valida de cero`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, reserva = "0.00")

        val c = analisis.calcular(u, octubre).contenido

        assertEquals(bd("0.00"), c.indicadores.coberturaEmergencia)
        assertEquals(0.0, c.entradasEvaluadas.coberturaEmergencia)
        val alerta = c.recomendaciones.first { it.codigo == CodigoRecomendacion.COBERTURA_INSUFICIENTE }
        assertTrue("No hay una reserva" in alerta.titulo)
        assertTrue(c.traza!!.isNotEmpty())
    }

    @Test
    fun `excedente negativo y ratios fuera del universo se guardan originales y recortados`() {
        val u = crearUsuario()
        // ingresos 1000; consumo 900 + 300; pagos 1600 -> egresos 2800, excedente -1800 -> tasa -180 %; cuotas 3000 -> carga 300 %.
        prepararPeriodoValido(u, ingresos = "1000.00", consumoEsencial = "900.00", consumoOtro = "300.00", pagos = "1600.00", cuotas = "3000.00")

        val c = analisis.calcular(u, octubre).contenido

        assertEquals(bd("-180.00"), c.indicadores.tasaExcedente)
        assertEquals(bd("300.00"), c.indicadores.cargaDeuda)
        assertEquals(0.0, c.entradasEvaluadas.tasaExcedente)
        assertEquals(100.0, c.entradasEvaluadas.cargaDeuda)
        // Las alertas salen de los indicadores originales.
        assertEquals(CodigoRecomendacion.EXCEDENTE_NEGATIVO, c.recomendaciones.first().codigo)
        assertEquals(TipoRecomendacion.ALERTA, c.recomendaciones.first().tipo)
        assertTrue(CodigoRecomendacion.CARGA_DEUDA_ELEVADA in c.recomendaciones.map { it.codigo })
        assertTrue(CodigoRecomendacion.MANTENER_PLAN !in c.recomendaciones.map { it.codigo })
    }

    @Test
    fun `un indicador complementario no calculable no impide el analisis`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, declararSaldos = false)
        periodoServiceBase.declararSaldos(
            u, octubre,
            DeclaracionSaldos(
                octubre.atEndOfMonth(), ProcedenciaSaldos.DECLARADO_USUARIO,
                PosicionPatrimonial(bd("0"), bd("0"), bd("0"), bd("0"), bd("0"), bd("0"), bd("900")), null,
            ),
        )

        val c = analisis.calcular(u, octubre).contenido

        assertNull(c.indicadores.deudaActivos)
        assertEquals(MotivoNoCalculo.ACTIVOS_TOTALES_CERO, c.indicadores.deudaActivosMotivo)
        assertEquals(bd("0.00"), c.indicadores.coberturaEmergencia)
        assertEquals(1, filasAnalisis(u))
    }

    // ------------------------------------------------------------------ snapshot inmutable

    @Test
    fun `un analisis no cambia al editar datos, reabrir el periodo ni volver a analizar`() {
        val u = crearUsuario()
        val deuda = prepararPeriodoValido(u)
        val primero = analisis.calcular(u, octubre)
        val filaAntes = filaAnalisis(primero.id)
        val recsAntes = filasRecomendaciones(primero.id)

        // Se modifican datos vivos, se reabre, se edita un movimiento, se vuelve a cerrar y a declarar otros saldos.
        jdbc.update("UPDATE activo SET valor = 1 WHERE usuario_id = ?", u)
        jdbc.update("UPDATE deuda SET saldo_actual = 999999, pago_mensual = 1 WHERE id = ?", deuda)
        periodoServiceBase.reabrir(u, octubre)
        val primerMovimiento = movimientoServiceBase.listar(u, FiltroMovimientos(octubre, TipoMovimiento.GASTO, CategoriaMovimiento.VIVIENDA)).elementos.first()
        movimientoServiceBase.actualizar(u, primerMovimiento.id, primerMovimiento.datos.copy(monto = bd("100.00")))
        periodoServiceBase.cerrar(u, octubre)
        declararSaldosDe(u, octubre, reserva = "100.00", cuotas = "1.00", saldoDeudas = "999999.00", estimado = null, fecha = octubre.atEndOfMonth())

        val segundo = analisis.calcular(u, octubre)

        assertTrue(segundo.id != primero.id)
        // El primero quedó EXACTAMENTE igual, fila a fila, y también sus recomendaciones.
        assertEquals(filaAntes, filaAnalisis(primero.id))
        assertEquals(recsAntes, filasRecomendaciones(primero.id))
        // El segundo refleja los datos nuevos.
        assertTrue(segundo.contenido.indicadores.coberturaEmergencia < primero.contenido.indicadores.coberturaEmergencia)
        assertEquals(bd("1.00"), segundo.contenido.referencia.cuotasPrevistas)
        // Ambos son consultables, ordenados del más reciente al más antiguo con desempate estable por id.
        assertEquals(listOf(segundo.id, primero.id), analisis.listar(u, octubre).elementos.map { it.id })
        assertEquals(2, filasAnalisis(u))
    }

    @Test
    fun `cada calculo crea una evaluacion nueva con su propio id`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)

        val ids = (1..3).map { analisis.calcular(u, octubre).id }

        assertEquals(3, ids.toSet().size)
        assertEquals(ids.reversed(), analisis.listar(u, octubre).elementos.map { it.id })
    }

    // ------------------------------------------------------------------ aislamiento

    @Test
    fun `un usuario no ve ni lista los analisis ni las recomendaciones de otro`() {
        val a = crearUsuario()
        val b = crearUsuario()
        prepararPeriodoValido(a)
        val delA = analisis.calcular(a, octubre)

        assertThrows<RecursoNoEncontradoException> { analisis.obtener(b, delA.id) }
        assertThrows<RecursoNoEncontradoException> { analisis.obtener(b, delA.id + 100_000) } // inexistente: mismo error
        assertEquals(0L, analisis.listar(b, octubre).total)
        // Propiedad indirecta de recomendacion: solo se alcanza a través del análisis del propietario.
        assertTrue(recomendacionesJpa.deAnalisisDelUsuario(b, listOf(delA.id)).isEmpty())
        assertEquals(delA.contenido.recomendaciones.size, recomendacionesJpa.deAnalisisDelUsuario(a, listOf(delA.id)).size)
        // B no puede analizar el periodo de A (el suyo está vacío) y A no se ve afectado.
        assertThrows<ConflictoException> { analisis.calcular(b, octubre) }
        assertEquals(1, filasAnalisis(a))
    }

    // ------------------------------------------------------------------ inmutabilidad del agregado completo

    @Test
    fun `ni el analisis ni sus recomendaciones se pueden modificar a traves del ORM`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, ingresos = "1000.00", consumoEsencial = "900.00", pagos = "1600.00") // genera varias recomendaciones
        val a = analisis.calcular(u, octubre)
        assertTrue(a.contenido.recomendaciones.size >= 2)
        val filaAntes = filaAnalisis(a.id)
        val recsAntes = filasRecomendaciones(a.id)

        TransactionTemplate(txManager).execute {
            val entidad = entityManager.find(AnalisisEntity::class.java, a.id)
            entidad.saludPuntaje = BigDecimal("99.99")
            entidad.saludNivel = NivelSalud.EXCELENTE
            entidad.versionModelo = "manipulada"
            entidad.excedente = BigDecimal("123456.00")
            recomendacionesJpa.deAnalisisDelUsuario(u, listOf(a.id)).forEach { r ->
                r.titulo = "manipulado"
                r.prioridad = (r.prioridad + 10).toShort()
                r.evidencia = mapOf("manipulada" to "si")
            }
            entityManager.flush()
        }

        assertEquals(filaAntes, filaAnalisis(a.id))
        assertEquals(recsAntes, filasRecomendaciones(a.id))
        // Ambas entidades del agregado están marcadas como inmutables.
        listOf(AnalisisEntity::class.java, RecomendacionEntity::class.java).forEach {
            assertNotNull(it.getAnnotation(org.hibernate.annotations.Immutable::class.java), "${it.simpleName} debe ser @Immutable")
        }
    }

    // ------------------------------------------------------------------ atomicidad y fallos

    @Test
    fun `si falla la persistencia de las recomendaciones se revierte tambien el analisis`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        // Dos recomendaciones con el mismo código: la segunda viola la unicidad DESPUÉS de insertar el análisis.
        GanchosPruebas.generador = { _ ->
            val r = Recomendacion(CodigoRecomendacion.MANTENER_PLAN, 1, TipoRecomendacion.INFORMATIVA, CategoriaRecomendacion.MANTENER_PLAN, "t", "e", mapOf("condicion" to "x"))
            listOf(r, r.copy(prioridad = 2))
        }

        assertThrows<Exception> { analisis.calcular(u, octubre) }

        assertEquals(0, filasAnalisis(u), "no debe quedar el análisis sin sus recomendaciones")
        assertEquals(
            0,
            jdbc.queryForObject(
                "SELECT count(*) FROM recomendacion r JOIN analisis_financiero a ON a.id = r.analisis_id WHERE a.usuario_id = ?",
                Int::class.javaObjectType, u,
            ),
        )
        // Con el generador normal, el mismo periodo se analiza sin problema.
        GanchosPruebas.reiniciar()
        analisis.calcular(u, octubre)
        assertEquals(1, filasAnalisis(u))
    }

    @Test
    fun `un fallo tecnico del motor no guarda nada y es distinto de datos insuficientes`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        GanchosPruebas.fallaMotor = true

        assertThrows<MotorDifusoException> { analisis.calcular(u, octubre) }

        assertEquals(0, filasAnalisis(u))
    }
}
