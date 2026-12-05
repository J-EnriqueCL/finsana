package com.finsana.finanzas.domain

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import org.junit.jupiter.api.Test
import java.io.File
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Extremo a extremo entre el proxy del asistente (TypeScript) y el teléfono (núcleo Kotlin) para las fechas de calendario
 * (`docs/asistente-chat.md` §17.19). Las propuestas son las SALIDAS REALES del proxy (`procesarConsulta` con un modelo
 * simulado), guardadas en `servicio-asistente/pruebas/salidas-del-proxy.json` (una prueba de Node falla si el archivo está
 * desactualizado). Aquí pasan por el [InterpreteDeLlamadaPropuesta] y el [ResolutorDeFechas] REALES, sin modificarlos.
 *
 * Límite: el modelo es simulado y el JSON se lee de un archivo; no hay red ni Gemini.
 */
class ProxyYTelefonoFechasTest {

    private val mazatlan = ZoneId.of("America/Mazatlan")
    private val interprete = InterpreteDeLlamadaPropuesta()

    private val salidas: Map<String, JsonNode> = ObjectMapper()
        .readTree(File("../servicio-asistente/pruebas/salidas-del-proxy.json"))
        .associateBy { it["caso"].asText() }

    /** Reloj fijo; la zona del reloj es UTC a propósito: el resolutor debe usar la zona de negocio. */
    private fun resolutor(instante: String) = ResolutorDeFechas(Clock.fixed(Instant.parse(instante), ZoneOffset.UTC), mazatlan)

    private val hoy29Nov = "2026-11-29T20:00:00Z"

    private fun salida(caso: String): JsonNode = salidas[caso] ?: error("falta el caso «$caso» en salidas-del-proxy.json")

    /** La llamada tal como la envía el proxy. */
    private fun llamada(caso: String): LlamadaPropuesta {
        val p = salida(caso)["propuesta"]
        val parametros = p["parametros"].fields().asSequence().associate { it.key to it.value.asText() }
        return LlamadaPropuesta(p["herramienta"].asText(), parametros)
    }

    /**
     * La extracción del teléfono para la pregunta ORIGINAL (con la cifra real). Comprueba además que el enmascarado del teléfono
     * produce exactamente la pregunta que vio el proxy: los dos enmascaradores deben coincidir.
     */
    private fun extraccion(caso: String): ResultadoExtraccion.Enmascarada? {
        val vista = salida(caso)["pregunta"].asText()
        if (!vista.contains("{IMPORTE_1}")) return null
        val original = vista.replace("{IMPORTE_1}", "5,000")
        val e = assertIs<ResultadoExtraccion.Enmascarada>(ExtractorDeImportes().enmascarar(original))
        assertEquals(vista, e.textoSeguro, "el enmascarado del teléfono no coincide con la pregunta que vio el proxy")
        return e
    }

    /** Interpreta la salida del proxy (debe ser válida) y devuelve la solicitud. */
    private fun solicitud(caso: String): SolicitudDeHerramienta =
        assertIs<ResultadoInterpretacion.Valida>(interprete.interpretar(llamada(caso), extraccion(caso)), "el teléfono rechazó la salida del proxy en «$caso»").solicitud

    private fun fechaDe(s: SolicitudDeHerramienta): ExpresionDeFecha = when (s) {
        is SolicitudDeHerramienta.SimularGasto -> s.expresion
        is SolicitudDeHerramienta.ResolverFecha -> s.expresion
        is SolicitudDeHerramienta.ViabilidadDeGasto -> s.expresion
        else -> error("solicitud inesperada: $s")
    }

    private fun resuelta(caso: String, instante: String = hoy29Nov) =
        assertIs<ResultadoFecha.Resuelta>(resolutor(instante).resolver(fechaDe(solicitud(caso)))).fecha

    private fun noResuelta(caso: String, instante: String = hoy29Nov) =
        assertIs<ResultadoFecha.NoResuelta>(resolutor(instante).resolver(fechaDe(solicitud(caso)))).motivo

    @Test
    fun `marzo de 2027 llega como mes de calendario con el importe real y se resuelve a 4 meses`() {
        val s = assertIs<SolicitudDeHerramienta.SimularGasto>(solicitud("marzo de 2027"))
        assertEquals(BigDecimal(5000), s.importe)
        assertEquals(MesCalendario(2027, 3), s.expresion)
        val f = resuelta("marzo de 2027")
        assertEquals(YearMonth.of(2027, 3), f.mes)
        assertEquals(4, f.mesesDesdeHoy)
    }

