package com.finsana.difuso.infrastructure

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.ReglaActivada
import com.finsana.finanzas.domain.Niveles
import com.finsana.finanzas.domain.ParametrosModelo
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.core.io.ClassPathResource
import java.util.stream.IntStream
import java.util.stream.Stream
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Traza REAL de inferencia con jFuzzyLogic real y el `finsana.fcl` real. No se fijan puntajes esperados: se
 * contrastan los grados de activación con un cálculo independiente hecho a partir del TEXTO del FCL (términos
 * y reglas leídos del archivo, AND = mínimo), y se imprimen los resultados reales de los seis casos.
 *
 * La rejilla de comprobación es evidencia sobre los puntos probados, no una demostración matemática de todo el
 * dominio continuo.
 */
class MotorTrazaIntegrationTest {

    private val motor = JFuzzyMotorDifusoAdapter("fuzzy/finsana.fcl")
    private val modelo = leerModelo(ClassPathResource("fuzzy/finsana.fcl").inputStream.use { String(it.readBytes(), Charsets.UTF_8) })

    // ------------------------------------------------------------------ modelo independiente (parser del FCL)

    private data class ReglaFcl(val numero: Int, val bloque: String, val ta: String, val di: String, val me: String)

    private class Modelo(val terminos: Map<String, List<Pair<Double, Double>>>, val reglas: List<ReglaFcl>) {
        fun pertenencia(variable: String, termino: String, x: Double): Double {
            val p = terminos.getValue("$variable.$termino")
            if (x <= p.first().first) return p.first().second
            if (x >= p.last().first) return p.last().second
            for (i in 0 until p.size - 1) {
                val (x0, y0) = p[i]
                val (x1, y1) = p[i + 1]
                if (x in x0..x1) return if (x1 == x0) y1 else y0 + (y1 - y0) * (x - x0) / (x1 - x0)
            }
            return 0.0
        }

        /** Grado de cada regla con grado > 0: mínimo de las pertenencias de sus tres antecedentes. */
        fun grados(ta: Double, di: Double, me: Double): Map<Pair<String, Int>, Double> =
            reglas.associate { (it.bloque to it.numero) to minOf(pertenencia("tasa_ahorro", it.ta, ta), pertenencia("deuda_ingreso", it.di, di), pertenencia("meses_emergencia", it.me, me)) }
                .filterValues { it > 0.0 }
    }

    private fun leerModelo(fcl: String): Modelo {
        val terminos = mutableMapOf<String, List<Pair<Double, Double>>>()
        val reglas = mutableListOf<ReglaFcl>()
        var variable: String? = null
        var bloque: String? = null
        val punto = Regex("""\(\s*([\d.]+)\s*,\s*([\d.]+)\s*\)""")
        val regla = Regex("""RULE\s+(\d+)\s*:\s*IF tasa_ahorro IS (\w+) AND deuda_ingreso IS (\w+) AND meses_emergencia IS (\w+) THEN""")
        fcl.lines().forEach { linea ->
            Regex("""^FUZZIFY (\w+)""").find(linea)?.let { variable = it.groupValues[1] }
            if (linea.startsWith("END_FUZZIFY")) variable = null
            Regex("""^RULEBLOCK (\w+)""").find(linea)?.let { bloque = it.groupValues[1] }
            Regex("""^\s*TERM (\w+)\s*:=(.*);""").find(linea)?.takeIf { variable != null }?.let { m ->
                terminos["$variable.${m.groupValues[1]}"] = punto.findAll(m.groupValues[2]).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
            }
            regla.find(linea)?.let { reglas += ReglaFcl(it.groupValues[1].toInt(), bloque!!, it.groupValues[2], it.groupValues[3], it.groupValues[4]) }
        }
        return Modelo(terminos, reglas)
    }

    private fun traza(r: com.finsana.difuso.domain.ResultadoDifuso): Map<Pair<String, Int>, Double> =
        r.reglasActivadas.associate { (it.bloque to it.numero) to it.grado }

    // ------------------------------------------------------------------ los seis casos

