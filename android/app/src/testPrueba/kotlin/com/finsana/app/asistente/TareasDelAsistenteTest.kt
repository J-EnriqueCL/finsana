package com.finsana.app.asistente

import com.finsana.finanzas.domain.AsistenteGuiado
import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import com.finsana.finanzas.domain.ExtractorDeImportes
import com.finsana.finanzas.domain.HerramientasDeLectura
import com.finsana.finanzas.domain.InterpreteDeLlamadaPropuesta
import com.finsana.finanzas.domain.PlantillasDeRespuesta
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ResolutorDeFechas
import com.finsana.finanzas.domain.ResultadoExtraccion
import com.finsana.finanzas.domain.SimuladorDeGasto
import com.finsana.finanzas.domain.TextoDeRespuesta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * Bloque 4.3: las tareas asíncronas del chat. Hilos simulados con un ejecutor MANUAL: «la red» solo corre cuando la prueba lo ordena y las pruebas
 * comprueban DÓNDE se ejecuta cada paso (consultarProxy solo en la red; preparar y completar nunca en la red).
 */
class TareasDelAsistenteTest {

    // ---- piezas de prueba -----------------------------------------------------------------------------------------------

    /** Ejecutor manual: guarda lo que se le encarga y lo ejecuta a demanda, marcando que se está «en la red». */
    private class EjecutorManual : Executor {
        val cola = ArrayDeque<Runnable>()
        var enRed = false
        var rechazar = false
        override fun execute(r: Runnable) {
            if (rechazar) throw RejectedExecutionException("lleno")
            cola += r
        }

        fun correrLaRed() {
            while (cola.isNotEmpty()) {
                enRed = true
                try {
                    cola.removeFirst().run()
                } finally {
                    enRed = false
                }
            }
        }
    }

