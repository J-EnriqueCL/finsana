package com.finsana.finanzas.domain

import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExtractorDeImportesTest {

    private fun extractorEn(instante: String) =
        ExtractorDeImportes(Clock.fixed(Instant.parse(instante), ZoneOffset.UTC), ZoneId.of("America/Mazatlan"))

    private val extractor = extractorEn("2026-12-05T18:00:00Z")

    private fun enmascarada(texto: String) = assertIs<ResultadoExtraccion.Enmascarada>(extractor.enmascarar(texto))
    private fun motivo(texto: String) = assertIs<ResultadoExtraccion.Rechazada>(extractor.enmascarar(texto)).motivo

    // ---- formatos reconocidos -------------------------------------------------------------------------------------------

    @Test
    fun `reconoce los cinco formatos`() {
        val casos = mapOf(
            "5000" to "5000", "5,000" to "5000", "\$5000" to "5000", "\$5,000" to "5000", "5k" to "5000",
            "1,250,000" to "1250000", "12k" to "12000", "250" to "250",
        )
        for ((escrito, valor) in casos) {
            val r = enmascarada("¿Puedo gastar $escrito dentro de 2 meses?")
            assertEquals("¿Puedo gastar {IMPORTE_1} dentro de 2 meses?", r.textoSeguro, escrito)
            assertEquals(BigDecimal(valor), r.importeDe("{IMPORTE_1}"), escrito)
        }
    }

    @Test
    fun `el signo de pesos se enmascara junto con la cifra`() {
        assertEquals("gastar {IMPORTE_1}", enmascarada("gastar \$5,000").textoSeguro)
    }

    @Test
    fun `varios importes reciben marcadores distintos en orden`() {
        val r = enmascarada("5000 hoy y 3,500 despues y 2k luego")
        assertEquals("{IMPORTE_1} hoy y {IMPORTE_2} despues y {IMPORTE_3} luego", r.textoSeguro)
        assertEquals(BigDecimal(5000), r.importeDe("{IMPORTE_1}"))
        assertEquals(BigDecimal(3500), r.importeDe("{IMPORTE_2}"))
        assertEquals(BigDecimal(2000), r.importeDe("{IMPORTE_3}"))
    }

    @Test
    fun `la puntuacion de la frase no forma parte del importe`() {
        assertEquals("gastar {IMPORTE_1}.", enmascarada("gastar 5000.").textoSeguro)
        assertEquals("entre {IMPORTE_1}, y luego", enmascarada("entre 5,000, y luego").textoSeguro)
        assertEquals("¿{IMPORTE_1}?", enmascarada("¿5000?").textoSeguro)
    }

    @Test
    fun `un marcador desconocido no tiene importe`() {
        val r = enmascarada("gastar 5000")
        assertNull(r.importeDe("{IMPORTE_2}"))
        assertNull(r.importeDe("5000"))
    }

    // ---- fechas: no se enmascaran ---------------------------------------------------------------------------------------

    @Test
    fun `los numeros de fecha pasan sin marcador`() {
        val fechas = listOf(
            "dentro de 2 meses", "en 24 meses", "el 15", "dia 3", "en 3 semanas", "dentro de 10 dias", "en 1 año",
            "en marzo de 2027", "en MARZO DE 2027", "para marzo 2027", "en 2027-03",
        )
        for (f in fechas) {
            val r = enmascarada("¿Puedo gastar algo $f?")
            assertTrue(r.marcadores.isEmpty(), f)
            assertEquals("¿Puedo gastar algo $f?", r.textoSeguro, f)
        }
    }

    /** Un año escrito como fecha no es un importe: ni se enmascara ni se calcula como dinero. */
    private fun seConservaComoFecha(fecha: String) {
        val solo = enmascarada("¿Puedo viajar $fecha?")
        assertEquals("¿Puedo viajar $fecha?", solo.textoSeguro)
        assertTrue(solo.marcadores.isEmpty(), fecha)
        val conImporte = enmascarada("¿Puedo gastar 5,000 $fecha?")
        assertEquals("¿Puedo gastar {IMPORTE_1} $fecha?", conImporte.textoSeguro)
        assertEquals(BigDecimal(5000), conImporte.importeDe("{IMPORTE_1}"))
    }

    @Test
    fun `el anio de «en 2027» es una fecha`() = seConservaComoFecha("en 2027")

    @Test
    fun `el anio de «el año 2027» es una fecha`() = seConservaComoFecha("el año 2027")

    @Test
    fun `el anio de «marzo del 2027» es una fecha`() = seConservaComoFecha("en marzo del 2027")

    @Test
    fun `una cifra con forma de anio sin contexto de fecha sigue siendo importe`() {
        for (escrito in listOf("2027", "\$2027", "\$2,027")) {
            val r = enmascarada("¿Puedo gastar $escrito este mes?")
            assertEquals("¿Puedo gastar {IMPORTE_1} este mes?", r.textoSeguro, escrito)
            assertEquals(BigDecimal(2027), r.importeDe("{IMPORTE_1}"), escrito)
        }
    }

    private fun esAnio(e: ExtractorDeImportes, texto: String) {
        val r = assertIs<ResultadoExtraccion.Enmascarada>(e.enmascarar(texto), texto)
        assertEquals(texto, r.textoSeguro)
        assertTrue(r.marcadores.isEmpty(), texto)
    }

    private fun esImporte(e: ExtractorDeImportes, texto: String, escrito: String, valor: Int) {
        val r = assertIs<ResultadoExtraccion.Enmascarada>(e.enmascarar(texto), texto)
        assertEquals(texto.replace(escrito, "{IMPORTE_1}"), r.textoSeguro)
        assertEquals(BigDecimal(valor), r.importeDe("{IMPORTE_1}"), texto)
    }

    @Test
    fun `el anio en curso y hasta cinco mas son fecha`() {
        for (anio in listOf(2026, 2028, 2031)) {
            esAnio(extractor, "¿Puedo viajar en $anio?")
            esAnio(extractor, "¿Puedo viajar el año $anio?")
            esAnio(extractor, "¿Puedo viajar a finales del año $anio?")
        }
        esAnio(extractor, "¿Puedo viajar EN EL AÑO 2027?")
    }

    @Test
    fun `un anio fuera de rango sigue siendo importe`() {
        for (anio in listOf(2000, 2025, 2032, 2099)) {
            esImporte(extractor, "¿Puedo gastar en $anio?", "$anio", anio)
            esImporte(extractor, "¿Puedo viajar el año $anio?", "$anio", anio)
        }
    }

    @Test
    fun `el rango sale del reloj y de la zona de negocio`() {
        // A las 03:00 UTC del 1 de enero, en Mazatlan todavia es 2026.
        val finDeAnio = extractorEn("2027-01-01T03:00:00Z")
        esAnio(finDeAnio, "¿Puedo viajar en 2026?")
        esImporte(finDeAnio, "¿Puedo gastar en 2032?", "2032", 2032)
        val en2030 = extractorEn("2030-06-15T18:00:00Z")
        esAnio(en2030, "¿Puedo viajar en 2035?")
        esImporte(en2030, "¿Puedo gastar en 2027?", "2027", 2027)
    }

    @Test
    fun `en 2027 pesos sigue siendo importe`() {
        esImporte(extractor, "¿Puedo gastar en 2027 pesos?", "2027", 2027)
        esImporte(extractor, "¿Puedo gastar en 2027 PESOS?", "2027", 2027)
    }

    @Test
    fun `en con signo de pesos sigue siendo importe`() = esImporte(extractor, "¿Puedo gastar en \$2027?", "\$2027", 2027)

    @Test
    fun `en con separador de miles sigue siendo importe`() = esImporte(extractor, "¿Puedo gastar en 2,027?", "2,027", 2027)

    @Test
    fun `un mes con anio es fecha aunque el anio quede fuera del rango`() {
        // El rango solo limita el anio SIN mes: aqui el mes deja claro que es una fecha y el resolutor decide si es valida.
        for (f in listOf("marzo del 2020", "marzo de 2040", "para marzo del 2027")) esAnio(extractor, "¿Puedo viajar $f?")
    }

    @Test
    fun `el anio de «en el 2027» es una fecha`() = seConservaComoFecha("en el 2027")

    @Test
    fun `el anio de «para 2027» es una fecha`() = seConservaComoFecha("para 2027")

    @Test
    fun `para el 2027 y para el año 2027 son fecha`() {
        for (f in listOf("para el 2027", "para el año 2027", "PARA 2031", "En El 2026")) esAnio(extractor, "¿Puedo viajar $f?")
    }

    @Test
    fun `con en el y para siguen siendo importe fuera de rango o con marcas de dinero`() {
        for (antes in listOf("en el", "para", "para el")) {
            esImporte(extractor, "¿Me alcanza $antes 2032?", "2032", 2032)
            esImporte(extractor, "¿Me alcanza $antes 2025?", "2025", 2025)
            esImporte(extractor, "¿Me alcanza $antes 2027 pesos?", "2027", 2027)
            esImporte(extractor, "¿Me alcanza $antes \$2027?", "\$2027", 2027)
        }
        esImporte(extractor, "¿Me alcanza para 2,027?", "2,027", 2027)
        // Tras «el», una cifra con separador ya se rechazaba antes de este cambio («el 2» parece un día): no se envía ni se calcula.
        for (antes in listOf("en el", "para el")) assertEquals(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO, motivo("¿Me alcanza $antes 2,027?"), antes)
        // «el» sin «en» ni «para» delante no basta.
        esImporte(extractor, "¿Me alcanza el 2027?", "2027", 2027)
    }

    @Test
    fun `importe y fecha en la misma pregunta`() {
        val r = enmascarada("¿Puedo gastar 8,000 en marzo de 2027, el 15, o dentro de 2 meses?")
        assertEquals("¿Puedo gastar {IMPORTE_1} en marzo de 2027, el 15, o dentro de 2 meses?", r.textoSeguro)
        assertEquals(1, r.marcadores.size)
    }

    // ---- rechazos: formatos fuera de la lista y palabras ----------------------------------------------------------------

    @Test
    fun `formatos fuera de la lista se rechazan sin enviarlos`() {
        val fuera = listOf(
            "5 000", "5.000", "5000.50", "5,000.50", "\$5k", "5K", "\$5K", "1.5k", "1,5k", "5,00", "5,0000", "05000",
            "5000pesos", "5,000k", "1.000.000", "99999999999999999999", "\$5 000",
        )
        for (f in fuera) {
            assertEquals(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO, motivo("¿Puedo gastar $f?"), f)
        }
    }

    @Test
    fun `una cifra pegada a la palabra mil se rechaza`() {
        assertIs<ResultadoExtraccion.Rechazada>(extractor.enmascarar("gastar 5mil"))
    }

    @Test
    fun `una cifra suelta que no es fecha se enmascara como importe y no sale`() {
        // Plano `3` es un formato reconocido (cifra sin separadores): se enmascara, no se rechaza ni se envía.
        val r = enmascarada("tengo 3 tarjetas")
        assertEquals("tengo {IMPORTE_1} tarjetas", r.textoSeguro)
        assertEquals(BigDecimal(3), r.importeDe("{IMPORTE_1}"))
    }

    @Test
    fun `importes con palabras se detectan y se rechazan`() {
        val palabras = listOf(
            "cinco mil", "mil pesos", "quinientos", "cien", "ciento veinte", "un millon", "dos millones", "veinte", "cinco pesos",
            "Cinco Mil", "CINCO MIL", "medio millón", "quinientas",
        )
        for (p in palabras) {
            assertEquals(MotivoRechazoMensaje.IMPORTE_CON_PALABRAS, motivo("¿Puedo gastar $p?"), p)
        }
    }

    @Test
    fun `numeros en palabras seguidos de una unidad de tiempo son fecha`() {
        val r = enmascarada("¿Puedo gastar 5000 dentro de dos meses o en tres semanas?")
        assertEquals("¿Puedo gastar {IMPORTE_1} dentro de dos meses o en tres semanas?", r.textoSeguro)
    }

    @Test
    fun `un numero en palabras que no es fecha se rechaza aunque haya otro con tiempo`() {
        assertEquals(MotivoRechazoMensaje.IMPORTE_CON_PALABRAS, motivo("dos meses y cinco"))
    }

    @Test
    fun `palabras comunes no se confunden con importes`() {
        val r = enmascarada("un gasto familiar de 5000 para una cena")
        assertEquals("un gasto familiar de {IMPORTE_1} para una cena", r.textoSeguro)
    }

    // ---- límites del mensaje --------------------------------------------------------------------------------------------

    @Test
    fun `mensaje vacio o en blanco se rechaza`() {
        assertEquals(MotivoRechazoMensaje.MENSAJE_VACIO, motivo(""))
        assertEquals(MotivoRechazoMensaje.MENSAJE_VACIO, motivo("   \n "))
    }

    @Test
    fun `quinientos caracteres pasan y quinientos uno no`() {
        assertIs<ResultadoExtraccion.Enmascarada>(extractor.enmascarar("a".repeat(500)))
        assertEquals(MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO, motivo("a".repeat(501)))
    }

    @Test
    fun `la longitud cuenta caracteres y no unidades de UTF-16`() {
        // Cada emoji son 2 unidades de UTF-16 pero un solo carácter: 500 emojis pasan, 501 no.
        assertIs<ResultadoExtraccion.Enmascarada>(extractor.enmascarar("😀".repeat(500)))
        assertEquals(MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO, motivo("😀".repeat(501)))
    }

    @Test
    fun `un mensaje largo se rechaza antes de buscar importes`() {
        assertEquals(MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO, motivo("5000 ".repeat(200)))
    }

    @Test
    fun `llaves en el texto se rechazan para que nadie falsifique un marcador`() {
        assertEquals(MotivoRechazoMensaje.MARCADOR_EN_TEXTO, motivo("gastar {IMPORTE_1}"))
        assertEquals(MotivoRechazoMensaje.MARCADOR_EN_TEXTO, motivo("gastar }"))
        // Una sola llave basta para rechazar, sea de apertura o de cierre.
        assertEquals(MotivoRechazoMensaje.MARCADOR_EN_TEXTO, motivo("gastar {"))
        assertEquals(MotivoRechazoMensaje.MARCADOR_EN_TEXTO, motivo("gastar {IMPORTE_9"))
        assertEquals(MotivoRechazoMensaje.MARCADOR_EN_TEXTO, motivo("gastar IMPORTE_9}"))
    }

    // ---- nada de cifras reales sale -------------------------------------------------------------------------------------

    @Test
    fun `ningun importe aparece en el texto que sale`() {
        val mensajes = listOf(
            "5000", "gastar 5,000 en 2 meses", "\$12,500 y 7k", "entre 250 y 1,000,000", "el 15 gastar 4321 en marzo de 2027",
        )
        for (m in mensajes) {
            val r = enmascarada(m)
            for (marcador in r.marcadores) {
                val importe = r.importeDe(marcador)!!.toPlainString()
                assertFalse(importe in r.textoSeguro.replace(",", ""), "$m -> ${r.textoSeguro}")
            }
            // Los únicos dígitos que quedan son los de fechas.
            val sinFechas = r.textoSeguro
                .replace(Regex("""\{IMPORTE_\d+}"""), "")
                .replace(Regex("""\d{1,2} meses|el \d{1,2}|marzo de 2027"""), "")
            assertFalse(sinFechas.any { it.isDigit() }, "$m -> ${r.textoSeguro}")
        }
    }

    @Test
    fun `el texto de depuracion no contiene importes`() {
        val r = enmascarada("gastar 987654")
        assertFalse("987654" in r.toString())
        assertFalse("987654" in r.textoSeguro)
    }
}
