package com.finsana.api

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertEquals

@Testcontainers(disabledWithoutDocker = true)
class PeriodosApiTest : ApiBase() {

    @BeforeEach
    fun relojPorDefecto() = fijarReloj() // 2026-11-03 12:00 en Mazatlán

    private fun saldosJson(
        fechaSaldo: String = "2026-10-31",
        procedencia: String = "CONFIRMADO_USUARIO",
        totales: String = "12200.00",
        liquidos: String = "7200.00",
        inversiones: String = "5000.00",
        reserva: String = "7200.00",
        estimado: String? = "1500.00",
        extra: String = "",
    ) = """{"fechaSaldo":"$fechaSaldo","procedencia":"$procedencia","activosTotales":"$totales","activosLiquidos":"$liquidos",""" +
        """"inversiones":"$inversiones","reservaEmergencia":"$reserva","saldoDeudas":"20000.00","pasivosRegistrados":"0.00",""" +
        """"cuotasPrevistas":"900.00"${estimado?.let { ""","gastoEsencialEstimado":"$it"""" } ?: ""}$extra}"""

    /** Saldos guardados de un usuario (la base de pruebas es compartida entre clases). */
    private fun saldosDe(usuario: Long): Int = jdbc.queryForObject(
        "SELECT count(*) FROM saldo_periodo s JOIN registro_mensual r ON r.id = s.registro_id WHERE r.usuario_id = ?",
        Int::class.javaObjectType, usuario,
    )!!

    private fun capturarOctubre(a: Long) {
        val deuda = crearDeuda(a, "20000", "900")
        crearMovimiento(a, movimientoJson(tipo = "INGRESO", fecha = "2026-10-05", monto = "3000.00", categoria = "SALARIO"))
        crearMovimiento(a, movimientoJson(fecha = "2026-10-06", monto = "800.00", categoria = "VIVIENDA"))
        crearMovimiento(a, movimientoJson(fecha = "2026-10-10", monto = "700.00", categoria = "ENTRETENIMIENTO"))
        crearMovimiento(a, movimientoJson(tipo = "PAGO_DEUDA", fecha = "2026-10-15", monto = "900.00", categoria = null, deudaId = deuda))
    }

    // --- Consulta y resumen