    @ParameterizedTest(name = "ahorro={0} deuda={1} emergencia={2}")
    @MethodSource("casos")
    fun `los seis casos del requerimiento devuelven resultados reales con traza`(ta: Double, di: Double, me: Double) {
        val r = motor.evaluar(EntradaDifusa(ta, di, me))

        val saludMostrada = ParametrosModelo.puntajeMostrado(r.saludFinanciera)
        val riesgoMostrado = ParametrosModelo.puntajeMostrado(r.riesgoFinanciero)
        // Salida informativa: resultados reales del motor (no son valores esperados).
        println(
            "CASO-REAL ahorro=$ta deuda=$di emergencia=$me -> salud=${r.saludFinanciera} (${Niveles.salud(saludMostrada)}) " +
                "riesgo=${r.riesgoFinanciero} (${Niveles.riesgo(riesgoMostrado)}) reglas=" +
                r.reglasActivadas.joinToString(" ") { "${it.numero}=${"%.3f".format(java.util.Locale.ROOT, it.grado)}" },
        )

        assertTrue(r.saludFinanciera.isFinite() && r.saludFinanciera in 0.0..100.0)
        assertTrue(r.riesgoFinanciero.isFinite() && r.riesgoFinanciero in 0.0..100.0)
        assertEquals(EntradaDifusa(ta, di, me), r.entradaOriginal)
        assertEquals(r.entradaOriginal, r.entradaEvaluada, "estos casos están dentro del universo: no hay recorte")
        assertTrue(r.reglasActivadas.isNotEmpty())
        assertTrue(r.reglasActivadas.any { it.bloque == "salud" } && r.reglasActivadas.any { it.bloque == "riesgo" })
        assertTrue(r.reglasActivadas.all { it.grado > 0.0 && it.grado <= 1.0 })
        assertTrue(r.reglasActivadas.filter { it.bloque == "salud" }.all { it.numero in 1..27 })
        assertTrue(r.reglasActivadas.filter { it.bloque == "riesgo" }.all { it.numero in 28..54 })
        assertEquals(traza(r).keys, modelo.grados(ta, di, me).keys, "mismas reglas que el cálculo independiente")
    }

    // ------------------------------------------------------------------ fiabilidad de la traza

    @Test
    fun `los grados de la traza coinciden con un calculo independiente en toda la rejilla probada`() {
        var puntos = 0
        var maxDiferencia = 0.0
        for (ta in 0..50 step 5) for (di in 0..100 step 10) for (me in 0..12) {
            val r = motor.evaluar(EntradaDifusa(ta.toDouble(), di.toDouble(), me.toDouble()))
            val esperado = modelo.grados(ta.toDouble(), di.toDouble(), me.toDouble())
            val real = traza(r)

            assertEquals(esperado.keys, real.keys, "reglas activadas en ($ta, $di, $me)")
            esperado.forEach { (clave, grado) -> maxDiferencia = maxOf(maxDiferencia, abs(grado - real.getValue(clave))) }
            puntos++
        }
        println("TRAZA-REAL puntos=$puntos maxDiferenciaGrado=$maxDiferencia")
        assertEquals(1573, puntos)
        assertTrue(maxDiferencia < 1e-9, "diferencia máxima de grado: $maxDiferencia")
    }

    @Test
    fun `cada bloque activa al menos una regla en la rejilla, pero no se asume cobertura fuera de ella`() {
        for (ta in 0..50 step 5) for (di in 0..100 step 10) for (me in 0..12) {
            val r = motor.evaluar(EntradaDifusa(ta.toDouble(), di.toDouble(), me.toDouble()))

            assertTrue(r.reglasActivadas.filter { it.bloque == "salud" }.sumOf { it.grado } > 0.0, "salud sin activación en ($ta, $di, $me)")
            assertTrue(r.reglasActivadas.filter { it.bloque == "riesgo" }.sumOf { it.grado } > 0.0, "riesgo sin activación en ($ta, $di, $me)")
        }
    }

