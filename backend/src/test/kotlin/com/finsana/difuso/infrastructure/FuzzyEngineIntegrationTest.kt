package com.finsana.difuso.infrastructure

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.RangosDifusos
import net.sourceforge.jFuzzyLogic.FIS
import net.sourceforge.jFuzzyLogic.FunctionBlock
import net.sourceforge.jFuzzyLogic.defuzzifier.DefuzzifierCenterOfGravity
import net.sourceforge.jFuzzyLogic.ruleAccumulationMethod.RuleAccumulationMethodMax
import net.sourceforge.jFuzzyLogic.ruleActivationMethod.RuleActivationMethodMin
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.core.io.ClassPathResource
import java.util.stream.IntStream
import java.util.stream.Stream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Integración con jFuzzyLogic REAL y el `finsana.fcl` REAL del classpath (sin mocks ni otro motor).
 *
 * Esta prueba no fija valores numéricos de salida: verifica contrato (rango, finitud), estructura del
 * modelo (Mamdani + COG) y propiedades de coherencia (monotonía relativa entre casos).
 */
class FuzzyEngineIntegrationTest {

    private val motor = JFuzzyMotorDifusoAdapter(RECURSO)

    private fun evaluar(ahorro: Double, deuda: Double, meses: Double) =
        motor.evaluar(EntradaDifusa(ahorro, deuda, meses))

    private fun cargarFcl(): FIS =
        ClassPathResource(RECURSO).inputStream.use { FIS.load(it, true) }

    private fun bloque(): FunctionBlock = assertNotNull(cargarFcl().getFunctionBlock("finsana"))

    // --- 1. El FCL se parsea y tiene la estructura esperada

    @Test
    fun `el FCL se parsea con jFuzzyLogic sin errores`() {
        assertNotNull(cargarFcl(), "FIS.load devolvió null: el FCL tiene errores de sintaxis")
    }

    @Test
    fun `existen las entradas con sus rangos`() {
        val bloque = bloque()
        val esperadas = mapOf(
            "tasa_ahorro" to RangosDifusos.TASA_EXCEDENTE,
            "deuda_ingreso" to RangosDifusos.CARGA_DEUDA,
            "meses_emergencia" to RangosDifusos.COBERTURA_EMERGENCIA,
        )
        esperadas.forEach { (nombre, rango) ->
            val variable = assertNotNull(bloque.getVariable(nombre), "Falta la entrada $nombre")
            assertTrue(variable.isInput, "$nombre debería ser entrada")
            // jFuzzyLogic no admite RANGE en FUZZIFY: el universo de una entrada se deriva de los
            // extremos de sus términos. Así se comprueba que RangosDifusos (usado para recortar)
            // coincide con lo que realmente define el FCL.
            variable.estimateUniverse()
            assertEquals(rango.start, variable.universeMin, "universo mínimo de $nombre")
            assertEquals(rango.endInclusive, variable.universeMax, "universo máximo de $nombre")
        }
    }

    @Test
    fun `existen las salidas con rango 0 a 100`() {
        val bloque = bloque()
        listOf("salud_financiera", "riesgo_financiero").forEach { nombre ->
            val variable = assertNotNull(bloque.getVariable(nombre), "Falta la salida $nombre")
            assertTrue(variable.isOutput, "$nombre debería ser salida")
            assertEquals(0.0, variable.universeMin)
            assertEquals(100.0, variable.universeMax)
        }
    }

    @Test
    fun `el modelo es Mamdani con defuzzificacion COG y al menos 15 reglas`() {
        val bloque = bloque()

        listOf("salud_financiera", "riesgo_financiero").forEach { nombre ->
            assertTrue(
                bloque.getVariable(nombre).defuzzifier is DefuzzifierCenterOfGravity,
                "$nombre no usa COG",
            )
        }
        bloque.ruleBlocks.values.forEach { rb ->
            assertTrue(rb.ruleActivationMethod is RuleActivationMethodMin, "${rb.name}: ACT no es MIN")
            assertTrue(rb.ruleAccumulationMethod is RuleAccumulationMethodMax, "${rb.name}: ACCU no es MAX")
        }
        val totalReglas = bloque.ruleBlocks.values.sumOf { it.rules.size }
        assertTrue(totalReglas >= 15, "Se esperaban al menos 15 reglas y hay $totalReglas")
    }

    // --- 2. Los seis casos del requerimiento

    @ParameterizedTest(name = "ahorro={0} deuda={1} emergencia={2}")
    @MethodSource("casos")
    fun `las salidas estan entre 0 y 100 y son finitas`(ahorro: Double, deuda: Double, meses: Double) {
        val resultado = evaluar(ahorro, deuda, meses)

        listOf(resultado.saludFinanciera, resultado.riesgoFinanciero).forEach { valor ->
            assertTrue(!valor.isNaN(), "NaN en $resultado")
            assertTrue(!valor.isInfinite(), "Infinito en $resultado")
            assertTrue(valor in 0.0..100.0, "Fuera de [0,100]: $valor en $resultado")
        }
    }

    // --- 3. Coherencia entre casos

