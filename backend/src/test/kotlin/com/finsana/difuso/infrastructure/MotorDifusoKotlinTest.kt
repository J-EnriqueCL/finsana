package com.finsana.difuso.infrastructure

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.MotorDifusoKotlin
import com.finsana.difuso.domain.ResultadoDifuso
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.util.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Evidencia del motor de PRODUCCIÓN en Kotlin ([MotorDifusoKotlin]) contra dos árbitros que NO son él ni la referencia:
 *
 * 1. Los vectores dorados `v1`, generados con jFuzzyLogic: igualdad de BITS (0 ulp, sin tolerancias) de las entradas
 *    recortadas, la salud y el riesgo, y la traza completa (reglas y grados).
 * 2. jFuzzyLogic ejecutándose en vivo en esta JVM ([JFuzzyMotorDifusoAdapter]) sobre una rejilla y una muestra
 *    pseudoaleatoria con semilla fija, incluyendo entradas fuera de rango: resultados iguales (`data class`, bits de los
 *    `double`) o, cuando el adaptador lanza [MotorDifusoException], también el motor nuevo.
 *
 * Que dos implementaciones propias compartan receta no es la prueba: lo son jFuzzyLogic y los vectores.
 */
class MotorDifusoKotlinTest {

    private val fcl: ByteArray = Files.readAllBytes(Path.of("src/main/resources/fuzzy/finsana.fcl"))
    private val motor = MotorDifusoKotlin(fcl)
    private val jfuzzy = JFuzzyMotorDifusoAdapter(JFuzzyMotorDifusoAdapter.RECURSO_FCL_POR_DEFECTO)
    private val mapper = ObjectMapper()

    private val vectores: Path = Path.of("../referencia/vectores-dorados/v1").toAbsolutePath().normalize()

    @Test
    fun `la huella del modelo es la del FCL y coincide con jFuzzyLogic y con el manifiesto`() {
        val manifiesto = mapper.readTree(Files.readAllBytes(vectores.resolve("manifiesto.json")))
        assertEquals(manifiesto["fcl"]["sha256"].asText(), motor.huellaModelo)
        assertEquals(jfuzzy.huellaModelo, motor.huellaModelo)
        assertEquals("d45f840a1c5356d7efa2b70be0101201aab098476e666826ba26eeb39a58edad", motor.huellaModelo)
    }

    @Test
    fun `reproduce en bits los 16179 casos de los vectores dorados v1`() {
        var casos = 0
        var comprobaciones = 0L
        listOf("motor-casos.json", "motor-frontera.json", "motor-aleatorio.json").forEach { nombre ->
            val lista = mapper.readTree(Files.readAllBytes(vectores.resolve(nombre)))["casos"]
            lista.forEachIndexed { i, caso ->
                val id = "$nombre#$i"
                val e = caso["e"].map { BigDecimal(it.asText()).toDouble() }
                val r = motor.evaluar(EntradaDifusa(e[0], e[1], e[2]))
                comprobaciones += compararBits(id, caso, r)
                casos++
            }
        }
        assertEquals(12 + 12167 + 4000, casos)
        assertTrue(comprobaciones > 100_000, "comprobaciones=$comprobaciones")
    }

    private fun compararBits(id: String, caso: JsonNode, r: ResultadoDifuso): Int {
        var n = 0
        fun bits(contexto: String, esperado: Double, obtenido: Double) {
            n++
            assertEquals(esperado.toRawBits(), obtenido.toRawBits(), "$id $contexto: esperado $esperado, obtenido $obtenido")
        }
        val ev = caso["ev"].map { it.asDouble() }
        bits("ev.tasa", ev[0], r.entradaEvaluada.tasaExcedente)
        bits("ev.carga", ev[1], r.entradaEvaluada.cargaDeuda)
        bits("ev.cobertura", ev[2], r.entradaEvaluada.coberturaEmergencia)
        bits("salud", caso["salud"]["bruto"].asDouble(), r.saludFinanciera)
        bits("riesgo", caso["riesgo"]["bruto"].asDouble(), r.riesgoFinanciero)
        val traza = caso["traza"].map { it }
        n++
        assertEquals(traza.map { "${it[0].asText()}#${it[1].asInt()}" }, r.reglasActivadas.map { "${it.bloque}#${it.numero}" }, "$id reglas activas")
        traza.zip(r.reglasActivadas).forEach { (t, o) -> bits("traza ${o.bloque}#${o.numero} grado", t[2].asDouble(), o.grado) }
        return n + traza.size
    }