    @Test
    fun `un periodo sin datos esta abierto y no tiene datos suficientes`() {
        val a = crearUsuario()

        GET("/api/v1/periodos/2026-10", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.mes").value("2026-10"))
            .andExpect(jsonPath("$.estado").value("ABIERTO"))
            .andExpect(jsonPath("$.cerradoEn").doesNotExist())
            .andExpect(jsonPath("$.saldos").doesNotExist())
            .andExpect(jsonPath("$.suficiencia.suficiente").value(false))
            .andExpect(jsonPath("$.suficiencia.motivos[0].codigo").value("PERIODO_NO_CERRADO"))
            .andExpect(jsonPath("$.suficiencia.motivos[1].codigo").value("SALDOS_NO_DECLARADOS"))
    }

    @Test
    fun `el resumen del periodo calcula egresos, excedente y tasa desde los movimientos`() {
        val a = crearUsuario()
        capturarOctubre(a)

        GET("/api/v1/periodos/2026-10/resumen", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.ingresosNetos").value("3000.00"))
            .andExpect(jsonPath("$.gastosConsumo").value("1500.00"))
            .andExpect(jsonPath("$.pagosDeudaReales").value("900.00"))
            .andExpect(jsonPath("$.egresosTotales").value("2400.00"))
            .andExpect(jsonPath("$.excedente").value("600.00"))
            .andExpect(jsonPath("$.tasaExcedente.valor").value("20.00"))
            .andExpect(jsonPath("$.cantidadMovimientos").value(4))
            .andExpect(jsonPath("$.estado").value("ABIERTO"))
            .andExpect(jsonPath("$.parcial").value(true))
            .andExpect(jsonPath("$.porCategoria[?(@.categoria=='VIVIENDA')].esencial").value(true))
            .andExpect(jsonPath("$.porCategoria[?(@.categoria=='ENTRETENIMIENTO')].esencial").value(false))
            .andExpect(jsonPath("$.porCategoria[?(@.categoria=='SALARIO')].total").value("3000.00"))
    }

    @Test
    fun `sin ingresos la tasa de excedente es null con su motivo`() {
        val a = crearUsuario()
        crearMovimiento(a, movimientoJson(fecha = "2026-10-06", monto = "100.00"))

        GET("/api/v1/periodos/2026-10/resumen", a)
            .andExpect(jsonPath("$.tasaExcedente.valor").isEmpty)
            .andExpect(jsonPath("$.tasaExcedente.motivo").value("INGRESOS_NETOS_CERO"))
            .andExpect(jsonPath("$.tasaExcedente.mensaje").isString)
            .andExpect(jsonPath("$.excedente").value("-100.00"))
    }

    // --- Cierre y reapertura

    @Test
    fun `solo se cierran meses terminados y el cierre es explicito y reversible`() {
        val a = crearUsuario()
        capturarOctubre(a)

        POST("/api/v1/periodos/2026-11/cerrar", a)
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_NO_TERMINADO"))

        POST("/api/v1/periodos/2026-10/cerrar", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.estado").value("CERRADO"))
            .andExpect(jsonPath("$.cerradoEn").isString)
        GET("/api/v1/periodos/2026-10/resumen", a).andExpect(jsonPath("$.parcial").value(false))
        POST("/api/v1/periodos/2026-10/cerrar", a)
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_YA_CERRADO"))

        POST("/api/v1/periodos/2026-10/reabrir", a)
            .andExpect(status().isOk).andExpect(jsonPath("$.estado").value("ABIERTO")).andExpect(jsonPath("$.cerradoEn").doesNotExist())
        POST("/api/v1/periodos/2026-10/reabrir", a)
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_NO_CERRADO"))
    }

    @Test
    fun `un mes mal escrito es PARAMETRO_INVALIDO`() {
        val a = crearUsuario()

        listOf("2026-13", "octubre", "2026-1").forEach { mes ->
            GET("/api/v1/periodos/$mes", a)
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"))
        }
    }

    // --- Saldos: ayuda, declaración y reconfirmación

    @Test
    fun `los saldos sugeridos son los actuales y no se guardan`() {
        val a = crearUsuario()
        crearActivo(a, "LIQUIDO", "7200", reserva = true)
        crearActivo(a, "INVERSION", "5000")
        crearDeuda(a, "20000", "900")

        GET("/api/v1/periodos/2026-10/saldos/sugeridos", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.origen").value("ACTUAL"))
            .andExpect(jsonPath("$.fechaConsulta").value("2026-11-03"))
            .andExpect(jsonPath("$.posicion.activosTotales").value("12200.00"))
            .andExpect(jsonPath("$.posicion.reservaEmergencia").value("7200.00"))
            .andExpect(jsonPath("$.posicion.cuotasPrevistas").value("900.00"))
            .andExpect(jsonPath("$.posicion.patrimonio").value("-7800.00"))

        // Ofrecerlos no los convierte en históricos de ningún periodo.
        GET("/api/v1/periodos/2026-10", a).andExpect(jsonPath("$.saldos").doesNotExist())
        assertEquals(0, saldosDe(a))
    }

    @Test
    fun `declarar saldos al cierre del mes habilita el analisis definitivo`() {
        val a = crearUsuario()
        capturarOctubre(a)
        POST("/api/v1/periodos/2026-10/cerrar", a).andExpect(status().isOk)

        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson())
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.fechaSaldo").value("2026-10-31"))
            .andExpect(jsonPath("$.procedencia").value("CONFIRMADO_USUARIO"))
            .andExpect(jsonPath("$.requiereReconfirmacion").value(false))
            .andExpect(jsonPath("$.capturadoEn").isString)
            .andExpect(jsonPath("$.gastoEsencialEstimado").value("1500.00"))
            .andExpect(jsonPath("$.posicion.pasivosTotales").value("20000.00"))
            .andExpect(jsonPath("$.posicion.patrimonio").value("-7800.00"))

        GET("/api/v1/periodos/2026-10", a)
            .andExpect(jsonPath("$.estado").value("CERRADO"))
            .andExpect(jsonPath("$.suficiencia.suficiente").value(true))
            .andExpect(jsonPath("$.suficiencia.motivos.length()").value(0))
    }

    @Test
    fun `una fecha de saldo que no es del cierre del mes se conserva pero deja el periodo insuficiente`() {
        val a = crearUsuario()
        POST("/api/v1/periodos/2026-10/cerrar", a).andExpect(status().isOk)

        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(fechaSaldo = "2026-11-02"))
            .andExpect(status().isOk).andExpect(jsonPath("$.fechaSaldo").value("2026-11-02"))

        GET("/api/v1/periodos/2026-10", a)
            .andExpect(jsonPath("$.suficiencia.suficiente").value(false))
            .andExpect(jsonPath("$.suficiencia.motivos[0].codigo").value("SALDOS_NO_SON_DEL_CIERRE_DEL_MES"))
    }

    @Test
    fun `los saldos invalidos se rechazan`() {
        val a = crearUsuario()

        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(fechaSaldo = "2026-09-30"))
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("FECHA_SALDO_INVALIDA"))
        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(fechaSaldo = "2026-11-04"))
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("FECHA_SALDO_INVALIDA"))
        PUT("/api/v1/periodos/2026-11/saldos", a, saldosJson(fechaSaldo = "2026-11-03"))
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_NO_TERMINADO"))
        // La reserva es parte de los líquidos: no puede superarlos.
        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(reserva = "8000.00"))
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("SALDOS_INVALIDOS"))
        // Líquidos más inversiones no pueden superar el total.
        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(totales = "10000.00"))
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("SALDOS_INVALIDOS"))
        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(totales = "-1.00"))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("VALIDACION_FALLIDA"))
        PUT("/api/v1/periodos/2026-10/saldos", a, """{"fechaSaldo":"2026-10-31"}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("VALIDACION_FALLIDA"))
        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(extra = ""","usuarioId":1"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))

        assertEquals(0, saldosDe(a))
    }

    @Test
    fun `reabrir conserva los saldos pero exige reconfirmarlos`() {
        val a = crearUsuario()
        POST("/api/v1/periodos/2026-10/cerrar", a).andExpect(status().isOk)
        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson()).andExpect(status().isOk)

        POST("/api/v1/periodos/2026-10/reabrir", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.saldos.requiereReconfirmacion").value(true))
            .andExpect(jsonPath("$.saldos.fechaSaldo").value("2026-10-31")) // no se borró nada
            .andExpect(jsonPath("$.suficiencia.motivos[0].codigo").value("PERIODO_NO_CERRADO"))
            .andExpect(jsonPath("$.suficiencia.motivos[1].codigo").value("SALDOS_REQUIEREN_RECONFIRMACION"))

        // Cerrar de nuevo no basta: los saldos viejos siguen sin reconfirmar.
        POST("/api/v1/periodos/2026-10/cerrar", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.suficiencia.suficiente").value(false))
            .andExpect(jsonPath("$.suficiencia.motivos[0].codigo").value("SALDOS_REQUIEREN_RECONFIRMACION"))

        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson(procedencia = "DECLARADO_USUARIO")).andExpect(status().isOk)
        GET("/api/v1/periodos/2026-10", a)
            .andExpect(jsonPath("$.suficiencia.suficiente").value(true))
            .andExpect(jsonPath("$.saldos.requiereReconfirmacion").value(false))
            .andExpect(jsonPath("$.saldos.procedencia").value("DECLARADO_USUARIO"))
    }

    // --- Aislamiento

    @Test
    fun `el cierre y los saldos de un usuario no afectan a otro`() {
        val a = crearUsuario()
        val b = crearUsuario()
        POST("/api/v1/periodos/2026-10/cerrar", a).andExpect(status().isOk)
        PUT("/api/v1/periodos/2026-10/saldos", a, saldosJson()).andExpect(status().isOk)

        GET("/api/v1/periodos/2026-10", b)
            .andExpect(jsonPath("$.estado").value("ABIERTO"))
            .andExpect(jsonPath("$.saldos").doesNotExist())
            .andExpect(jsonPath("$.suficiencia.suficiente").value(false))
        crearMovimiento(b, movimientoJson(fecha = "2026-10-10")) // el mes de B sigue abierto
        POST("/api/v1/periodos/2026-10/reabrir", b)
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_NO_CERRADO"))
        GET("/api/v1/periodos/2026-10", a).andExpect(jsonPath("$.estado").value("CERRADO"))
    }
}
