package com.finsana.app.asistente

import com.finsana.app.cuentas.autopruebas.ProxyAsistenteSimulado
import com.finsana.app.cuentas.autopruebas.TransporteFalso
import com.finsana.app.json.Json
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.finanzas.domain.AsistenteGuiado
import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import com.finsana.finanzas.domain.ExtractorDeImportes
import com.finsana.finanzas.domain.FuenteDeHistorial
import com.finsana.finanzas.domain.HerramientasDeLectura
import com.finsana.finanzas.domain.HistorialParaProyeccion
import com.finsana.finanzas.domain.InterpreteDeLlamadaPropuesta
import com.finsana.finanzas.domain.MesDeHistorial
import com.finsana.finanzas.domain.PlantillasDeRespuesta
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ResolutorDeFechas
import com.finsana.finanzas.domain.SimuladorDeGasto
import com.finsana.finanzas.domain.TextoDeRespuesta
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** El proxy SIMULADO de las autopruebas: sus respuestas y el recorrido completo con el extractor, el cliente HTTP real y el orquestador. Sin red. */
class ProxyAsistenteSimuladoTest {

    @After
    fun limpiar() {
        TransporteFalso.respuestasDelAsistente = null
        TransporteFalso.registro.clear()
    }

    private fun herramientaYParametros(pregunta: String): Pair<Any?, Any?>? {
        val cuerpo = ProxyAsistenteSimulado(pregunta) ?: return null
        val objeto = Json.leer(cuerpo) as Map<*, *>
        return objeto["herramienta"] to objeto["parametros"]
    }

    @Test
    fun `responde a su lista cerrada con lo que entregaria la funcion`() {
        assertEquals("viabilidad_gasto" to mapOf("meses" to "1"), herramientaYParametros("¿es posible viajar a Miami el mes que entra?"))
        assertEquals("viabilidad_gasto" to mapOf("meses" to "0"), herramientaYParametros("¿Es posible viajar a Miami?"))
        assertEquals("viabilidad_gasto" to mapOf("importe" to "{IMPORTE_1}", "meses" to "0"), herramientaYParametros("¿Puedo gastar {IMPORTE_1} en un viaje?"))
        assertEquals("simular_gasto" to mapOf("importe" to "{IMPORTE_1}", "meses" to "0"), herramientaYParametros("¿Qué pasa si gasto {IMPORTE_1}?"))
        for (q in listOf("¿Puedo viajar en 2027?", "¿Puedo viajar en el 2027?", "¿Puedo viajar para 2027?", "¿Puedo viajar en 2031?")) {
            assertEquals(q, "fuera_de_lista" to emptyMap<String, String>(), herramientaYParametros(q))
        }
        assertEquals("viabilidad_gasto" to mapOf("anio" to "2028", "mes" to "3"), herramientaYParametros("¿Puedo viajar en marzo del 2028?"))
    }

    @Test
    fun `a lo demas no responde, tampoco si el anio llega enmascarado`() {
        for (q in listOf(
            "", "¿Cómo está el clima?", "¿Puedo viajar en {IMPORTE_1}?", "¿Puedo viajar en el {IMPORTE_1}?", "¿Puedo viajar para {IMPORTE_1}?",
            "¿Puedo viajar en marzo del {IMPORTE_1}?", "¿Qué pasa si gasto 5000?",
        )) {
            assertNull(q, ProxyAsistenteSimulado(q))
        }
    }

    // ---- a traves del transporte simulado ---------------------------------------------------------------------------------------------

    private fun iniciarSesion(): String {
        val r = TransporteFalso.enviar(
            SolicitudHttp("POST", "https://ejemplo.invalid/auth/v1/token?grant_type=password", emptyMap(), """{"email":"ana7@ejemplo.test","password":"clave-ficticia-A"}"""),
        )
        return (Json.leer(r.cuerpo) as Map<*, *>)["access_token"] as String
    }

