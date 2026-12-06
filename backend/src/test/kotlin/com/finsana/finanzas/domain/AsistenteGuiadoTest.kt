package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.posicion
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AsistenteGuiadoTest {

    private val reloj = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC)
    private val resolutor = ResolutorDeFechas(reloj, ZoneId.of("America/Mazatlan"))
    private val plantillas = PlantillasDeRespuesta()
    private var lecturas = 0

    private fun asistente(pos: PosicionPatrimonial? = posicion()) =
        AsistenteGuiado(HerramientasDeLectura(resolutor, SimuladorDeGasto(), { error("sin historial") }) { lecturas++; pos }, plantillas)

    @Test
    fun `el menu ofrece solo las tres opciones de la lista cerrada`() {
        val menu = asistente().menu()
        assertEquals(listOf(OpcionDeMenu.SIMULAR_GASTO, OpcionDeMenu.RESOLVER_FECHA, OpcionDeMenu.VIABILIDAD_GASTO), menu)
        assertEquals(listOf("Simular un gasto", "Resolver una fecha", "¿Cabe un gasto?"), menu.map { it.titulo })
    }

    @Test
    fun `simular un gasto da la misma respuesta que la plantilla`() {
        val herramientas = HerramientasDeLectura(resolutor, SimuladorDeGasto(), { error("sin historial") }) { posicion() }
        val esperado = plantillas.redactar(herramientas.ejecutar(SolicitudDeHerramienta.SimularGasto(bd("3000"), EnMeses(2))))
        assertEquals(esperado, asistente().simularGasto(bd("3000"), EnMeses(2)))
    }

    @Test
    fun `resolver una fecha`() {
        val t = asistente().resolverFecha(MesCalendario(2027, 2))
        assertEquals("El mes que preguntas es febrero de 2027, a 3 meses de calendario de hoy.", t.lineas[1])
    }

    @Test
    fun `responder acepta la solicitud ya validada de cualquier origen`() {
        val t = asistente().responder(SolicitudDeHerramienta.ResolverFecha(EnMeses(1)))
        assertEquals("El mes que preguntas es diciembre de 2026, a 1 mes de calendario de hoy.", t.lineas[1])
    }

    @Test
    fun `fuera de lista y cuota agotada no leen saldos ni ejecutan herramientas`() {
        val a = asistente()
        a.fueraDeLista()
        a.cuotaAgotada(MotivoCuotaAgotada.CONSULTAS)
        a.cuotaAgotada(MotivoCuotaAgotada.FALLOS)
        a.respuestaInvalidaDelModelo()
        MotivoRechazoMensaje.entries.forEach { a.mensajeRechazado(it) }
        assertEquals(0, lecturas)
    }

    @Test
    fun `cada motivo del extractor tiene su respuesta con descargo`() {
        for (m in MotivoRechazoMensaje.entries) {
            val t = asistente().mensajeRechazado(m)
            assertTrue(t.lineas.isNotEmpty(), m.name)
            assertEquals(PlantillasDeRespuesta.DESCARGO, t.descargo, m.name)
        }
    }

    @Test
    fun `importes con palabras y formatos raros piden cifras`() {
        for (m in listOf(MotivoRechazoMensaje.IMPORTE_CON_PALABRAS, MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO)) {
            assertTrue("cifras" in asistente().mensajeRechazado(m).lineas[0], m.name)
        }
    }

    @Test
    fun `la cuota agotada manda al modo guiado y dice cuando se reinicia`() {
        for (m in MotivoCuotaAgotada.entries) {
            val t = asistente().cuotaAgotada(m)
            assertTrue(t.lineas.any { "modo guiado" in it }, m.name)
            assertTrue(t.lineas.any { "medianoche, hora de Mazatlán" in it }, m.name)
        }
    }

    @Test
    fun `sin saldos no inventa una simulacion`() {
        val t = asistente(pos = null).simularGasto(bd("100"), EnMeses(1))
        assertTrue(t.lineas[0].startsWith("Aún no hay saldos declarados"))
        assertTrue(t.supuestos.isEmpty())
    }

    @Test
    fun `la clase solo expone lectura y redaccion y no depende de nada de escritura`() {
        val publicos = AsistenteGuiado::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }.map { it.name }.toSet()
        assertEquals(
            setOf(
                "menu", "responder", "simularGasto", "resolverFecha", "fueraDeLista", "mensajeRechazado", "cuotaAgotada",
                "respuestaInvalidaDelModelo", "viabilidadDeGasto",
                "faltaFecha", "entender", "entenderElegida", // solo redacta: pide la fecha que la pregunta no dice
            ),
            publicos,
        )
        val dependencias = AsistenteGuiado::class.java.declaredConstructors.flatMap { it.parameterTypes.toList() }
            .filter { it.name != "kotlin.jvm.internal.DefaultConstructorMarker" }.toSet()
        assertEquals(setOf(HerramientasDeLectura::class.java, PlantillasDeRespuesta::class.java), dependencias)
    }

    @Test
    fun `las cuotas de los textos son las decididas`() {
        assertEquals(20, CuotasDelAsistente.CONSULTAS_POR_DIA)
        assertEquals(5, CuotasDelAsistente.FALLOS_POR_DIA)
    }
}
