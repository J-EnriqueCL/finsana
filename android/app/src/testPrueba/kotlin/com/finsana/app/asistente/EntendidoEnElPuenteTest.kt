package com.finsana.app.asistente

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.finanzas.domain.AsistenteGuiado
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/** Lo entendido llega a la pantalla: en la pregunta escrita y en el mes elegido con un botón; no en el formulario guiado ni fuera de la lista. */
class EntendidoEnElPuenteTest {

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

    private fun consultar(pregunta: String, herramienta: String, vararg parametros: Pair<String, String>) = OrquestadorDeConsulta(
        ExtractorDeImportes(reloj, zona), InterpreteDeLlamadaPropuesta(), asistente, AvisosProvisionales,
        ClienteDelProxy { RespuestaDelProxy.Propuesta(herramienta, mapOf(*parametros), 19, 5) },
    ).consultar(pregunta)

    @Suppress("UNCHECKED_CAST")
    private fun entendidoDe(cuerpo: Any?) = (cuerpo as Map<String, Any?>)["entendido"] as Map<String, Any?>?

    @Test
    fun `una pregunta escrita lleva lo entendido con importe, mes y lineas`() {
        val r = consultar("¿Qué pasa si gasto 5,000 dentro de 2 meses?", "simular_gasto", "importe" to "{IMPORTE_1}", "meses" to "5")
        assertNull(r.aviso)
        assertEquals(YearMonth.of(2027, 2), r.entendido?.mes)
        val e = entendidoDe(cuerpoDeLista(r))!!
        assertEquals("SIMULAR_GASTO", e["opcion"])
        assertEquals("5000", e["importe"])
        assertEquals(2027, e["anio"])
        assertEquals(2, e["mes"])
        assertEquals(1, e["despuesDe"])
        assertEquals("Entendí: simular un gasto de $5,000.00 en febrero de 2027.", (e["lineas"] as List<*>)[0])
        assertEquals(emptyList<Any>(), e["opcionesDeMes"])
    }

    @Test
    fun `sin fecha lleva los botones de mes y ningun mes`() {
        val r = consultar("¿Es posible viajar a Miami?", "viabilidad_gasto", "meses" to "0")
        assertEquals(AvisoDelAsistente.FALTA_FECHA, r.aviso)
        val e = entendidoDe(cuerpoDeLista(r))!!
        assertEquals(false, "mes" in e.keys)
        assertEquals(false, "importe" in e.keys)
        assertEquals(
            listOf(
                mapOf("etiqueta" to "Este mes · diciembre de 2026", "anio" to 2026, "mes" to 12),
                mapOf("etiqueta" to "El mes que entra · enero de 2027", "anio" to 2027, "mes" to 1),
                mapOf("etiqueta" to "En 2 meses · febrero de 2027", "anio" to 2027, "mes" to 2),
            ),
            e["opcionesDeMes"],
        )
    }

    @Test
    fun `fuera de la lista tiene su propio aviso y no lleva entendido`() {
        val r = consultar("¿Cómo está el clima?", "fuera_de_lista")
        assertEquals(AvisoDelAsistente.FUERA_DE_LISTA, r.aviso)
        assertEquals(asistente.fueraDeLista(), r.respuesta)
        assertEquals(false, "entendido" in cuerpoDeLista(r).keys)
    }

    private val api = ApiLocal(rutasGuiadas(asistente), ControlRestrictivoPrueba.control)

    private fun guiado(cuerpo: Map<String, Any?>) = api.manejar(Solicitud("n1", "POST", "/asistente/guiado", emptyMap(), cuerpo))

    private fun simular(extra: Map<String, Any?>) =
        mapOf<String, Any?>("opcion" to "SIMULAR_GASTO", "importe" to "5000", "fecha" to mapOf("anio" to BigDecimal(2027), "mes" to BigDecimal(2))) + extra

    @Test
    fun `el mes elegido con un boton dice que se eligio, y el formulario guiado no lleva entendido`() {
        val boton = guiado(simular(mapOf("mesElegido" to true)))
        assertEquals(200, boton.estado)
        assertEquals(
            listOf("Entendí: simular un gasto de $5,000.00 en febrero de 2027.", "Mes: lo elegiste tú."),
            entendidoDe(boton.cuerpo)?.get("lineas"),
        )
        val formulario = guiado(simular(emptyMap()))
        assertEquals(200, formulario.estado)
        assertNull(entendidoDe(formulario.cuerpo))
    }

    @Test
    fun `la marca de mes elegido solo admite verdadero y un mes de calendario`() {
        assertEquals(400, guiado(simular(mapOf("mesElegido" to false))).estado)
        assertEquals(400, guiado(simular(mapOf("mesElegido" to "true"))).estado)
        assertEquals(400, guiado(simular(mapOf("mesElegido" to true, "fecha" to mapOf("meses" to BigDecimal(2))))).estado)
    }
}
