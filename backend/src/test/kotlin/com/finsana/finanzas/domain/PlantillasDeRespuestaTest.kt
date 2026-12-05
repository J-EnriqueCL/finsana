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
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlantillasDeRespuestaTest {

    private val plantillas = PlantillasDeRespuesta()
    private val reloj = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC)
    private val resolutor = ResolutorDeFechas(reloj, ZoneId.of("America/Mazatlan"))

    private fun herramientas(pos: PosicionPatrimonial? = posicion()) = HerramientasDeLectura(resolutor, SimuladorDeGasto(), { error("sin historial") }) { pos }

    private fun simular(importe: String, meses: Int, pos: PosicionPatrimonial? = posicion()) =
        plantillas.redactar(herramientas(pos).ejecutar(SolicitudDeHerramienta.SimularGasto(bd(importe), EnMeses(meses))))

    private val descargo = PlantillasDeRespuesta.DESCARGO
    private val reglaSimulacion = "Es una simulación con los saldos de hoy: no es un análisis ni una recomendación."

    // ---- formato -------------------------------------------------------------------------------------------------------

    @Test
    fun `pesos con coma de miles y punto decimal`() {
        assertEquals("\$5,000.00", FormatoMexicano.pesos(bd("5000")))
        assertEquals("\$1,234,567.89", FormatoMexicano.pesos(bd("1234567.891")))
        assertEquals("\$0.00", FormatoMexicano.pesos(bd("0")))
        assertEquals("\$12.50", FormatoMexicano.pesos(bd("12.5")))
        assertEquals("\$1,000,000,000,000.00", FormatoMexicano.pesos(bd("1000000000000")))
    }

    @Test
    fun `redondeo a centavos mitad hacia arriba y sin menos cero`() {
        assertEquals("\$0.01", FormatoMexicano.pesos(bd("0.005")))
        assertEquals("\$1,000.00", FormatoMexicano.pesos(bd("999.995")))
        assertEquals("\$0.00", FormatoMexicano.pesos(bd("-0.004")))
    }

    @Test
    fun `los negativos llevan el signo antes del peso`() {
        assertEquals("-\$2,000.00", FormatoMexicano.pesos(bd("-2000")))
    }

    @Test
    fun `el formato no depende de la region del sistema`() {
        val anterior = Locale.getDefault()
        try {
            for (l in listOf(Locale.GERMANY, Locale.FRANCE, Locale("es", "ES"), Locale("ar", "EG"))) {
                Locale.setDefault(l)
                assertEquals("\$1,234,567.89", FormatoMexicano.pesos(bd("1234567.89")), l.toString())
                assertEquals("1 de enero de 2027", FormatoMexicano.fecha(LocalDate.of(2027, 1, 1)), l.toString())
            }
        } finally {
            Locale.setDefault(anterior)
        }
    }

    @Test
    fun `meses y fechas en palabras en espanol`() {
        assertEquals("enero de 2027", FormatoMexicano.mes(YearMonth.of(2027, 1)))
        assertEquals("diciembre de 2026", FormatoMexicano.mes(YearMonth.of(2026, 12)))
        assertEquals("29 de noviembre de 2026", FormatoMexicano.fecha(LocalDate.of(2026, 11, 29)))
    }

    // ---- simulación: textos exactos ------------------------------------------------------------------------------------

    @Test
    fun `gasto que deja por encima de la reserva`() {
        val t = simular("2000", 1)
        assertEquals(
            listOf(
                "Si gastas \$2,000.00 en diciembre de 2026, tus activos líquidos pasarían de \$10,000.00 a \$8,000.00.",
                "Seguirías por encima de tu reserva de emergencia (\$7,200.00).",
                reglaSimulacion,
            ),
            t.lineas,
        )
        assertEquals(SupuestoSimulacion.entries.map { it.mensaje }, t.supuestos)
        assertEquals(descargo, t.descargo)
    }

    @Test
    fun `gasto que entra en la reserva`() {
        val t = simular("3000", 1)
        assertEquals("Si gastas \$3,000.00 en diciembre de 2026, tus activos líquidos pasarían de \$10,000.00 a \$7,000.00.", t.lineas[0])
        assertEquals("Quedarías por debajo de tu reserva de emergencia (\$7,200.00): usarías \$200.00 de ella.", t.lineas[1])
    }

    @Test
    fun `gasto que deja el saldo exactamente igual a la reserva`() {
        // líquidos 10,000, reserva 7,200: un gasto de 2,800 deja 7,200. No toca la reserva (el simulador usa "menor que").
        val t = simular("2800", 1)
        assertEquals("Si gastas \$2,800.00 en diciembre de 2026, tus activos líquidos pasarían de \$10,000.00 a \$7,200.00.", t.lineas[0])
        assertEquals("Quedarías justo en el nivel de tu reserva de emergencia (\$7,200.00).", t.lineas[1])
        // Un centavo más ya es "por encima".
        assertEquals("Seguirías por encima de tu reserva de emergencia (\$7,200.00).", simular("2799.99", 1).lineas[1])
    }

    @Test
    fun `un centavo por debajo de la reserva si la toca`() {
        val t = simular("2800.01", 1)
        assertEquals("Quedarías por debajo de tu reserva de emergencia (\$7,200.00): usarías \$0.01 de ella.", t.lineas[1])
    }

    @Test
    fun `gasto mayor que lo liquido`() {
        val t = simular("12000", 1)
        assertEquals("Si gastas \$12,000.00 en diciembre de 2026, tus activos líquidos pasarían de \$10,000.00 a -\$2,000.00.", t.lineas[0])
        assertEquals("Eso es más de lo que tienes hoy en activos líquidos: te faltarían \$2,000.00.", t.lineas[1])
    }

    @Test
    fun `sin reserva marcada`() {
        val t = simular("2000", 1, posicion(reserva = "0"))
        assertEquals("No tienes una reserva de emergencia marcada; te quedarían \$8,000.00 líquidos.", t.lineas[1])
    }

    @Test
    fun `el mes en curso se dice este mes`() {
        val t = simular("2000", 0)
        assertTrue(t.lineas[0].startsWith("Si gastas \$2,000.00 este mes (noviembre de 2026), "))
    }

    @Test
    fun `mas alla de dos meses agrega un aviso fuerte y sigue dentro de cinco lineas`() {
        val t = simular("2000", 3)
        assertEquals(4, t.lineas.size)
        assertTrue(t.lineas[0].contains("en febrero de 2027"))
        assertEquals(
            "Aviso: ese mes queda a 3 meses de hoy; tus saldos de entonces pueden ser muy distintos de los actuales, " +
                "así que toma la cifra solo como referencia.",
            t.lineas[3],
        )
        assertFalse(simular("2000", 2).lineas.any { it.startsWith("Aviso") })
    }

    @Test
    fun `las cifras del texto son exactamente las de la herramienta`() {
        val montos = Regex("""-?\$[\d,]+\.\d{2}""")
        val b = simular("3000", 1).lineas.flatMap { l -> montos.findAll(l).map { it.value }.toList() }.toSet()
        assertEquals(setOf("\$3,000.00", "\$10,000.00", "\$7,000.00", "\$7,200.00", "\$200.00"), b)
        val c = simular("12000", 1).lineas.flatMap { l -> montos.findAll(l).map { it.value }.toList() }.toSet()
        assertEquals(setOf("\$12,000.00", "\$10,000.00", "-\$2,000.00", "\$2,000.00"), c)
    }

    @Test
    fun `el texto completo separa los supuestos en una lista aparte y termina con el descargo`() {
        val texto = simular("2000", 1).comoTexto()
        assertTrue("\n\nSupuestos:\n- ${SupuestoSimulacion.SALDOS_ACTUALES.mensaje}\n" in texto)
        assertTrue(texto.endsWith("\n\n$descargo"))
        // Los supuestos no están en el cuerpo.
        assertFalse(simular("2000", 1).lineas.any { l -> SupuestoSimulacion.entries.any { it.mensaje == l } })
    }

    // ---- fecha ---------------------------------------------------------------------------------------------------------

    @Test
    fun `resolver una fecha`() {
        val t = plantillas.redactar(herramientas().ejecutar(SolicitudDeHerramienta.ResolverFecha(EnMeses(2))))
        assertEquals(
            listOf(
                "Hoy es 29 de noviembre de 2026.",
                "El mes que preguntas es enero de 2027, a 2 meses de calendario de hoy.",
                "Los meses se cuentan por calendario, no por 30 días.",
            ),
            t.lineas,
        )
        assertTrue(t.supuestos.isEmpty())
    }

    @Test
    fun `fecha de este mes y de un solo mes`() {
        val hoy = plantillas.redactar(herramientas().ejecutar(SolicitudDeHerramienta.ResolverFecha(EnMeses(0))))
        assertEquals("El mes que preguntas es este mes: noviembre de 2026.", hoy.lineas[1])
        val uno = plantillas.redactar(herramientas().ejecutar(SolicitudDeHerramienta.ResolverFecha(MesCalendario(2026, 12))))
        assertEquals("El mes que preguntas es diciembre de 2026, a 1 mes de calendario de hoy.", uno.lineas[1])
    }

    // ---- rechazos ------------------------------------------------------------------------------------------------------

    @Test
    fun `rechazos de la herramienta`() {
        fun texto(s: SolicitudDeHerramienta, pos: PosicionPatrimonial? = posicion()) =
            plantillas.redactar(herramientas(pos).ejecutar(s))
        assertEquals(listOf("El importe debe ser mayor que cero."), texto(SolicitudDeHerramienta.SimularGasto(bd("0"), EnMeses(1))).lineas)
        assertEquals(
            listOf("Aún no hay saldos declarados en la app, así que no puedo simular.", "Captura tus activos líquidos y vuelve a intentarlo."),
            texto(SolicitudDeHerramienta.SimularGasto(bd("100"), EnMeses(1)), pos = null).lineas,
        )
        assertEquals(listOf("Esa fecha no es válida."), texto(SolicitudDeHerramienta.ResolverFecha(MesCalendario(2027, 13))).lineas)
        assertEquals(listOf("Solo puedo simular de este mes en adelante."), texto(SolicitudDeHerramienta.ResolverFecha(EnMeses(-1))).lineas)
        assertEquals(
            listOf("Solo puedo simular hasta 24 meses a partir de hoy."),
            texto(SolicitudDeHerramienta.ResolverFecha(EnMeses(25))).lineas,
        )
    }

    @Test
    fun `avisos fijos`() {
        assertEquals(
            listOf(
                "Solo puedo ayudarte con lo que está en la lista:",
                "• Ver si un gasto o un plan cabría en un mes, con tus meses cerrados.",
                "• Simular el efecto de un gasto sobre tus activos líquidos.",
                "• Resolver una fecha, por ejemplo qué mes es dentro de 2 meses.",
            ),
            plantillas.fueraDeLista().lineas,
        )
        assertEquals(listOf("Escribe tu pregunta para que pueda ayudarte."), plantillas.mensajeRechazado(MotivoRechazoMensaje.MENSAJE_VACIO).lineas)
        assertEquals(
            "Tu mensaje es demasiado largo: el máximo es de 500 caracteres.",
            plantillas.mensajeRechazado(MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO).lineas[0],
        )
        assertEquals(
            "Escribe el importe en cifras, en uno de estos formatos: 5000, 5,000, \$5000, \$5,000 o 5k.",
            plantillas.mensajeRechazado(MotivoRechazoMensaje.IMPORTE_CON_PALABRAS).lineas[0],
        )
        assertEquals(
            plantillas.mensajeRechazado(MotivoRechazoMensaje.IMPORTE_CON_PALABRAS),
            plantillas.mensajeRechazado(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO),
        )
        assertEquals("Tu mensaje tiene llaves ({ o }) que no puedo procesar.", plantillas.mensajeRechazado(MotivoRechazoMensaje.MARCADOR_EN_TEXTO).lineas[0])
        assertEquals(
            "Ya usaste las 20 consultas de hoy con el asistente en línea.",
            plantillas.cuotaAgotada(MotivoCuotaAgotada.CONSULTAS).lineas[0],
        )
        assertEquals(
            "El asistente en línea tuvo 5 fallos hoy y se pausó hasta mañana.",
            plantillas.cuotaAgotada(MotivoCuotaAgotada.FALLOS).lineas[0],
        )
        assertEquals(
            listOf(
                "No pude entender bien tu pregunta.",
                "Puedes usar el modo guiado para ver si un gasto cabría, simular un gasto o resolver una fecha.",
            ),
            plantillas.respuestaInvalidaDelModelo().lineas,
        )
    }

    // ---- reglas generales ----------------------------------------------------------------------------------------------

    private fun todasLasRespuestas(): List<TextoDeRespuesta> = buildList {
        for (m in listOf(0, 1, 2, 3, 24)) for (i in listOf("2000", "3000", "12000")) add(simular(i, m))
        add(simular("2000", 1, posicion(reserva = "0")))
        add(simular("100", 1, null))
        add(simular("0", 1))
        add(simular("100", 25))
        for (e in listOf(EnMeses(0), EnMeses(1), EnMeses(2), EnMeses(-1), EnMeses(25), MesCalendario(2027, 13), MesCalendario(2026, 1))) {
            add(plantillas.redactar(herramientas().ejecutar(SolicitudDeHerramienta.ResolverFecha(e))))
        }
        add(plantillas.fueraDeLista())
        MotivoRechazoMensaje.entries.forEach { add(plantillas.mensajeRechazado(it)) }
        MotivoCuotaAgotada.entries.forEach { add(plantillas.cuotaAgotada(it)) }
        add(plantillas.respuestaInvalidaDelModelo())
    }

    @Test
    fun `toda respuesta lleva el descargo`() {
        val todas = todasLasRespuestas()
        assertTrue(todas.size > 30)
        todas.forEach { assertEquals(descargo, it.descargo) }
        todas.forEach { assertTrue(it.comoTexto().endsWith(descargo)) }
    }

    @Test
    fun `una respuesta con resultado tiene de tres a cinco lineas y un aviso de una a cuatro`() {
        for (m in listOf(0, 1, 2, 3, 24)) for (i in listOf("2000", "3000", "12000")) {
            assertTrue(simular(i, m).lineas.size in 3..5, "$i $m")
        }
        todasLasRespuestas().forEach { assertTrue(it.lineas.size in 1..5, it.lineas.toString()) }
        val avisos = listOf(plantillas.fueraDeLista(), plantillas.respuestaInvalidaDelModelo()) +
            MotivoRechazoMensaje.entries.map(plantillas::mensajeRechazado) + MotivoCuotaAgotada.entries.map(plantillas::cuotaAgotada)
        avisos.forEach { assertTrue(it.lineas.size in 1..4, it.lineas.toString()) }
        assertEquals(4, plantillas.fueraDeLista().lineas.size)
    }

    @Test
    fun `solo las simulaciones traen supuestos`() {
        assertTrue(simular("2000", 1).supuestos.isNotEmpty())
        assertTrue(plantillas.fueraDeLista().supuestos.isEmpty())
        assertTrue(simular("0", 1).supuestos.isEmpty())
    }

    @Test
    fun `ningun texto promete ni recomienda`() {
        val prohibidas = listOf("te recomiendo", "deberías", "debes ", "invierte", "garantiz", "seguro que", "asesor")
        todasLasRespuestas().forEach { r ->
            val texto = (r.lineas + r.supuestos).joinToString(" ").lowercase()
            prohibidas.forEach { assertFalse(it in texto, "'$it' en: $texto") }
        }
    }
}