    private fun consultar(token: String?): RespuestaHttp = TransporteFalso.enviar(
        SolicitudHttp(
            "POST", "https://ejemplo.invalid/functions/v1/asistente",
            if (token == null) emptyMap() else mapOf("Authorization" to "Bearer $token"), """{"pregunta":"¿Es posible viajar a Miami?"}""",
        ),
    )

    @Test
    fun `sin instalarlo el asistente simulado no existe, y sin sesion tampoco responde`() {
        val token = iniciarSesion()
        assertEquals(404, consultar(token).estado)
        TransporteFalso.respuestasDelAsistente = ProxyAsistenteSimulado
        assertEquals(404, consultar(null).estado)
        assertEquals(404, consultar("token-inventado").estado)
        assertEquals(200, consultar(token).estado)
    }

    // ---- de punta a punta -------------------------------------------------------------------------------------------------------------

    private val reloj = Clock.fixed(Instant.parse("2026-12-05T18:00:00Z"), ZoneOffset.UTC)
    private val zona = ZoneId.of("America/Mazatlan")
    private val posicion = PosicionPatrimonial(
        activosTotales = BigDecimal("100000"), activosLiquidos = BigDecimal("40000"), inversiones = BigDecimal("20000"),
        reservaEmergencia = BigDecimal("30000"), saldoDeudas = BigDecimal.ZERO, pasivosRegistrados = BigDecimal.ZERO, cuotasPrevistas = BigDecimal.ZERO,
    )
    private val historial = FuenteDeHistorial { actual ->
        fun mes(atras: Long, ingresos: String) = MesDeHistorial(actual.minusMonths(atras), BigDecimal(ingresos), emptyMap(), BigDecimal.ZERO)
        HistorialParaProyeccion(posicion, LocalDate.of(2026, 12, 1), listOf(mes(3, "10000"), mes(2, "10000"), mes(1, "10000")), emptyList(), mes(0, "0"))
    }
    private val asistente = AsistenteGuiado(
        HerramientasDeLectura(ResolutorDeFechas(reloj, zona), SimuladorDeGasto(), historial, { posicion }), PlantillasDeRespuesta(),
    )

    @Test
    fun `de la pregunta escrita a la respuesta, con el cliente HTTP real`() {
        TransporteFalso.respuestasDelAsistente = ProxyAsistenteSimulado
        val token = iniciarSesion()
        val orquestador = OrquestadorDeConsulta(
            ExtractorDeImportes(reloj, zona), InterpreteDeLlamadaPropuesta(), asistente, AvisosProvisionales,
            ClienteDelProxyHttp(TransporteFalso, "https://ejemplo.invalid", "", { token }, { false }),
        )
        fun comprobar(escrita: String, aviso: AvisoDelAsistente?, respuesta: TextoDeRespuesta) {
            val r = orquestador.consultar(escrita)
            assertEquals(escrita, aviso, r.aviso)
            assertEquals(escrita, respuesta, r.respuesta)
        }
        comprobar("¿es posible viajar a Miami el mes que entra?", null, asistente.viabilidadDeGasto(null, EnMeses(1)))
        comprobar("¿Es posible viajar a Miami?", AvisoDelAsistente.FALTA_FECHA, asistente.faltaFecha())
        comprobar("¿Puedo gastar 10000 en un viaje?", AvisoDelAsistente.FALTA_FECHA, asistente.faltaFecha())
        comprobar("¿Qué pasa si gasto 5000?", AvisoDelAsistente.FALTA_FECHA, asistente.faltaFecha())
        for (q in listOf("¿Puedo viajar en 2027?", "¿Puedo viajar en el 2027?", "¿Puedo viajar para 2027?")) comprobar(q, AvisoDelAsistente.FUERA_DE_LISTA, asistente.fueraDeLista())
        comprobar("¿Puedo viajar en marzo del 2027?", null, asistente.viabilidadDeGasto(null, MesCalendario(2027, 3)))
    }
}