    @Test
    fun `una evaluacion no contamina la traza de la siguiente`() {
        val a = EntradaDifusa(0.0, 60.0, 0.0)
        val b = EntradaDifusa(35.0, 0.0, 10.0)

        val primera = motor.evaluar(a)
        val otra = motor.evaluar(b)
        val tercera = motor.evaluar(a)

        assertEquals(primera.reglasActivadas, tercera.reglasActivadas)
        assertEquals(primera.saludFinanciera, tercera.saludFinanciera)
        assertTrue(primera.reglasActivadas != otra.reglasActivadas)
    }

    @Test
    fun `evaluaciones concurrentes dan el mismo resultado y la misma traza que las secuenciales`() {
        val entradas = (0 until 300).map { i -> EntradaDifusa((i * 7 % 51).toDouble(), (i * 13 % 101).toDouble(), (i * 5 % 13).toDouble()) }
        val secuencial = entradas.map { motor.evaluar(it) }

        val concurrente = IntStream.range(0, entradas.size).parallel().mapToObj { motor.evaluar(entradas[it]) }.toList()

        assertEquals(secuencial, concurrente)
    }

    @Test
    fun `una entrada fuera del universo conserva el original y registra la traza del valor recortado`() {
        val r = motor.evaluar(EntradaDifusa(-400.0, 300.0, 50.0))

        assertEquals(EntradaDifusa(-400.0, 300.0, 50.0), r.entradaOriginal)
        assertEquals(EntradaDifusa(0.0, 100.0, 12.0), r.entradaEvaluada)
        assertEquals(traza(r).keys, modelo.grados(0.0, 100.0, 12.0).keys)
    }

    // ------------------------------------------------------------------ huella del modelo

    @Test
    fun `la huella es el SHA-256 del archivo FCL cargado`() {
        val bytes = ClassPathResource("fuzzy/finsana.fcl").inputStream.use { it.readBytes() }

        assertEquals(JFuzzyMotorDifusoAdapter.sha256Hex(bytes), motor.huellaModelo)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(motor.huellaModelo))
    }

    @Test
    fun `cambiar el FCL exige subir la version del FCL`() {
        assertEquals(
            HUELLA_FCL_V1, motor.huellaModelo,
            "Cambió finsana.fcl. Sube VersionModelo.FCL y actualiza HUELLA_FCL_V1 (y revisa los umbrales de niveles).",
        )
    }

    // ------------------------------------------------------------------ sin activación = fallo técnico

    @Test
    fun `si ninguna regla se activa es un fallo tecnico y no se devuelve el valor por defecto`() {
        val parcial = JFuzzyMotorDifusoAdapter("fuzzy/sin-cobertura.fcl")

        val error = assertThrows<MotorDifusoException> { parcial.evaluar(EntradaDifusa(0.0, 60.0, 0.0)) }
        assertTrue("Ninguna regla" in error.message.orEmpty(), error.message)

        // Con una entrada que sí activa su regla, el mismo motor responde con traza.
        val ok = parcial.evaluar(EntradaDifusa(35.0, 0.0, 10.0))
        assertEquals(listOf(ReglaActivada("riesgo", 2, 1.0), ReglaActivada("salud", 1, 1.0)).sortedWith(compareBy({ it.bloque }, { it.numero })), ok.reglasActivadas)
        // Y después de un fallo sigue funcionando (el fallo no deja el motor en mal estado).
        assertThrows<MotorDifusoException> { parcial.evaluar(EntradaDifusa(0.0, 60.0, 0.0)) }
        parcial.evaluar(EntradaDifusa(35.0, 0.0, 10.0))
    }

    companion object {
        /** Huella SHA-256 de `finsana.fcl` en la versión 1 del FCL (reglas y funciones de pertenencia aprobadas). */
        const val HUELLA_FCL_V1 = "d45f840a1c5356d7efa2b70be0101201aab098476e666826ba26eeb39a58edad"

        @JvmStatic
        fun casos(): Stream<Arguments> = Stream.of(
            Arguments.of(0.0, 60.0, 0.0),
            Arguments.of(10.0, 30.0, 2.0),
            Arguments.of(15.0, 25.0, 4.0),
            Arguments.of(30.0, 55.0, 1.0),
            Arguments.of(2.0, 5.0, 8.0),
            Arguments.of(35.0, 0.0, 10.0),
        )
    }
}
