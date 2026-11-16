package com.finsana.api

import com.finsana.GanchosPruebas
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertEquals

/** `GET /periodos/{mes}/requisitos-analisis`: solo lectura, aislada por usuario y coherente con el análisis real. */
@Testcontainers(disabledWithoutDocker = true)
class RequisitosAnalisisApiTest : ApiBase() {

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

    private fun requisitos(usuario: Long?, mes: String = "2026-10") = GET("/api/v1/periodos/$mes/requisitos-analisis", usuario)

    private fun contar(tabla: String, usuario: Long): Int = jdbc.queryForObject(
        when (tabla) {
            "registro_mensual" -> "SELECT count(*) FROM registro_mensual WHERE usuario_id = ?"
            "saldo_periodo" -> "SELECT count(*) FROM saldo_periodo s JOIN registro_mensual r ON r.id = s.registro_id WHERE r.usuario_id = ?"
            "analisis_financiero" -> "SELECT count(*) FROM analisis_financiero WHERE usuario_id = ?"
            else -> "SELECT count(*) FROM movimiento WHERE usuario_id = ?"
        },
        Int::class.javaObjectType, usuario,
    )!!

    @Test
    fun `devuelve los requisitos con fuente, meses, importes y gastos basicos del mes`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)

        requisitos(u)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.mes").value("2026-10"))
            .andExpect(jsonPath("$.estado").value("CERRADO"))
            .andExpect(jsonPath("$.mesTerminado").value(true))
            .andExpect(jsonPath("$.fechaSaldoEsperada").value("2026-10-31"))
            .andExpect(jsonPath("$.movimientos.ingresosNetos").value("3000.00"))
            .andExpect(jsonPath("$.movimientos.gastosConsumo").value("1500.00"))
            .andExpect(jsonPath("$.movimientos.pagosDeudaReales").value("900.00"))
            .andExpect(jsonPath("$.movimientos.excedente").value("600.00"))
            .andExpect(jsonPath("$.suficiencia.suficiente").value(true))
            .andExpect(jsonPath("$.historial.todosCerrados").value(true))
            .andExpect(jsonPath("$.historial.meses.length()").value(3))
            .andExpect(jsonPath("$.historial.meses[0].mes").value("2026-07"))
            .andExpect(jsonPath("$.historial.meses[0].estado").value("CERRADO"))
            .andExpect(jsonPath("$.historial.promedioEsencial").value("1100.00"))
            // gastos básicos del propio mes: solo la vivienda (1200) es esencial; el entretenimiento, los ingresos y los pagos no.
            .andExpect(jsonPath("$.gastosBasicosDelMes.total").value("1200.00"))
            .andExpect(jsonPath("$.gastosBasicosDelMes.porCategoria.length()").value(1))
            .andExpect(jsonPath("$.gastosBasicosDelMes.porCategoria[0].categoria").value("VIVIENDA"))
            .andExpect(jsonPath("$.gastosBasicosDelMes.porCategoria[0].revision").value("BASICO_SUGERIDO"))
            .andExpect(jsonPath("$.referencia.fuente").value("PROMEDIO_TRES_MESES_CERRADOS"))
            .andExpect(jsonPath("$.referencia.disponible").value(true))
            .andExpect(jsonPath("$.referencia.gastoReferenciaMensual").value("2000.00"))
            .andExpect(jsonPath("$.puedeAnalizar").value(true))
            .andExpect(jsonPath("$.motivos.length()").value(0))
            .andExpect(jsonPath("$.listoParaCerrar").value(false)) // ya está cerrado
    }

    @Test
    fun `cada usuario ve solo lo suyo`() {
        val a = crearUsuario()
        val b = crearUsuario()
        prepararPeriodoValido(a)

        requisitos(b)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.movimientos.cantidad").value(0))
            .andExpect(jsonPath("$.movimientos.ingresosNetos").value("0.00"))
            .andExpect(jsonPath("$.saldos").doesNotExist())
            .andExpect(jsonPath("$.historial.todosCerrados").value(false))
            .andExpect(jsonPath("$.gastosBasicosDelMes.total").value("0.00"))
            .andExpect(jsonPath("$.puedeAnalizar").value(false))
        requisitos(a).andExpect(jsonPath("$.puedeAnalizar").value(true))
    }

    @Test
    fun `consultar no guarda, no cierra, no reabre, no crea cabeceras ni analisis`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, mes = java.time.YearMonth.of(2026, 9), cerrar = false, declararSaldos = false, historial = false)
        val antes = listOf("registro_mensual", "saldo_periodo", "analisis_financiero", "movimiento").map { contar(it, u) }

        requisitos(u, "2026-09").andExpect(status().isOk).andExpect(jsonPath("$.estado").value("ABIERTO"))
        requisitos(u, "2026-09")
        requisitos(u, "2026-03")

        assertEquals(antes, listOf("registro_mensual", "saldo_periodo", "analisis_financiero", "movimiento").map { contar(it, u) })
        GET("/api/v1/periodos/2026-09", u).andExpect(jsonPath("$.estado").value("ABIERTO"))
    }

    @Test
    fun `la vista previa y el analisis real coinciden con los mismos datos`() {
        val u = crearUsuario()
        prepararPeriodoValido(u)

        val previa = requisitos(u).andReturn().response.contentAsString
        assertEquals(true, Regex(""""puedeAnalizar":true""").containsMatchIn(previa))
        POST("/api/v1/periodos/2026-10/analisis", u)
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.datos.referenciaGasto.gastoReferenciaMensual").value("2000.00"))
            .andExpect(jsonPath("$.datos.referenciaGasto.metodo").value("PROMEDIO_TRES_MESES_CERRADOS"))
    }

    @Test
    fun `sin referencia posible la vista previa y el analisis dan el mismo motivo`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, historial = false, estimado = null)

        requisitos(u)
            .andExpect(jsonPath("$.puedeAnalizar").value(false))
            .andExpect(jsonPath("$.referencia.fuente").value("FALTA_ESTIMADO"))
            .andExpect(jsonPath("$.referencia.disponible").value(false))
            .andExpect(jsonPath("$.referencia.motivo").value("SIN_REFERENCIA_DE_GASTO"))
            .andExpect(jsonPath("$.motivos[0].codigo").value("SIN_REFERENCIA_DE_GASTO"))
        POST("/api/v1/periodos/2026-10/analisis", u)
            .andExpect(status().isUnprocessableEntity)
            .andExpect(jsonPath("$.detalles[0].campo").value("SIN_REFERENCIA_DE_GASTO"))
    }

    @Test
    fun `un cero declarado es distinto de la ausencia`() {
        val u = crearUsuario()
        prepararPeriodoValido(u, historial = false, estimado = "0.00", cuotas = "0.00", saldoDeudas = "0.00", pagos = "0.00")

        requisitos(u)
            .andExpect(jsonPath("$.referencia.fuente").value("ESTIMADO_USUARIO"))
            .andExpect(jsonPath("$.referencia.disponible").value(true))
            .andExpect(jsonPath("$.referencia.gastoReferenciaMensual").value("0.00"))
            .andExpect(jsonPath("$.motivos[0].codigo").value("GASTO_REFERENCIA_CERO"))
        POST("/api/v1/periodos/2026-10/analisis", u)
            .andExpect(status().isUnprocessableEntity)
            .andExpect(jsonPath("$.detalles[0].campo").value("GASTO_REFERENCIA_CERO"))
    }

    @Test
    fun `sin sesion es 401 y un mes mal escrito es 400`() {
        requisitos(null).andExpect(status().isUnauthorized)
        val u = crearUsuario()
        requisitos(u, "2026-13").andExpect(status().isBadRequest)
    }
}
