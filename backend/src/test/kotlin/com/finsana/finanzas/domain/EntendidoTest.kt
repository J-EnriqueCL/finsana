package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.posicion
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** «Entendí…»: el mes lo calcula el teléfono con lo que dice la pregunta, y se muestran siempre el importe y el mes. */
class EntendidoTest {

    private val reloj = Clock.fixed(Instant.parse("2026-12-05T18:00:00Z"), ZoneOffset.UTC) // hoy: 5 de diciembre de 2026
    private val zona = ZoneId.of("America/Mazatlan")
    private val extractor = ExtractorDeImportes(reloj, zona)
    private val historial = FuenteDeHistorial { actual ->
        fun mes(atras: Long, ingresos: String) = MesDeHistorial(actual.minusMonths(atras), bd(ingresos), emptyMap(), bd("0"))
        HistorialParaProyeccion(posicion(), LocalDate.of(2026, 12, 1), listOf(mes(3, "10000"), mes(2, "10000"), mes(1, "10000")), emptyList(), mes(0, "0"))
    }
    private val asistente = AsistenteGuiado(
        HerramientasDeLectura(ResolutorDeFechas(reloj, zona), SimuladorDeGasto(), historial, { posicion() }), PlantillasDeRespuesta(),
    )

    private fun extraer(pregunta: String) = extractor.enmascarar(pregunta) as ResultadoExtraccion.Enmascarada

    private fun viabilidad(pregunta: String, importe: String? = null, propuesta: ExpresionDeFecha = EnMeses(0)) =
        asistente.entender(SolicitudDeHerramienta.ViabilidadDeGasto(importe?.let(::bd), propuesta), extraer(pregunta))

    private fun simular(pregunta: String, importe: String, propuesta: ExpresionDeFecha = EnMeses(0)) =
        asistente.entender(SolicitudDeHerramienta.SimularGasto(bd(importe), propuesta), extraer(pregunta))

    private fun fecha(pregunta: String, propuesta: ExpresionDeFecha) =
        asistente.entender(SolicitudDeHerramienta.ResolverFecha(propuesta), extraer(pregunta))

    private fun lineas(r: RespuestaEntendida) = assertNotNull(r.entendido, "debía haber «Entendí»").lineas

    @Test
    fun `reconocer da la fecha y las palabras tal como se escribieron`() {
        assertEquals(
            listOf(FechaReconocida(EnMeses(2), "Dentro de DOS meses", FormaDeFecha.CANTIDAD_DE_MESES)),
            ReconocedorDeFecha.reconocer("¿Puedo viajar Dentro de DOS meses?"),
        )
        assertEquals(listOf(FechaReconocida(EnMeses(0), "este mes", FormaDeFecha.ESTE_MES)), ReconocedorDeFecha.reconocer("¿cabe este mes?"))
        assertEquals(listOf(FechaReconocida(EnMeses(1), "el próximo mes", FormaDeFecha.MES_SIGUIENTE)).map { it.expresion to it.forma },
            ReconocedorDeFecha.reconocer("¿y el próximo mes?").map { it.expresion to it.forma })
        assertEquals(listOf(FechaReconocida(MesCalendario(2027, 3), "Marzo del 2027", FormaDeFecha.MES_Y_ANIO)), ReconocedorDeFecha.reconocer("¿Y en Marzo del 2027?"))
        assertEquals(listOf(EnMeses(0), EnMeses(24)), ReconocedorDeFecha.reconocer("gano este mes, ¿puedo viajar en veinticuatro meses?").map { it.expresion })
        assertEquals(emptyList(), ReconocedorDeFecha.reconocer("¿Es posible viajar a Miami?"))
    }

    @Test
    fun `el mes lo calcula el telefono aunque la propuesta diga otro`() {
        val r = viabilidad("¿Puedo gastar 5,000 dentro de 2 meses?", "5000", EnMeses(3))
        assertEquals(asistente.viabilidadDeGasto(bd("5000"), EnMeses(2)), r.respuesta)
        assertEquals(YearMonth.of(2027, 2), r.entendido?.mes)
        assertEquals(
            listOf("Entendí: ver si cabe un gasto de $5,000.00 en febrero de 2027.", "Mes: escribiste «dentro de 2 meses»; contado desde diciembre de 2026."),
            lineas(r),
        )
    }

    @Test
    fun `viabilidad sin costo dice que no se indico el importe y el bloque va tras la pregunta del costo`() {
        val r = viabilidad("¿Es posible viajar a Miami el mes que entra?", null, EnMeses(1))
        assertEquals(
            listOf("Entendí: ver cuánto hay disponible para un gasto en enero de 2027. Importe: no lo indicaste.", "Mes: escribiste «el mes que entra»."),
            lineas(r),
        )
        assertEquals(r.respuesta.lineas.indexOfFirst { it.startsWith("¿") } + 1, r.entendido?.despuesDe)
    }

    @Test
    fun `con costo el bloque va tras la advertencia, y al simular tras la primera linea`() {
        assertEquals(2, viabilidad("¿Cabe un viaje de 5,000 en marzo de 2027?", "5000").entendido?.despuesDe)
        val s = simular("¿Qué pasa si gasto 5,000 en enero de 2028?", "5000")
        assertEquals(1, s.entendido?.despuesDe)
        assertEquals(listOf("Entendí: simular un gasto de $5,000.00 en enero de 2028.", "Mes: escribiste «enero de 2028»."), lineas(s))
    }

