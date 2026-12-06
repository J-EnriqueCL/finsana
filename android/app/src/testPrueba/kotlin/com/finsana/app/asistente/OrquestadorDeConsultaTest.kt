package com.finsana.app.asistente

import com.finsana.finanzas.domain.AsistenteGuiado
import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import com.finsana.finanzas.domain.ExtractorDeImportes
import com.finsana.finanzas.domain.FuenteDeHistorial
import com.finsana.finanzas.domain.FuenteDePosicionActual
import com.finsana.finanzas.domain.HistorialParaProyeccion
import com.finsana.finanzas.domain.MesDeHistorial
import com.finsana.finanzas.domain.HerramientasDeLectura
import com.finsana.finanzas.domain.InterpreteDeLlamadaPropuesta
import com.finsana.finanzas.domain.MotivoCuotaAgotada
import com.finsana.finanzas.domain.MotivoRechazoMensaje
import com.finsana.finanzas.domain.PlantillasDeRespuesta
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ResolutorDeFechas
import com.finsana.finanzas.domain.ResultadoExtraccion
import com.finsana.finanzas.domain.SimuladorDeGasto
import com.finsana.finanzas.domain.TextoDeRespuesta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Bloque 4.1: el orquestador de una pregunta, con las piezas REALES del núcleo y un cliente del proxy FALSO (sin red, sin Android).
 * Cada fila de la tabla de `docs/asistente-chat-etapa4.md` §3.B tiene aquí al menos una prueba. Los textos son provisionales: las pruebas comparan contra
 * lo que producen las mismas plantillas, no contra frases fijas.
 */
class OrquestadorDeConsultaTest {