    private class RelojMutable(var ahora: Instant = Instant.parse("2026-12-01T12:00:00Z")) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = ahora
    }

    private val texto = TextoDeRespuesta(listOf("respuesta"), emptyList(), "descargo")
    private val resultado = ResultadoDeConsulta(ModoDeRespuesta.MODELO, null, texto, 19, 5)
    private val extraccion = ResultadoExtraccion.Enmascarada("¿Qué mes es dentro de 3 meses?", emptyMap())

    /** Pasos falsos que verifican el hilo en el que se llama a cada uno. */
    private inner class PasosFalsos(val ejecutor: EjecutorManual) : PasosDeConsulta {
        var preparar: (String) -> Preparacion = { Preparacion.AlProxy(extraccion) }
        var respuestaDelProxy: () -> RespuestaDelProxy = { RespuestaDelProxy.Propuesta("fuera_de_lista", emptyMap(), 19, 5) }
        val enRedAlPreparar = mutableListOf<Boolean>()
        val enRedAlConsultar = mutableListOf<Boolean>()
        val enRedAlCompletar = mutableListOf<Boolean>()
        var completadas = 0

        override fun preparar(texto: String): Preparacion {
            enRedAlPreparar += ejecutor.enRed
            return preparar.invoke(texto)
        }

        override fun consultarProxy(extraccion: ResultadoExtraccion.Enmascarada): RespuestaDelProxy {
            enRedAlConsultar += ejecutor.enRed
            return respuestaDelProxy()
        }

        override fun completar(extraccion: ResultadoExtraccion.Enmascarada, respuesta: RespuestaDelProxy): ResultadoDeConsulta {
            enRedAlCompletar += ejecutor.enRed
            completadas++
            return resultado
        }
    }

    private class Escenario(
        val ejecutor: EjecutorManual = EjecutorManual(),
        val reloj: RelojMutable = RelojMutable(),
        var cuentaAbierta: Boolean = true,
        var generacion: Long = 1,
    )

    private var ids = 0
    private fun montar(e: Escenario, pasos: PasosDeConsulta, maximo: Int = 20) = TareasDelAsistente(
        pasos, e.ejecutor, e.reloj, vigente = { e.cuentaAbierta }, generacion = { e.generacion },
        nuevoId = { "tarea-${++ids}" }, maximo = maximo, duracion = Duration.ofMinutes(10),
    )

    private fun enCurso(i: TareasDelAsistente.Inicio) = (i as TareasDelAsistente.Inicio.EnCurso).tarea

    // ---- flujo y hilos ---------------------------------------------------------------------------------------------------

    @Test
    fun `un mensaje rechazado en el telefono se responde ya y no crea tarea ni toca la red`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        pasos.preparar = { Preparacion.Local(ResultadoDeConsulta(ModoDeRespuesta.LOCAL, AvisoDelAsistente.MENSAJE_RECHAZADO, texto, null, null)) }
        val tareas = montar(e, pasos)
        val i = tareas.iniciar("cinco mil")
        assertEquals(AvisoDelAsistente.MENSAJE_RECHAZADO, (i as TareasDelAsistente.Inicio.Lista).resultado.aviso)
        assertTrue(e.ejecutor.cola.isEmpty())
        assertTrue(pasos.enRedAlConsultar.isEmpty())
    }

    @Test
    fun `preparar y completar corren en el hilo de datos y consultarProxy solo en la red`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("¿Qué mes es dentro de 3 meses?"))
        assertTrue("sigue pendiente mientras la red no responde", tareas.consultar(id) === TareasDelAsistente.Estado.Pendiente)
        assertEquals(0, pasos.completadas)
        e.ejecutor.correrLaRed()
        val r = tareas.consultar(id) as TareasDelAsistente.Estado.Lista
        assertEquals(resultado, r.resultado)
        assertEquals(listOf(false), pasos.enRedAlPreparar)
        assertEquals(listOf(true), pasos.enRedAlConsultar)
        assertEquals(listOf(false), pasos.enRedAlCompletar)
    }

    @Test
    fun `consultar de nuevo devuelve lo mismo sin volver a completar`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed()
        tareas.consultar(id)
        tareas.consultar(id)
        tareas.consultar(id)
        assertEquals(1, pasos.completadas)
    }

    @Test
    fun `una excepcion del paso de red se convierte en servicio no disponible y no queda colgada`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        pasos.respuestaDelProxy = { throw IllegalStateException("TEXTO_QUE_NO_DEBE_SALIR") }
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed()
        assertTrue(tareas.consultar(id) is TareasDelAsistente.Estado.Lista)
    }

    @Test
    fun `si completar falla la tarea se elimina y el error sale hacia la ruta`() {
        val e = Escenario()
        val base = PasosFalsos(e.ejecutor)
        val pasos = object : PasosDeConsulta by base {
            override fun completar(extraccion: ResultadoExtraccion.Enmascarada, respuesta: RespuestaDelProxy): ResultadoDeConsulta =
                throw IllegalStateException("fallo de datos")
        }
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed()
        try {
            tareas.consultar(id)
            assertTrue("debía propagar el error", false)
        } catch (ex: IllegalStateException) {
            // esperado
        }
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
    }

    // ---- una sola consulta en la red ----------------------------------------------------------------------------------------

    @Test
    fun `una segunda consulta mientras hay una en la red es ocupado, y despues de recibirla ya se acepta otra`() {
        val e = Escenario()
        val tareas = montar(e, PasosFalsos(e.ejecutor))
        enCurso(tareas.iniciar("x"))
        assertTrue(tareas.iniciar("y") === TareasDelAsistente.Inicio.Ocupado)
        assertEquals("la ocupada no encargo trabajo", 1, e.ejecutor.cola.size)
        e.ejecutor.correrLaRed()
        val segunda = tareas.iniciar("y")
        assertTrue(segunda is TareasDelAsistente.Inicio.EnCurso)
    }

    @Test
    fun `si el ejecutor de red rechaza el trabajo la respuesta es local y la tarea no queda colgada`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        e.ejecutor.rechazar = true
        val i = tareas.iniciar("x")
        assertTrue(i is TareasDelAsistente.Inicio.Lista)
        assertEquals(1, pasos.completadas)
        e.ejecutor.rechazar = false
        assertTrue("no queda ocupado", tareas.iniciar("x") is TareasDelAsistente.Inicio.EnCurso)
    }

    // ---- descarte: cuenta cerrada y otra generación -----------------------------------------------------------------------------

    @Test
    fun `una respuesta que llega con la cuenta cerrada se descarta sin ejecutar completar`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.cuentaAbierta = false
        e.ejecutor.correrLaRed() // la respuesta llega TARDE
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
        assertEquals(0, pasos.completadas)
    }

    @Test
    fun `una respuesta que llega con otra generacion de sesion se descarta sin ejecutar completar`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.generacion = 2
        e.ejecutor.correrLaRed()
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
        assertEquals(0, pasos.completadas)
    }

    @Test
    fun `si la cuenta se cierra entre la llegada y la consulta tampoco se ejecuta completar`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed() // llega a tiempo
        e.cuentaAbierta = false // y luego se cierra la cuenta
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
        assertEquals(0, pasos.completadas)
    }

    @Test
    fun `si la generacion cambia entre la llegada y la consulta tampoco se ejecuta completar`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed()
        e.generacion = 3
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
        assertEquals(0, pasos.completadas)
    }

    @Test
    fun `descartar todo borra las tareas y lo que llegue despues se ignora`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        tareas.descartarTodo()
        e.ejecutor.correrLaRed()
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
        assertEquals(0, pasos.completadas)
    }

    @Test
    fun `una tarea ya terminada tambien desaparece al descartar todo`() {
        val e = Escenario()
        val tareas = montar(e, PasosFalsos(e.ejecutor))
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed()
        assertTrue(tareas.consultar(id) is TareasDelAsistente.Estado.Lista)
        tareas.descartarTodo()
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
    }

    // ---- límites e identificadores ---------------------------------------------------------------------------------------------

    @Test
    fun `una tarea caduca a los diez minutos`() {
        val e = Escenario()
        val tareas = montar(e, PasosFalsos(e.ejecutor))
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed()
        e.reloj.ahora = e.reloj.ahora.plus(Duration.ofMinutes(9)).plusSeconds(59)
        assertTrue(tareas.consultar(id) is TareasDelAsistente.Estado.Lista)
        e.reloj.ahora = e.reloj.ahora.plusSeconds(2)
        assertTrue(tareas.consultar(id) === TareasDelAsistente.Estado.NoExiste)
    }

    @Test
    fun `hay como maximo veinte tareas por cuenta y se descartan las mas antiguas`() {
        val e = Escenario()
        val tareas = montar(e, PasosFalsos(e.ejecutor), maximo = 20)
        val ids = (1..21).map { val id = enCurso(tareas.iniciar("x")); e.ejecutor.correrLaRed(); id }
        assertTrue("la primera se descartó", tareas.consultar(ids.first()) === TareasDelAsistente.Estado.NoExiste)
        assertTrue("la ultima sigue", tareas.consultar(ids.last()) is TareasDelAsistente.Estado.Lista)
        assertTrue("la segunda sigue", tareas.consultar(ids[1]) is TareasDelAsistente.Estado.Lista)
    }

    @Test
    fun `un identificador desconocido no existe y los de la implementacion real son UUID distintos`() {
        val e = Escenario()
        val pasos = PasosFalsos(e.ejecutor)
        val tareas = TareasDelAsistente(pasos, e.ejecutor, e.reloj, vigente = { true }, generacion = { 1 }, maximo = 100)
        assertTrue(tareas.consultar("no-existe") === TareasDelAsistente.Estado.NoExiste)
        val ids = (1..40).map { val id = enCurso(tareas.iniciar("x")); e.ejecutor.correrLaRed(); id }
        assertEquals(40, ids.toSet().size)
        for (id in ids) assertTrue(id, Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matches(id))
    }

    @Test
    fun `una tarea terminada ya no guarda la extraccion con los importes reales`() {
        val e = Escenario()
        val real = ResultadoExtraccion.Enmascarada("¿Puedo gastar {IMPORTE_1}?", mapOf("{IMPORTE_1}" to BigDecimal("5000")))
        val pasos = PasosFalsos(e.ejecutor)
        pasos.preparar = { Preparacion.AlProxy(real) }
        val tareas = montar(e, pasos)
        val id = enCurso(tareas.iniciar("x"))
        e.ejecutor.correrLaRed()
        tareas.consultar(id)
        // Si el objeto sigue referenciado dentro de la tarea, esta prueba no puede verlo directamente: se comprueba por reflexion el campo.
        val tareasInternas = TareasDelAsistente::class.java.getDeclaredField("tareas").also { it.isAccessible = true }.get(tareas) as Map<*, *>
        val tarea = tareasInternas[id]!!
        val campo = tarea.javaClass.getDeclaredField("extraccion").also { it.isAccessible = true }
        assertEquals(null, campo.get(tarea))
    }

    // ---- privacidad sobre el flujo preparar -> red -> completar -----------------------------------------------------------------

    /** Cliente falso que anota lo que RECIBE el «proxy». */
    private class ClienteCapturador(val respuesta: RespuestaDelProxy) : ClienteDelProxy {
        val enviados = mutableListOf<String>()
        override fun consultar(preguntaEnmascarada: String): RespuestaDelProxy {
            enviados += preguntaEnmascarada
            return respuesta
        }
    }

    @Test
    fun `ningun importe real sale del telefono en 30 preguntas sobre el flujo preparar red completar`() {
        val reloj = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC)
        val posicion = PosicionPatrimonial(
            BigDecimal("100000"), BigDecimal("40000"), BigDecimal("20000"), BigDecimal("30000"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
        )
        val asistente = AsistenteGuiado(HerramientasDeLectura(ResolutorDeFechas(reloj, ZoneId.of("America/Mazatlan")), SimuladorDeGasto(), { error("sin historial") }) { posicion }, PlantillasDeRespuesta())
        val formatos = listOf("5000", "5,000", "\$5000", "\$5,000", "5k")
        val plantillas = listOf(
            // La propuesta simulada dice siempre «2 meses»: el teléfono calcula el mes que dice la pregunta.
            "¿Puedo gastar %s dentro de 2 meses?" to EnMeses(2),
            "Quiero gastar %s este mes, ¿qué pasa?" to EnMeses(0),
            "¿Qué pasa si gasto %s en marzo de 2027?" to MesCalendario(2027, 3),
            "Si gasto %s dentro de 6 meses, ¿cómo quedo?" to EnMeses(6),
            "¿Me alcanza para %s dentro de 3 meses?" to EnMeses(3),
            "Simula un gasto de %s para diciembre de 2026" to MesCalendario(2026, 12),
        )
        val aviso = object : AvisosDelAsistente by AvisosProvisionales {}
        var n = 0
        for (formato in formatos) {
            for ((plantilla, dicho) in plantillas) {
                val ejecutor = EjecutorManual()
                val cliente = ClienteCapturador(RespuestaDelProxy.Propuesta("simular_gasto", mapOf("importe" to "{IMPORTE_1}", "meses" to "2"), 19, 5))
                val pasos = OrquestadorDeConsulta(ExtractorDeImportes(), InterpreteDeLlamadaPropuesta(), asistente, aviso, cliente)
                val tareas = TareasDelAsistente(pasos, ejecutor, reloj, vigente = { true }, generacion = { 1 })
                val id = enCurso(tareas.iniciar(plantilla.format(formato)))
                ejecutor.correrLaRed()
                val r = tareas.consultar(id) as TareasDelAsistente.Estado.Lista
                n++
                val enviado = cliente.enviados.single()
                assertTrue(enviado, enviado.contains("{IMPORTE_1}"))
                assertFalse("el importe $formato salió en: $enviado", enviado.contains(formato))
                assertFalse(enviado, enviado.contains('$'))
                assertFalse(enviado, enviado.contains("5000") || enviado.contains("5,000"))
                assertEquals(asistente.simularGasto(BigDecimal(5000), dicho), r.resultado.respuesta)
                assertNotEquals(ModoDeRespuesta.LOCAL, r.resultado.modo)
            }
        }
        assertEquals(30, n)
    }
}