    @Test
    fun `mayor ahorro y menor deuda produce mayor salud que alta deuda y cero emergencia`() {
        val sano = evaluar(35.0, 0.0, 10.0)
        val critico = evaluar(0.0, 60.0, 0.0)

        assertTrue(
            sano.saludFinanciera > critico.saludFinanciera,
            "salud sano=${sano.saludFinanciera} debería superar a salud critico=${critico.saludFinanciera}",
        )
    }

    @Test
    fun `mayor deuda y menor emergencia produce mayor riesgo`() {
        val riesgoso = evaluar(0.0, 60.0, 0.0)
        val seguro = evaluar(35.0, 0.0, 10.0)
        assertTrue(
            riesgoso.riesgoFinanciero > seguro.riesgoFinanciero,
            "riesgo riesgoso=${riesgoso.riesgoFinanciero} debería superar a riesgo seguro=${seguro.riesgoFinanciero}",
        )

        // Mismo ahorro: solo cambian deuda y emergencia.
        val masDeudaMenosEmergencia = evaluar(15.0, 60.0, 0.0)
        val menosDeudaMasEmergencia = evaluar(15.0, 5.0, 10.0)
        assertTrue(masDeudaMenosEmergencia.riesgoFinanciero > menosDeudaMasEmergencia.riesgoFinanciero)
    }

    // --- 4. Recorte de entradas

    @Test
    fun `una tasa de excedente negativa se recorta a 0 antes de evaluar`() {
        val negativa = evaluar(-25.0, 30.0, 4.0)
        val cero = evaluar(0.0, 30.0, 4.0)

        assertEquals(0.0, negativa.entradaEvaluada.tasaExcedente)
        // El valor real se conserva aparte del valor recortado que recibió el motor.
        assertEquals(-25.0, negativa.entradaOriginal.tasaExcedente)
        // Si realmente se recortó, el FCL recibió exactamente la misma entrada: resultados idénticos.
        assertEquals(cero.saludFinanciera, negativa.saludFinanciera)
        assertEquals(cero.riesgoFinanciero, negativa.riesgoFinanciero)
    }

    @Test
    fun `los valores por encima del maximo tambien se recortan`() {
        val exceso = evaluar(80.0, 150.0, 20.0)
        val limite = evaluar(50.0, 100.0, 12.0)

        assertEquals(EntradaDifusa(80.0, 150.0, 20.0), exceso.entradaOriginal)
        assertEquals(EntradaDifusa(50.0, 100.0, 12.0), exceso.entradaEvaluada)
        assertEquals(limite.saludFinanciera, exceso.saludFinanciera)
        assertEquals(limite.riesgoFinanciero, exceso.riesgoFinanciero)
    }

    @Test
    fun `entradas no finitas se rechazan`() {
        assertThrows<IllegalArgumentException> { EntradaDifusa(Double.NaN, 10.0, 3.0) }
        assertThrows<IllegalArgumentException> { EntradaDifusa(10.0, Double.POSITIVE_INFINITY, 3.0) }
    }

    // --- 5. Robustez del adaptador (estado compartido del FIS)

    @Test
    fun `una evaluacion no contamina a la siguiente`() {
        val primera = evaluar(0.0, 60.0, 0.0)
        evaluar(35.0, 0.0, 10.0)
        val tercera = evaluar(0.0, 60.0, 0.0)

        assertEquals(primera.saludFinanciera, tercera.saludFinanciera)
        assertEquals(primera.riesgoFinanciero, tercera.riesgoFinanciero)
    }

    @Test
    fun `evaluaciones concurrentes dan el mismo resultado que las secuenciales`() {
        val entradas = (0 until 400).map { i ->
            EntradaDifusa((i * 7 % 51).toDouble(), (i * 13 % 101).toDouble(), (i * 5 % 13).toDouble())
        }
        val secuencial = entradas.map { motor.evaluar(it) }

        val concurrente = IntStream.range(0, entradas.size).parallel()
            .mapToObj { motor.evaluar(entradas[it]) }
            .toList()

        assertEquals(secuencial, concurrente)
    }

    @Test
    fun `las reglas cubren todo el espacio de entrada`() {
        // DEFAULT := 0 en el FCL: si ninguna regla se activara, la salida seria 0. El COG de cualquier
        // conjunto acumulado de estas salidas es estrictamente positivo, asi que 0 delata un hueco.
        for (ahorro in 0..50 step 5) for (deuda in 0..100 step 10) for (meses in 0..12) {
            val r = evaluar(ahorro.toDouble(), deuda.toDouble(), meses.toDouble())
            assertTrue(r.saludFinanciera > 0.0, "Sin cobertura (salud) en $ahorro/$deuda/$meses")
            assertTrue(r.riesgoFinanciero > 0.0, "Sin cobertura (riesgo) en $ahorro/$deuda/$meses")
        }
    }

    // --- 6. Errores de carga

    @Test
    fun `un recurso FCL inexistente falla con un error claro`() {
        assertThrows<MotorDifusoException> { JFuzzyMotorDifusoAdapter("fuzzy/no-existe.fcl") }
    }

    companion object {
        private const val RECURSO = "fuzzy/finsana.fcl"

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