    /** Resultado o fallo de un motor, para compararlos sin importar el mensaje. */
    private fun intentar(evaluar: () -> ResultadoDifuso): Result<ResultadoDifuso> = runCatching(evaluar)

    private fun mismaRespuesta(entrada: EntradaDifusa) {
        val esperado = intentar { jfuzzy.evaluar(entrada) }
        val obtenido = intentar { motor.evaluar(entrada) }
        if (esperado.isSuccess) {
            assertEquals(esperado.getOrThrow(), obtenido.getOrThrow(), "entrada $entrada")
        } else {
            assertTrue(esperado.exceptionOrNull() is MotorDifusoException, "jFuzzyLogic: ${esperado.exceptionOrNull()}")
            assertTrue(obtenido.exceptionOrNull() is MotorDifusoException, "motor nuevo debía fallar como jFuzzyLogic para $entrada: $obtenido")
        }
    }

    @Test
    fun `es igual a jFuzzyLogic en vivo sobre una rejilla de entradas`() {
        var n = 0
        // Rejilla con pasos que incluyen las fronteras de los términos y valores fuera del universo (se recortan).
        val tasas = (-5..55 step 1).map { it.toDouble() } + listOf(0.5, 2.5, 9.99, 10.0, 19.99, 20.0, 49.99)
        val cargas = (-10..110 step 5).map { it.toDouble() } + listOf(35.99, 36.0, 64.99, 65.0)
        val coberturas = (-1..13 step 1).map { it.toDouble() } + listOf(0.25, 2.99, 3.0, 5.99, 6.0, 11.99)
        for (t in tasas) for (c in cargas) for (m in coberturas) {
            mismaRespuesta(EntradaDifusa(t, c, m))
            n++
        }
        assertTrue(n > 20_000, "entradas comparadas=$n")
    }

    @Test
    fun `es igual a jFuzzyLogic en vivo sobre una muestra pseudoaleatoria con semilla fija`() {
        val azar = Random(20261105L)
        repeat(40_000) {
            // Dos decimales, como los indicadores reales, y a veces fuera de rango.
            fun d(min: Double, max: Double) = BigDecimal(min + azar.nextDouble() * (max - min)).setScale(2, java.math.RoundingMode.HALF_UP).toDouble()
            mismaRespuesta(EntradaDifusa(d(-20.0, 70.0), d(-10.0, 120.0), d(-2.0, 15.0)))
        }
    }

    @Test
    fun `un FCL invalido o incompleto lanza MotorDifusoException`() {
        assertFailsWith<MotorDifusoException> { MotorDifusoKotlin("esto no es un FCL") }
        // Quitar una variable requerida.
        val sinRiesgo = String(fcl, Charsets.UTF_8).replace("riesgo_financiero", "otra_salida")
        assertFailsWith<MotorDifusoException> { MotorDifusoKotlin(sinRiesgo) }
        // Construcción no soportada (OR).
        val conOr = String(fcl, Charsets.UTF_8).replaceFirst("AND  : MIN;", "AND  : MIN; OR : MAX;")
        assertFailsWith<MotorDifusoException> { MotorDifusoKotlin(conOr) }
    }

    @Test
    fun `una entrada no finita no entra al motor`() {
        assertFailsWith<IllegalArgumentException> { EntradaDifusa(Double.NaN, 10.0, 1.0) }
    }
}