    private val reloj = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC)
    private val posicion = PosicionPatrimonial(
        activosTotales = BigDecimal("100000"),
        activosLiquidos = BigDecimal("40000"),
        inversiones = BigDecimal("20000"),
        reservaEmergencia = BigDecimal("30000"),
        saldoDeudas = BigDecimal.ZERO,
        pasivosRegistrados = BigDecimal.ZERO,
        cuotasPrevistas = BigDecimal.ZERO,
    )

    private fun asistenteCon(historial: FuenteDeHistorial = FuenteDeHistorial { error("sin historial") }, fuente: FuenteDePosicionActual) = AsistenteGuiado(
        HerramientasDeLectura(ResolutorDeFechas(reloj, ZoneId.of("America/Mazatlan")), SimuladorDeGasto(), historial, fuente),
        PlantillasDeRespuesta(),
    )

    private val asistente = asistenteCon { posicion }

    /** Textos falsos y distintos entre sí, para saber de cuál vino cada respuesta. */
    private val avisos = object : AvisosDelAsistente {
        private fun t(s: String) = TextoDeRespuesta(listOf(s), emptyList(), "descargo")
        override fun sesionVencida() = t("AVISO_SESION")
        override fun sinConexion() = t("AVISO_SIN_CONEXION")
        override fun servicioNoDisponible() = t("AVISO_SERVICIO")
        override fun limiteDeUso() = t("AVISO_LIMITE")
        override fun caracteresNoPermitidos() = t("AVISO_CARACTERES")
    }

    private class ClienteFalso(var respuesta: () -> RespuestaDelProxy) : ClienteDelProxy {
        val enviados = mutableListOf<String>()
        override fun consultar(preguntaEnmascarada: String): RespuestaDelProxy {
            enviados += preguntaEnmascarada
            return respuesta()
        }
    }

    private fun orquestador(cliente: ClienteDelProxy, a: AsistenteGuiado = asistente) =
        OrquestadorDeConsulta(ExtractorDeImportes(), InterpreteDeLlamadaPropuesta(), a, avisos, cliente)

    private fun propuesta(herramienta: String, vararg p: Pair<String, String>, consultas: Int? = 19, fallos: Int? = 5) =
        RespuestaDelProxy.Propuesta(herramienta, mapOf(*p), consultas, fallos)

    private val gasto2Meses = propuesta("simular_gasto", "importe" to "{IMPORTE_1}", "meses" to "2")

    // ---- 200: propuestas del modelo ------------------------------------------------------------------------------------

    @Test
    fun `simular un gasto usa el importe REAL del telefono y manda al proxy solo el marcador`() {
        val cliente = ClienteFalso { gasto2Meses }
        val r = orquestador(cliente).consultar("¿Puedo gastar 5,000 dentro de 2 meses?")
        assertEquals(listOf("¿Puedo gastar {IMPORTE_1} dentro de 2 meses?"), cliente.enviados)
        assertEquals(ModoDeRespuesta.MODELO, r.modo)
        assertNull(r.aviso)
        assertEquals(asistente.simularGasto(BigDecimal(5000), EnMeses(2)), r.respuesta)
        assertEquals(19, r.consultasRestantes)
        assertEquals(5, r.fallosRestantes)
    }

    @Test
    fun `una fecha de calendario llega como anio y mes y se resuelve con el reloj del telefono`() {
        val cliente = ClienteFalso { propuesta("simular_gasto", "importe" to "{IMPORTE_1}", "anio" to "2027", "mes" to "3") }
        val r = orquestador(cliente).consultar("¿Qué pasa si gasto 5000 en marzo de 2027?")
        assertEquals(asistente.simularGasto(BigDecimal(5000), MesCalendario(2027, 3)), r.respuesta)
        assertNull(r.aviso)
    }

    @Test
    fun `resolver una fecha no necesita importes`() {
        val cliente = ClienteFalso { propuesta("resolver_fecha", "meses" to "3") }
        val r = orquestador(cliente).consultar("¿Qué mes es dentro de 3 meses?")
        assertEquals(listOf("¿Qué mes es dentro de 3 meses?"), cliente.enviados)
        assertEquals(asistente.resolverFecha(EnMeses(3)), r.respuesta)
    }

    @Test
    fun `un mes pasado lo explica el resolutor del telefono, no el proxy`() {
        val cliente = ClienteFalso { propuesta("simular_gasto", "importe" to "{IMPORTE_1}", "anio" to "2026", "mes" to "10") }
        val r = orquestador(cliente).consultar("¿Puedo gastar 5000 en octubre de 2026?")
        assertEquals(asistente.simularGasto(BigDecimal(5000), MesCalendario(2026, 10)), r.respuesta)
        assertNull(r.aviso)
    }

    /** Tres meses cerrados ficticios, para que la pregunta escrita llegue hasta una proyección. */
    private val historialDeTresMeses = FuenteDeHistorial { actual ->
        fun mes(m: YearMonth, ingresos: String) = MesDeHistorial(m, BigDecimal(ingresos), emptyMap(), BigDecimal.ZERO)
        HistorialParaProyeccion(
            posicion, LocalDate.of(2026, 11, 20), (3 downTo 1).map { mes(actual.minusMonths(it.toLong()), "10000") }, emptyList(), mes(actual, "0"),
        )
    }

    @Test
    fun `una pregunta escrita sobre un viaje llega a la proyeccion y pide el costo`() {
        val a = asistenteCon(historialDeTresMeses) { posicion }
        val cliente = ClienteFalso { propuesta("viabilidad_gasto", "meses" to "1") }
        val r = orquestador(cliente, a).consultar("¿es posible viajar a Miami el mes que entra?")
        assertEquals(listOf("¿es posible viajar a Miami el mes que entra?"), cliente.enviados)
        assertEquals(a.viabilidadDeGasto(null, EnMeses(1)), r.respuesta)
        assertEquals(YearMonth.of(2026, 12), r.respuesta.pideCosto)
        assertNull(r.aviso)
    }

    @Test
    fun `viabilidad con costo escrito usa el importe REAL y manda solo el marcador`() {
        val a = asistenteCon(historialDeTresMeses) { posicion }
        val cliente = ClienteFalso { propuesta("viabilidad_gasto", "importe" to "{IMPORTE_1}", "meses" to "1") }
        val r = orquestador(cliente, a).consultar("¿Es posible un viaje de 5,000 el mes que entra?")
        assertEquals(listOf("¿Es posible un viaje de {IMPORTE_1} el mes que entra?"), cliente.enviados)
        assertEquals(a.viabilidadDeGasto(BigDecimal(5000), EnMeses(1)), r.respuesta)
        assertNull(r.respuesta.pideCosto)
    }

    @Test
    fun `fuera de lista del modelo da la plantilla de fuera de lista, con su aviso`() {
        val cliente = ClienteFalso { propuesta("fuera_de_lista") }
        val r = orquestador(cliente).consultar("¿Cómo está el clima hoy?")
        assertEquals(asistente.fueraDeLista(), r.respuesta)
        assertEquals(AvisoDelAsistente.FUERA_DE_LISTA, r.aviso)
        assertEquals(ModoDeRespuesta.MODELO, r.modo)
    }

    @Test
    fun `una herramienta desconocida o un marcador inexistente se rechazan en el telefono`() {
        for (p in listOf(
            propuesta("borrar_todo"),
            propuesta("simular_gasto", "importe" to "{IMPORTE_9}", "meses" to "2"), // el modelo inventó el marcador
            propuesta("simular_gasto", "importe" to "{IMPORTE_1}", "meses" to "2", "extra" to "x"),
            propuesta("simular_gasto", "importe" to "5000", "meses" to "2"), // una cifra en lugar de un marcador
        )) {
            val r = orquestador(ClienteFalso { p }).consultar("¿Puedo gastar 5000 dentro de 2 meses?")
            assertEquals(AvisoDelAsistente.RESPUESTA_INVALIDA, r.aviso)
            assertEquals(asistente.respuestaInvalidaDelModelo(), r.respuesta)
        }
    }

    @Test
    fun `sin saldos declarados la simulacion lo dice y no inventa ceros`() {
        val sinSaldos = asistenteCon { null }
        val r = orquestador(ClienteFalso { gasto2Meses }, sinSaldos).consultar("¿Puedo gastar 5000 dentro de 2 meses?")
        assertEquals(sinSaldos.simularGasto(BigDecimal(5000), EnMeses(2)), r.respuesta)
        assertNotEquals(asistente.simularGasto(BigDecimal(5000), EnMeses(2)), r.respuesta)
    }

    // ---- Rechazos en el teléfono: NO se llama al proxy ------------------------------------------------------------------

    @Test
    fun `los mensajes que no se pueden enviar se rechazan en el telefono y no llaman al proxy`() {
        val casos = mapOf(
            "" to MotivoRechazoMensaje.MENSAJE_VACIO,
            "   " to MotivoRechazoMensaje.MENSAJE_VACIO,
            "x".repeat(501) to MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO,
            "¿Puedo gastar {IMPORTE_1} este mes?" to MotivoRechazoMensaje.MARCADOR_EN_TEXTO,
            "Quiero gastar cinco mil pesos" to MotivoRechazoMensaje.IMPORTE_CON_PALABRAS,
        )
        for ((texto, motivo) in casos) {
            val cliente = ClienteFalso { error("no debe llamarse") }
            val r = orquestador(cliente).consultar(texto)
            assertTrue("se llamó al proxy con «${texto.take(20)}»", cliente.enviados.isEmpty())
            assertEquals(AvisoDelAsistente.MENSAJE_RECHAZADO, r.aviso)
            assertEquals(ModoDeRespuesta.LOCAL, r.modo)
            assertEquals(asistente.mensajeRechazado(motivo), r.respuesta)
            assertNull(r.consultasRestantes)
        }
    }

    @Test
    fun `un formato de importe fuera de la lista tambien se rechaza sin llamar al proxy`() {
        for (texto in listOf("¿Puedo gastar 5 000 dentro de 2 meses?", "¿Puedo gastar 5.000 dentro de 2 meses?", "¿Puedo gastar $5k dentro de 2 meses?", "¿Puedo gastar 5K dentro de 2 meses?")) {
            val esperado = (ExtractorDeImportes().enmascarar(texto) as ResultadoExtraccion.Rechazada).motivo
            val cliente = ClienteFalso { error("no debe llamarse") }
            val r = orquestador(cliente).consultar(texto)
            assertTrue(texto, cliente.enviados.isEmpty())
            assertEquals(asistente.mensajeRechazado(esperado), r.respuesta)
        }
    }

    // ---- 422 ------------------------------------------------------------------------------------------------------------

    @Test
    fun `cada motivo del 422 del proxy se traduce a un texto y no cuenta como respuesta del modelo`() {
        val esperado = mapOf(
            MotivoPreguntaDelProxy.NO_ES_TEXTO to asistente.mensajeRechazado(MotivoRechazoMensaje.MENSAJE_VACIO),
            MotivoPreguntaDelProxy.VACIA to asistente.mensajeRechazado(MotivoRechazoMensaje.MENSAJE_VACIO),
            MotivoPreguntaDelProxy.DEMASIADO_LARGA to asistente.mensajeRechazado(MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO),
            MotivoPreguntaDelProxy.LLAVES_NO_PERMITIDAS to asistente.mensajeRechazado(MotivoRechazoMensaje.MARCADOR_EN_TEXTO),
            MotivoPreguntaDelProxy.CONTIENE_IMPORTE to asistente.mensajeRechazado(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO),
            MotivoPreguntaDelProxy.CARACTERES_NO_PERMITIDOS to avisos.caracteresNoPermitidos(),
        )
        assertEquals(MotivoPreguntaDelProxy.entries.toSet(), esperado.keys) // ninguno sin cubrir
        for ((motivo, texto) in esperado) {
            val r = orquestador(ClienteFalso { RespuestaDelProxy.PreguntaInvalida(motivo) }).consultar("¿Qué mes es dentro de 3 meses?")
            assertEquals(motivo.name, AvisoDelAsistente.MENSAJE_RECHAZADO, r.aviso)
            assertEquals(motivo.name, texto, r.respuesta)
            assertEquals(ModoDeRespuesta.LOCAL, r.modo)
        }
    }

    // ---- 429, 503, 502, 500, 401, sin red --------------------------------------------------------------------------------

    @Test
    fun `cuota agotada da el texto de cuota y pasa a modo local`() {
        for ((motivo, aviso) in mapOf(MotivoCuotaAgotada.CONSULTAS to AvisoDelAsistente.CUOTA_CONSULTAS, MotivoCuotaAgotada.FALLOS to AvisoDelAsistente.CUOTA_FALLOS)) {
            val r = orquestador(ClienteFalso { RespuestaDelProxy.CuotaAgotada(motivo) }).consultar("¿Qué mes es dentro de 3 meses?")
            assertEquals(aviso, r.aviso)
            assertEquals(ModoDeRespuesta.LOCAL, r.modo)
            assertEquals(asistente.cuotaAgotada(motivo), r.respuesta)
            assertNull(r.consultasRestantes)
            assertNull(r.fallosRestantes)
        }
    }

    @Test
    fun `servicio no disponible, sesion vencida y sin red tienen su aviso y su texto`() {
        val casos = listOf(
            Triple(RespuestaDelProxy.ServicioNoDisponible("PROVEEDOR_SATURADO"), AvisoDelAsistente.SERVICIO_NO_DISPONIBLE, avisos.limiteDeUso()),
            // Un 429 que no viene del proveedor (la plataforma) conserva el aviso genérico.
            Triple(RespuestaDelProxy.ServicioNoDisponible("HTTP_429"), AvisoDelAsistente.SERVICIO_NO_DISPONIBLE, avisos.servicioNoDisponible()),
            Triple(RespuestaDelProxy.ServicioNoDisponible("FALLO_DEL_PROVEEDOR"), AvisoDelAsistente.SERVICIO_NO_DISPONIBLE, avisos.servicioNoDisponible()),
            Triple(RespuestaDelProxy.ServicioNoDisponible("ERROR_INTERNO"), AvisoDelAsistente.SERVICIO_NO_DISPONIBLE, avisos.servicioNoDisponible()),
            Triple(RespuestaDelProxy.SesionVencida, AvisoDelAsistente.SESION, avisos.sesionVencida()),
            Triple(RespuestaDelProxy.SinRed, AvisoDelAsistente.SIN_RED, avisos.sinConexion()),
        )
        for ((respuesta, aviso, texto) in casos) {
            val r = orquestador(ClienteFalso { respuesta }).consultar("¿Qué mes es dentro de 3 meses?")
            assertEquals(respuesta.toString(), aviso, r.aviso)
            assertEquals(texto, r.respuesta)
            assertEquals(ModoDeRespuesta.LOCAL, r.modo)
        }
    }

    @Test
    fun `una excepcion del cliente se convierte en servicio no disponible sin filtrar su mensaje`() {
        val secreto = "TEXTO_DE_LA_PREGUNTA_QUE_NO_DEBE_SALIR"
        val r = orquestador(ClienteFalso { throw IllegalStateException(secreto) }).consultar("¿Qué mes es dentro de 3 meses?")
        assertEquals(AvisoDelAsistente.SERVICIO_NO_DISPONIBLE, r.aviso)
        assertEquals(avisos.servicioNoDisponible(), r.respuesta)
        assertFalse(r.toString().contains(secreto))
    }

    // ---- Privacidad ---------------------------------------------------------------------------------------------------------

    @Test
    fun `ningun importe real sale del telefono en 30 preguntas con los 5 formatos`() {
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
        var n = 0
        for (formato in formatos) {
            for ((plantilla, dicho) in plantillas) {
                val cliente = ClienteFalso { gasto2Meses }
                val r = orquestador(cliente).consultar(plantilla.format(formato))
                n++
                assertEquals("«${plantilla.format(formato)}» no llegó al proxy", 1, cliente.enviados.size)
                val enviado = cliente.enviados.single()
                assertTrue(enviado, enviado.contains("{IMPORTE_1}"))
                assertFalse("el importe $formato salió en: $enviado", enviado.contains(formato))
                assertFalse(enviado, enviado.contains('$'))
                assertFalse(enviado, enviado.contains("5000") || enviado.contains("5,000"))
                assertEquals(asistente.simularGasto(BigDecimal(5000), dicho), r.respuesta)
            }
        }
        assertEquals(30, n)
    }

    @Test
    fun `una pregunta sin importes sale tal cual y los numeros de fecha no se enmascaran`() {
        val cliente = ClienteFalso { propuesta("resolver_fecha", "meses" to "12") }
        orquestador(cliente).consultar("¿Qué mes es dentro de 12 meses?")
        assertEquals(listOf("¿Qué mes es dentro de 12 meses?"), cliente.enviados)
    }

    // ---- bloque 4.3: los tres pasos por separado -------------------------------------------------------------------------------

    @Test
    fun `preparar rechaza en local sin llamar al cliente y prepara para el proxy lo demas`() {
        val cliente = ClienteFalso { error("no debe llamarse") }
        val o = orquestador(cliente)
        val local = o.preparar("Quiero gastar cinco mil pesos") as Preparacion.Local
        assertEquals(AvisoDelAsistente.MENSAJE_RECHAZADO, local.resultado.aviso)
        val alProxy = o.preparar("¿Puedo gastar 5,000 dentro de 2 meses?") as Preparacion.AlProxy
        assertEquals("¿Puedo gastar {IMPORTE_1} dentro de 2 meses?", alProxy.extraccion.textoSeguro)
        assertTrue("preparar no llama al cliente", cliente.enviados.isEmpty())
    }

    @Test
    fun `consultarProxy solo llama al cliente con el texto seguro y convierte una excepcion en servicio no disponible`() {
        val o = orquestador(ClienteFalso { gasto2Meses })
        val e = (o.preparar("¿Puedo gastar 5,000 dentro de 2 meses?") as Preparacion.AlProxy).extraccion
        assertEquals(gasto2Meses, o.consultarProxy(e))
        val roto = orquestador(ClienteFalso { throw IllegalStateException("TEXTO_QUE_NO_DEBE_SALIR") })
        assertEquals(RespuestaDelProxy.ServicioNoDisponible("CLIENTE_ERROR"), roto.consultarProxy(e))
    }

    @Test
    fun `completar usa el importe real que guardo preparar y es lo mismo que consultar de una vez`() {
        val cliente = ClienteFalso { gasto2Meses }
        val o = orquestador(cliente)
        val e = (o.preparar("¿Puedo gastar 5,000 dentro de 2 meses?") as Preparacion.AlProxy).extraccion
        val porPasos = o.completar(e, o.consultarProxy(e))
        assertEquals(asistente.simularGasto(BigDecimal(5000), EnMeses(2)), porPasos.respuesta)
        assertEquals(porPasos, orquestador(ClienteFalso { gasto2Meses }).consultar("¿Puedo gastar 5,000 dentro de 2 meses?"))
    }

    @Test
    fun `completar convierte cada respuesta del proxy que no es propuesta en su aviso sin tocar el cliente`() {
        val cliente = ClienteFalso { error("no debe llamarse") }
        val o = orquestador(cliente)
        val e = (o.preparar("¿Qué mes es dentro de 3 meses?") as Preparacion.AlProxy).extraccion
        assertEquals(AvisoDelAsistente.CUOTA_FALLOS, o.completar(e, RespuestaDelProxy.CuotaAgotada(MotivoCuotaAgotada.FALLOS)).aviso)
        assertEquals(AvisoDelAsistente.SESION, o.completar(e, RespuestaDelProxy.SesionVencida).aviso)
        assertEquals(AvisoDelAsistente.SIN_RED, o.completar(e, RespuestaDelProxy.SinRed).aviso)
        assertEquals(AvisoDelAsistente.SERVICIO_NO_DISPONIBLE, o.completar(e, RespuestaDelProxy.ServicioNoDisponible("X")).aviso)
        assertTrue(cliente.enviados.isEmpty())
    }
}