    @Test
    fun `el mes actual se resuelve a cero meses`() {
        val f = resuelta("mes actual (noviembre de 2026)")
        assertEquals(YearMonth.of(2026, 11), f.mes)
        assertEquals(0, f.mesesDesdeHoy)
    }

    @Test
    fun `un mes pasado lo acepta el interprete y lo rechaza el resolutor con MES_PASADO`() {
        assertEquals(MotivoFechaNoResuelta.MES_PASADO, noResuelta("mes pasado (octubre de 2026)"))
    }

    @Test
    fun `diciembre a enero cruza el anio con el reloj del telefono`() {
        // 15 de diciembre de 2026: enero de 2027 es el mes siguiente.
        val f = resuelta("diciembre a enero (enero de 2027)", "2026-12-15T20:00:00Z")
        assertEquals(YearMonth.of(2027, 1), f.mes)
        assertEquals(1, f.mesesDesdeHoy)
        // Desde el 29 de noviembre son dos meses.
        assertEquals(2, resuelta("diciembre a enero (enero de 2027)").mesesDesdeHoy)
    }

    @Test
    fun `el cambio de mes lo decide la zona de negocio del telefono y no UTC`() {
        // 2027-01-01T05:00Z son las 22:00 del 31 de diciembre en Mazatlán (UTC-7): todavía es diciembre -> enero es 1 mes.
        assertEquals(1, resuelta("diciembre a enero (enero de 2027)", "2027-01-01T05:00:00Z").mesesDesdeHoy)
        // 2027-01-01T07:00Z ya es el 1 de enero en Mazatlán -> enero es el mes actual.
        assertEquals(0, resuelta("diciembre a enero (enero de 2027)", "2027-01-01T07:00:00Z").mesesDesdeHoy)
    }

    @Test
    fun `el horizonte es de 24 meses y mas alla lo rechaza el resolutor con FUERA_DE_HORIZONTE`() {
        assertEquals(24, resuelta("justo 24 meses (noviembre de 2028)").mesesDesdeHoy)
        assertEquals(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE, noResuelta("25 meses (diciembre de 2028)"))
        assertEquals(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE, noResuelta("mucho mas de 24 meses (enero de 2099)"))
    }

    @Test
    fun `resolver una fecha de calendario llega como resolver_fecha con anio y mes`() {
        val s = assertIs<SolicitudDeHerramienta.ResolverFecha>(solicitud("resolver fecha (diciembre de 2026)"))
        assertEquals(MesCalendario(2026, 12), s.expresion)
        assertEquals(1, resuelta("resolver fecha (diciembre de 2026)").mesesDesdeHoy)
    }

    @Test
    fun `un mes sin anio llega como fuera de lista y una fecha relativa sigue entendiendose`() {
        assertEquals(ResultadoInterpretacion.FueraDeLista, interprete.interpretar(llamada("mes sin anio (ambigua)"), extraccion("mes sin anio (ambigua)")))
        val s = assertIs<SolicitudDeHerramienta.SimularGasto>(solicitud("dentro de 4 meses (sin fecha de calendario)"))
        assertEquals(ExpresionDeFecha.EnMeses(4), s.expresion)
    }

    @Test
    fun `la pregunta escrita de un viaje llega como viabilidad_gasto sin costo, para el mes siguiente`() {
        val caso = "viabilidad sin costo (el mes que entra)"
        // El teléfono no ve ningún importe en la pregunta y la envía tal cual.
        val e = assertIs<ResultadoExtraccion.Enmascarada>(ExtractorDeImportes().enmascarar(salida(caso)["pregunta"].asText()))
        assertEquals(salida(caso)["pregunta"].asText(), e.textoSeguro)
        val s = assertIs<SolicitudDeHerramienta.ViabilidadDeGasto>(solicitud(caso))
        assertEquals(null, s.importe)
        assertEquals(YearMonth.of(2026, 12), resuelta(caso).mes)
    }

    @Test
    fun `viabilidad con costo y mes de calendario usa el importe real del telefono`() {
        val caso = "viabilidad con costo y fecha de calendario (julio de 2027)"
        val s = assertIs<SolicitudDeHerramienta.ViabilidadDeGasto>(solicitud(caso))
        assertEquals(BigDecimal(5000), s.importe)
        assertEquals(MesCalendario(2027, 7), s.expresion)
    }

    @Test
    fun `todos los casos del archivo se ejercitan`() {
        assertTrue(salidas.size == 12, "se esperaban 12 casos y hay ${salidas.size}")
    }
}