    @Test
    fun `una pregunta de fecha muestra el mes y dice que no hay importe`() {
        val r = fecha("¿Qué mes es dentro de 3 meses?", EnMeses(2))
        assertEquals(asistente.resolverFecha(EnMeses(3)), r.respuesta)
        assertEquals(
            listOf("Entendí: saber qué mes es dentro de 3 meses: marzo de 2027. Importe: ninguno.", "Mes: escribiste «dentro de 3 meses»; contado desde diciembre de 2026."),
            lineas(r),
        )
        assertEquals("Entendí: revisar la fecha marzo de 2027. Importe: ninguno.", lineas(fecha("¿Cuánto falta para marzo de 2027?", MesCalendario(2027, 3)))[0])
        // Una forma que el telefono no reconoce: se usa la propuesta y no se atribuye a la persona.
        assertEquals(listOf("Entendí: saber qué mes es dentro de 1 mes: enero de 2027. Importe: ninguno."), lineas(fecha("¿Qué mes viene luego?", EnMeses(1))))
    }

    @Test
    fun `una fecha que no se puede calcular muestra igual el mes pedido`() {
        val r = simular("¿Qué pasa si gasto 5,000 dentro de 30 meses?", "5000")
        assertEquals(asistente.simularGasto(bd("5000"), EnMeses(30)), r.respuesta)
        assertEquals("Entendí: simular un gasto de $5,000.00 en junio de 2029.", lineas(r)[0])
    }

    @Test
    fun `sin fecha se pregunta el mes, con tres botones calculados y sin calcular nada`() {
        val r = viabilidad("¿Puedo gastar 10000 en un viaje?", "10000", EnMeses(0))
        assertEquals(asistente.faltaFecha(), r.respuesta)
        assertEquals(listOf("¿Para qué mes es?"), r.respuesta.lineas)
        val e = assertNotNull(r.entendido)
        assertNull(e.mes)
        assertEquals(bd("10000"), e.importe)
        assertEquals(1, e.despuesDe)
        assertEquals(listOf("Entendí: ver si cabe un gasto de $10,000.00. Mes: falta. Elegirlo no gasta otra consulta."), e.lineas)
        assertEquals(
            listOf(
                OpcionDeMes("Este mes · diciembre de 2026", YearMonth.of(2026, 12)),
                OpcionDeMes("El mes que entra · enero de 2027", YearMonth.of(2027, 1)),
                OpcionDeMes("En 2 meses · febrero de 2027", YearMonth.of(2027, 2)),
            ),
            e.opcionesDeMes,
        )
        assertEquals("Entendí: simular un gasto de $5,000.00. Mes: falta. Elegirlo no gasta otra consulta.", lineas(simular("¿Qué pasa si gasto 5000?", "5000"))[0])
        assertEquals(
            "Entendí: ver cuánto hay disponible para un gasto. Importe: no lo indicaste. Mes: falta. Elegirlo no gasta otra consulta.",
            lineas(viabilidad("¿Es posible viajar a Miami?"))[0],
        )
    }

    @Test
    fun `dos meses distintos en la pregunta no se calculan, y el mismo dicho dos veces si`() {
        val dos = simular("Este mes gané bien, ¿qué pasa si gasto 5,000 dentro de 3 meses?", "5000", EnMeses(3))
        assertNull(assertNotNull(dos.entendido).mes)
        assertEquals("Tu pregunta menciona más de un mes.", lineas(dos)[1])
        val mismo = simular("¿Qué pasa si gasto 5,000 el mes que entra, en enero de 2027?", "5000")
        assertEquals(YearMonth.of(2027, 1), mismo.entendido?.mes)
    }

    @Test
    fun `dice cuando habia mas importes o uno que no se uso`() {
        assertEquals(
            "Tu pregunta tenía 2 importes; usé $5,000.00.",
            lineas(simular("Tengo 900 y quiero gastar 5,000 este mes", "5000"))[2],
        )
        assertEquals("Escribiste un importe que no usé.", lineas(viabilidad("¿Me alcanza para un viaje de 5,000 este mes?", null))[2])
        assertEquals("Escribiste un importe que no usé.", lineas(fecha("Con 500, ¿qué mes es dentro de 3 meses?", EnMeses(3)))[2])
    }

    @Test
    fun `explica como indicar dinero cuando un numero se leyo como anio`() {
        val ayuda = "Para indicar dinero, escribe «pesos» o $ (por ejemplo, «2027 pesos» o «$2027»); sin eso, un número como 2027 puede leerse como año."
        assertEquals(ayuda, lineas(viabilidad("Este mes, ¿me alcanza para 2027?")).last())
        assertEquals(false, ayuda in lineas(viabilidad("¿Cabe un viaje en marzo de 2027?")))
    }

    @Test
    fun `con un mes elegido con boton se dice que lo eligio la persona`() {
        val r = asistente.entenderElegida(SolicitudDeHerramienta.SimularGasto(bd("5000"), MesCalendario(2027, 2)))
        assertEquals(asistente.simularGasto(bd("5000"), MesCalendario(2027, 2)), r.respuesta)
        assertEquals(listOf("Entendí: simular un gasto de $5,000.00 en febrero de 2027.", "Mes: lo elegiste tú."), lineas(r))
    }

    @Test
    fun `un mes propuesto que no existe no se muestra como entendido`() {
        assertNull(fecha("¿Qué mes es ese?", MesCalendario(2027, 13)).entendido)
    }
}
