package com.finsana.api

import com.fasterxml.jackson.databind.ObjectMapper
import com.finsana.GanchosPruebas
import com.finsana.finanzas.domain.VersionModelo
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@Testcontainers(disabledWithoutDocker = true)
class AnalisisApiTest : ApiBase() {

    @Autowired lateinit var mapper: ObjectMapper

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

    private fun cuerpo(r: ResultActions): String = r.andReturn().response.contentAsString

    private fun idDe(r: ResultActions): Long = Regex(""""id":(\d+)""").find(cuerpo(r))!!.groupValues[1].toLong()

    private fun analizar(usuario: Long, mes: String = "2026-10") = POST("/api/v1/periodos/$mes/analisis", usuario)

    private fun filasAnalisis(usuario: Long): Int =
        jdbc.queryForObject("SELECT count(*) FROM analisis_financiero WHERE usuario_id = ?", Int::class.javaObjectType, usuario)!!

    // ------------------------------------------------------------------ crear

    @Test
    fun `calcular un analisis devuelve 201 con la fotografia completa`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)

        analizar(u)
            .andExpect(status().isCreated)
            .andExpect(header().string("Location", org.hamcrest.Matchers.matchesPattern(".*/api/v1/analisis/\\d+")))
            .andExpect(jsonPath("$.id").isNumber)
            .andExpect(jsonPath("$.periodo").value("2026-10"))
            .andExpect(jsonPath("$.versionModelo").value(VersionModelo.completa))
            .andExpect(jsonPath("$.huellaModelo").value(org.hamcrest.Matchers.matchesPattern("[0-9a-f]{64}")))
            // resultado
            .andExpect(jsonPath("$.resultado.salud.puntaje").isString)
            .andExpect(jsonPath("$.resultado.salud.puntajeOriginal").isString)
            .andExpect(jsonPath("$.resultado.salud.nivel").isString)
            .andExpect(jsonPath("$.resultado.riesgo.nivel").isString)
            // datos usados: consumo y pagos separados, cuotas aparte
            .andExpect(jsonPath("$.datos.flujo.gastosConsumo").value("1500.00"))
            .andExpect(jsonPath("$.datos.flujo.pagosDeudaReales").value("900.00"))
            .andExpect(jsonPath("$.datos.flujo.egresosTotales").value("2400.00"))
            .andExpect(jsonPath("$.datos.flujo.excedente").value("600.00"))
            .andExpect(jsonPath("$.datos.patrimonio.cuotasPrevistas").value("900.00"))
            .andExpect(jsonPath("$.datos.saldos.fechaSaldo").value("2026-10-31"))
            .andExpect(jsonPath("$.datos.saldos.procedencia").value("CONFIRMADO_USUARIO"))
            .andExpect(jsonPath("$.datos.referenciaGasto.metodo").value("PROMEDIO_TRES_MESES_CERRADOS"))
            .andExpect(jsonPath("$.datos.referenciaGasto.mesesUtilizados[0]").value("2026-07"))
            .andExpect(jsonPath("$.datos.referenciaGasto.gastoReferenciaMensual").value("2000.00"))
            // indicadores originales y entradas del FCL
            .andExpect(jsonPath("$.indicadores.tasaExcedente.variableFcl").value("tasa_ahorro"))
            .andExpect(jsonPath("$.indicadores.tasaExcedente.valorOriginal").value("20.00"))
            .andExpect(jsonPath("$.indicadores.tasaExcedente.recortado").value(false))
            .andExpect(jsonPath("$.indicadores.cargaDeuda.variableFcl").value("deuda_ingreso"))
            .andExpect(jsonPath("$.indicadores.cargaDeuda.valorOriginal").value("30.00"))
            .andExpect(jsonPath("$.indicadores.coberturaEmergencia.variableFcl").value("meses_emergencia"))
            .andExpect(jsonPath("$.indicadores.coberturaEmergencia.valorOriginal").value("3.60"))
            // explicación por indicadores SEPARADA de la traza real
            .andExpect(jsonPath("$.explicacion.porIndicadores.length()").value(3))
            .andExpect(jsonPath("$.explicacion.trazaInferencia.origen").value("jFuzzyLogic"))
            .andExpect(jsonPath("$.explicacion.trazaInferencia.reglas[0].grado").isString)
            .andExpect(jsonPath("$.explicacion.trazaInferencia.reglas[0].bloque").isString)
            .andExpect(jsonPath("$.explicacion.limitaciones.length()").value(7))
            .andExpect(jsonPath("$.recomendaciones").isArray)
    }

    @Test
    fun `el propietario sale de la identidad y un cuerpo con usuarioId no cambia nada`() {
        val a = crearUsuario()
        val b = crearUsuario()
        prepararPeriodoValido(a)

        POST("/api/v1/periodos/2026-10/analisis", a, """{"usuarioId":$b}""").andExpect(status().isCreated)

        assertEquals(1, filasAnalisis(a))
        assertEquals(0, filasAnalisis(b))
    }

    // ------------------------------------------------------------------ errores distinguibles

    @Test
    fun `periodo abierto es 409, datos insuficientes es 422 y fallo del motor es 500`() {
        val abierto = crearUsuario()
        prepararPeriodoValido(abierto, cerrar = false, declararSaldos = false)
        analizar(abierto)
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.codigo").value("ANALISIS_PERIODO_ABIERTO"))

        val insuficiente = crearUsuario()
        prepararPeriodoValido(insuficiente, declararSaldos = false)
        analizar(insuficiente)
            .andExpect(status().isUnprocessableEntity)
            .andExpect(jsonPath("$.codigo").value("DATOS_INSUFICIENTES"))
            .andExpect(jsonPath("$.detalles[0].campo").value("SALDOS_NO_DECLARADOS"))
            .andExpect(jsonPath("$.detalles[0].mensaje").isString)

        val fallo = crearUsuario()
        prepararPeriodoValido(fallo)
        GanchosPruebas.fallaMotor = true
        analizar(fallo)
            .andExpect(status().isInternalServerError)
            .andExpect(jsonPath("$.codigo").value("MOTOR_DIFUSO_FALLO"))
            .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Exception"))))
        assertEquals(0, filasAnalisis(fallo), "un fallo del motor no guarda nada")
        GanchosPruebas.reiniciar()
        analizar(fallo).andExpect(status().isCreated) // y el mismo periodo se puede analizar después
    }

    @Test
    fun `cada causa de datos insuficientes trae su motivo`() {
        val ingresosCero = crearUsuario()
        prepararPeriodoValido(ingresosCero, ingresos = "0.00")
        analizar(ingresosCero).andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.detalles[0].campo").value("INGRESOS_NETOS_CERO"))

        val sinReferencia = crearUsuario()
        prepararPeriodoValido(sinReferencia, historial = false, estimado = null)
        analizar(sinReferencia).andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.detalles[0].campo").value("SIN_REFERENCIA_DE_GASTO"))

        val reconfirmar = crearUsuario()
        prepararPeriodoValido(reconfirmar)
        POST("/api/v1/periodos/2026-10/reabrir", reconfirmar)
        POST("/api/v1/periodos/2026-10/cerrar", reconfirmar)
        analizar(reconfirmar).andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.detalles[0].campo").value("SALDOS_REQUIEREN_RECONFIRMACION"))
    }

    @Test
    fun `sin identidad es 401 y un mes mal escrito es 400`() {
        val u = crearUsuario()

        POST("/api/v1/periodos/2026-10/analisis", usuario = null).andExpect(status().isUnauthorized)
        GET("/api/v1/periodos/2026-10/analisis", usuario = null).andExpect(status().isUnauthorized)
        GET("/api/v1/analisis/1", usuario = null).andExpect(status().isUnauthorized)
        analizar(u, "2026-13").andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"))
    }

    // ------------------------------------------------------------------ consulta y lista

    @Test
    fun `se consulta un analisis por id y es igual a lo devuelto al crearlo`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val creado = analizar(u).andExpect(status().isCreated)
        val id = idDe(creado)

        assertEquals(cuerpo(creado), cuerpo(GET("/api/v1/analisis/$id", u).andExpect(status().isOk)))
    }

    @Test
    fun `la lista del periodo es paginada y tiene orden estable, del mas reciente al mas antiguo`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val ids = mutableListOf<Long>()
        repeat(3) { ids += idDe(analizar(u).andExpect(status().isCreated)) } // mismo instante: desempata el id
        fijarReloj("2026-11-03T20:00:00Z") // una hora después
        repeat(2) { ids += idDe(analizar(u).andExpect(status().isCreated)) }

        val vistos = (0..2).flatMap { pagina ->
            val json = cuerpo(GET("/api/v1/periodos/2026-10/analisis?pagina=$pagina&tamano=2", u).andExpect(status().isOk))
            Regex("""\{"id":(\d+),"periodo":""").findAll(json).map { it.groupValues[1].toLong() }.toList()
        }

        // Más recientes primero; dentro del mismo instante, id descendente.
        assertEquals(listOf(ids[4], ids[3], ids[2], ids[1], ids[0]), vistos)
        GET("/api/v1/periodos/2026-10/analisis?tamano=2", u)
            .andExpect(jsonPath("$.total").value(5))
            .andExpect(jsonPath("$.totalPaginas").value(3))
            .andExpect(jsonPath("$.elementos.length()").value(2))
            .andExpect(jsonPath("$.elementos[0].resultado.salud.nivel").isString)
            .andExpect(jsonPath("$.elementos[0].hayAlertas").isBoolean)
            .andExpect(jsonPath("$.elementos[0].recomendaciones").doesNotExist()) // el resumen no trae el detalle
        GET("/api/v1/periodos/2026-10/analisis?tamano=0", u).andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"))
        GET("/api/v1/periodos/2026-09/analisis", u).andExpect(jsonPath("$.total").value(0))
    }

    // ------------------------------------------------------------------ inmutabilidad

    @Test
    fun `no existe ningun endpoint para modificar o borrar un analisis ni sus recomendaciones`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val id = idDe(analizar(u))

        listOf("PUT", "PATCH", "DELETE", "POST").forEach { metodo ->
            val r = when (metodo) {
                "PUT" -> PUT("/api/v1/analisis/$id", u, "{}")
                "PATCH" -> PATCH("/api/v1/analisis/$id", u, "{}")
                "POST" -> POST("/api/v1/analisis/$id", u, "{}")
                else -> DELETE("/api/v1/analisis/$id", u)
            }
            r.andExpect(status().isMethodNotAllowed).andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"))
        }
        PUT("/api/v1/periodos/2026-10/analisis", u, "{}").andExpect(status().isMethodNotAllowed)
        DELETE("/api/v1/periodos/2026-10/analisis", u).andExpect(status().isMethodNotAllowed)
        // Las recomendaciones solo existen dentro del análisis: no tienen ruta propia.
        GET("/api/v1/analisis/$id/recomendaciones", u).andExpect(status().isNotFound).andExpect(jsonPath("$.codigo").value("RUTA_NO_ENCONTRADA"))
        PUT("/api/v1/analisis/$id/recomendaciones/1", u, "{}").andExpect(status().isNotFound)
    }

    @Test
    fun `un analisis consultado por la API no cambia al editar datos, reabrir y recalcular`() {
        val u = crearUsuario()
        val deuda = prepararPeriodoValido(u)
        val id = idDe(analizar(u))
        val antes = cuerpo(GET("/api/v1/analisis/$id", u))

        jdbc.update("UPDATE activo SET valor = 1 WHERE usuario_id = ?", u)
        jdbc.update("UPDATE deuda SET saldo_actual = 999999 WHERE id = ?", deuda)
        POST("/api/v1/periodos/2026-10/reabrir", u).andExpect(status().isOk)
        POST("/api/v1/movimientos", u, movimientoJson(fecha = "2026-10-20", monto = "800.00", categoria = "SALUD")).andExpect(status().isCreated)
        POST("/api/v1/periodos/2026-10/cerrar", u).andExpect(status().isOk)
        PUT(
            "/api/v1/periodos/2026-10/saldos", u,
            """{"fechaSaldo":"2026-10-31","procedencia":"DECLARADO_USUARIO","activosTotales":"100.00","activosLiquidos":"100.00",""" +
                """"inversiones":"0.00","reservaEmergencia":"0.00","saldoDeudas":"0.00","pasivosRegistrados":"0.00","cuotasPrevistas":"900.00"}""",
        ).andExpect(status().isOk)
        val segundo = idDe(analizar(u).andExpect(status().isCreated))

        assertNotEquals(id, segundo)
        assertEquals(antes, cuerpo(GET("/api/v1/analisis/$id", u)), "el primer análisis debe seguir exactamente igual")
        assertNotEquals(antes, cuerpo(GET("/api/v1/analisis/$segundo", u)))
    }

    // ------------------------------------------------------------------ aislamiento

    @Test
    fun `el analisis de otro usuario es 404 identico al de uno inexistente`() {
        val a = crearUsuario()
        val b = crearUsuario()
        prepararPeriodoValido(a)
        val delA = idDe(analizar(a))

        val esperado = cuerpo(GET("/api/v1/analisis/${delA + 100_000}", b).andExpect(status().isNotFound))
        assertEquals(esperado, cuerpo(GET("/api/v1/analisis/$delA", b).andExpect(status().isNotFound)))
        GET("/api/v1/periodos/2026-10/analisis", b).andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.elementos.length()").value(0))
        // B no puede analizar el periodo de A (el suyo no está cerrado) y el análisis de A sigue ahí.
        analizar(b).andExpect(status().isConflict)
        GET("/api/v1/analisis/$delA", a).andExpect(status().isOk)
    }

    // ------------------------------------------------------------------ contenido de la explicación y recomendaciones

    @Test
    fun `una alerta de excedente negativo aparece primera y marca hayAlertas`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, ingresos = "1000.00", consumoEsencial = "900.00", consumoOtro = "300.00", pagos = "1600.00", cuotas = "3000.00")

        analizar(u)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.hayAlertas").value(true))
            .andExpect(jsonPath("$.recomendaciones[0].codigo").value("EXCEDENTE_NEGATIVO"))
            .andExpect(jsonPath("$.recomendaciones[0].tipo").value("ALERTA"))
            .andExpect(jsonPath("$.recomendaciones[0].prioridad").value(1))
            .andExpect(jsonPath("$.recomendaciones[0].evidencia.excedente").value("-1800.00"))
            // valores originales y recortados
            .andExpect(jsonPath("$.indicadores.tasaExcedente.valorOriginal").value("-180.00"))
            .andExpect(jsonPath("$.indicadores.tasaExcedente.valorEvaluado").value("0.00"))
            .andExpect(jsonPath("$.indicadores.tasaExcedente.recortado").value(true))
            .andExpect(jsonPath("$.indicadores.cargaDeuda.valorOriginal").value("300.00"))
            .andExpect(jsonPath("$.indicadores.cargaDeuda.valorEvaluado").value("100.00"))
            .andExpect(jsonPath("$.indicadores.cargaDeuda.recortado").value(true))
            .andExpect(jsonPath("$.explicacion.porIndicadores[0].recortado").value(true))
    }

    @Test
    fun `reserva cero devuelve cobertura cero y la recomendacion correspondiente`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, reserva = "0.00")

        analizar(u)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.indicadores.coberturaEmergencia.valorOriginal").value("0.00"))
            .andExpect(jsonPath("$.recomendaciones[?(@.codigo=='COBERTURA_INSUFICIENTE')].titulo").value("No hay una reserva de emergencia identificada"))
    }

    @Test
    fun `un indicador complementario no calculable viaja como nulo con su motivo`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, declararSaldos = false)
        PUT(
            "/api/v1/periodos/2026-10/saldos", u,
            """{"fechaSaldo":"2026-10-31","procedencia":"DECLARADO_USUARIO","activosTotales":"0.00","activosLiquidos":"0.00",""" +
                """"inversiones":"0.00","reservaEmergencia":"0.00","saldoDeudas":"0.00","pasivosRegistrados":"0.00","cuotasPrevistas":"900.00"}""",
        ).andExpect(status().isOk)

        analizar(u)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.indicadores.deudaActivos.valor").isEmpty)
            .andExpect(jsonPath("$.indicadores.deudaActivos.motivo").value("ACTIVOS_TOTALES_CERO"))
    }

    // ------------------------------------------------------------------ ejemplo real para la documentación

    @Test
    fun `imprime una respuesta completa real para la documentacion`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)
        val json = cuerpo(analizar(u).andExpect(status().isCreated))
        val bonito = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(json))

        println("EJEMPLO-API-INICIO")
        println(bonito)
        println("EJEMPLO-API-FIN")
        assertTrue(bonito.contains("\"trazaInferencia\""))
    }
}
