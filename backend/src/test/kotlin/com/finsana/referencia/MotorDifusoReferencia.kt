package com.finsana.referencia

import kotlin.math.max
import kotlin.math.min

/**
 * Reimplementación INDEPENDIENTE, solo para pruebas, del algoritmo que aplica jFuzzyLogic (commit `1f421d1b17`,
 * fijado en `build.gradle.kts`) a `finsana.fcl`. Se escribió leyendo el código fuente incluido en ese JAR:
 * `MembershipFunctionPieceWiseLinear.membership`, `Rule.evaluate`, `RuleActivationMethod.imply`,
 * `RuleAccumulationMethodMax`, `DefuzzifierContinuous.init` y `DefuzzifierCenterOfGravity.defuzzify`.
 *
 * No la usa producción. Sirve para comprobar que la semántica documentada en `referencia/vectores-dorados/README.md`
 * es completa (si esta clase reproduce los bits de jFuzzyLogic, un port que siga la misma receta también puede) y
 * para medir el efecto de variantes de discretización.
 *
 * Solo admite el subconjunto de FCL que usa FinSana: términos lineales por tramos con puntos (x, y), `AND : MIN`,
 * `ACT : MIN`, `ACCU : MAX`, `METHOD : COG`, `RANGE` en las salidas, reglas `IF a IS t AND ... THEN s IS t` sin
 * negación ni pesos. Cualquier otra construcción lanza una excepción en lugar de interpretarse a medias.
 */
internal class MotorDifusoReferencia(
    fcl: String,
    private val puntos: Int = PUNTOS_JFUZZYLOGIC,
    private val muestreo: Muestreo = Muestreo.ACUMULADO,
) {

    /** Cómo se generan las abscisas de la discretización de cada salida. */
    enum class Muestreo {
        /** Como jFuzzyLogic: `x = min` y luego `x += paso` en cada iteración (acumula error de redondeo). */
        ACUMULADO,

        /** `x = min + i * paso`: matemáticamente igual, distinto en bits. */
        INDEXADO,

        /** `x = min + (i + 0.5) * paso`: regla del punto medio, para aproximar la integral continua. */
        PUNTO_MEDIO,

        /** `x = min + i * paso` con `i = 0..puntos` (incluye el extremo superior: `puntos + 1` muestras). */
        INDEXADO_CON_EXTREMO,
    }

    class Termino(val nombre: String, val x: DoubleArray, val y: DoubleArray) {
        init {
            require(x.size == y.size && x.isNotEmpty()) { "Término $nombre mal formado" }
            for (i in 1 until x.size) require(x[i - 1] < x[i]) { "Término $nombre: abscisas no estrictamente crecientes" }
        }

        /** Misma semántica que `MembershipFunctionPieceWiseLinear.membership`: mismas comparaciones y mismo orden de operaciones. */
        fun mu(v: Double): Double {
            val n = x.size
            if (v <= x[0]) return y[0]
            if (v > x[n - 1]) return y[n - 1]
            for (i in 1 until n) {
                if (v <= x[i]) return y[i - 1] + (y[i] - y[i - 1]) * ((v - x[i - 1]) / (x[i] - x[i - 1]))
            }
            error("inalcanzable para v=$v")
        }
    }

    class Variable(val nombre: String, val terminos: Map<String, Termino>, val rango: ClosedFloatingPointRange<Double>?)

    class Regla(val bloque: String, val numero: Int, val antecedentes: List<Pair<String, String>>, val salida: String, val termino: String)

    data class Activacion(val bloque: String, val numero: Int, val grado: Double)

    class Salida(val valores: Map<String, Double>, val activaciones: List<Activacion>)

    val entradas: Map<String, Variable>
    val salidas: Map<String, Variable>
    val reglas: List<Regla>

    init {
        val texto = COMENTARIO.replace(fcl, " ")
        entradas = BLOQUE_FUZZIFY.findAll(texto).associate { it.groupValues[1] to variable(it.groupValues[1], it.groupValues[2], salida = false) }
        salidas = BLOQUE_DEFUZZIFY.findAll(texto).associate { it.groupValues[1] to variable(it.groupValues[1], it.groupValues[2], salida = true) }
        reglas = BLOQUE_REGLAS.findAll(texto).flatMap { bloque(it.groupValues[1], it.groupValues[2]) }.toList()
        require(entradas.isNotEmpty() && salidas.isNotEmpty() && reglas.isNotEmpty()) { "FCL sin entradas, salidas o reglas" }
    }

    /** Abscisas de la discretización de una salida, en el orden en que se recorren. */
    fun abscisas(salida: String): DoubleArray {
        val r = requireNotNull(salidas.getValue(salida).rango)
        val minimo = r.start
        val paso = (r.endInclusive - minimo) / puntos
        return when (muestreo) {
            Muestreo.ACUMULADO -> {
                var x = minimo
                DoubleArray(puntos) { val actual = x; x += paso; actual }
            }
            Muestreo.INDEXADO -> DoubleArray(puntos) { minimo + it * paso }
            Muestreo.PUNTO_MEDIO -> DoubleArray(puntos) { minimo + (it + 0.5) * paso }
            Muestreo.INDEXADO_CON_EXTREMO -> DoubleArray(puntos + 1) { minimo + it * paso }
        }
    }

    private val abscisasPorSalida: Map<String, DoubleArray> = salidas.keys.associateWith { abscisas(it) }

    /** Evalúa con entradas YA recortadas (el recorte es del dominio: `EntradaDifusa.recortada`). */
    fun evaluar(valores: Map<String, Double>): Salida {
        val acumulado = abscisasPorSalida.mapValues { DoubleArray(it.value.size) }
        val activaciones = ArrayList<Activacion>(reglas.size)
        for (regla in reglas) {
            // AND : MIN. MIN es exacto y asociativo: el orden del árbol de la expresión no cambia el resultado.
            var grado = Double.NaN
            for ((variable, termino) in regla.antecedentes) {
                val m = entradas.getValue(variable).terminos.getValue(termino).mu(valores.getValue(variable))
                grado = if (grado.isNaN()) m else min(grado, m)
            }
            grado *= 1.0 // Rule.evaluate multiplica por el peso (1.0 por defecto)
            activaciones += Activacion(regla.bloque, regla.numero, grado)

            // ACT : MIN y ACCU : MAX sobre cada abscisa (RuleActivationMethod.imply; se recorre aunque el grado sea 0).
            val consecuente = salidas.getValue(regla.salida).terminos.getValue(regla.termino)
            val xs = abscisasPorSalida.getValue(regla.salida)
            val ys = acumulado.getValue(regla.salida)
            for (i in xs.indices) ys[i] = max(ys[i], min(grado, consecuente.mu(xs[i])))
        }

        // COG: sumas en orden de índice (DefuzzifierCenterOfGravity.defuzzify). Suma 0 => NaN (sin activación).
        val resultado = acumulado.mapValues { (salida, ys) ->
            val xs = abscisasPorSalida.getValue(salida)
            var suma = 0.0
            var ponderada = 0.0
            for (i in ys.indices) {
                suma += ys[i]
                ponderada += xs[i] * ys[i]
            }
            if (suma <= 0) Double.NaN else ponderada / suma
        }
        return Salida(resultado, activaciones)
    }

    private fun variable(nombre: String, cuerpo: String, salida: Boolean): Variable {
        val terminos = TERMINO.findAll(cuerpo).associate { t ->
            val pares = PUNTO.findAll(t.groupValues[2]).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
            t.groupValues[1] to Termino(t.groupValues[1], pares.map { it.first }.toDoubleArray(), pares.map { it.second }.toDoubleArray())
        }
        require(terminos.isNotEmpty()) { "Variable $nombre sin términos" }
        if (!salida) return Variable(nombre, terminos, null)
        require(Regex("""METHOD\s*:\s*COG\s*;""").containsMatchIn(cuerpo)) { "Salida $nombre: solo se admite COG" }
        val rango = RANGO.find(cuerpo)?.let { it.groupValues[1].toDouble()..it.groupValues[2].toDouble() }
            // Sin RANGE, jFuzzyLogic usa el mínimo y el máximo de las abscisas de los términos (Variable.estimateUniverse).
            ?: (terminos.values.minOf { it.x.first() }..terminos.values.maxOf { it.x.last() })
        return Variable(nombre, terminos, rango)
    }

    private fun bloque(nombre: String, cuerpo: String): Sequence<Regla> {
        mapOf("AND" to "MIN", "ACT" to "MIN", "ACCU" to "MAX").forEach { (clave, valor) ->
            require(Regex("""\b$clave\s*:\s*$valor\s*;""").containsMatchIn(cuerpo)) { "Bloque $nombre: se exige $clave : $valor" }
        }
        require(!Regex("""\b(OR|NOT|WITH)\b""").containsMatchIn(cuerpo)) { "Bloque $nombre: OR, NOT y WITH no están soportados" }
        return REGLA.findAll(cuerpo).map { r ->
            val antecedentes = r.groupValues[2].split(Regex("""\s+AND\s+""")).map {
                val m = requireNotNull(ANTECEDENTE.matchEntire(it.trim())) { "Antecedente no soportado: $it" }
                m.groupValues[1] to m.groupValues[2]
            }
            Regla(nombre, r.groupValues[1].toInt(), antecedentes, r.groupValues[3], r.groupValues[4])
        }
    }

    companion object {
        /** `DefuzzifierContinuous.DEFAULT_NUMBER_OF_POINTS` (verificado en el bytecode: `sipush 1000`). */
        const val PUNTOS_JFUZZYLOGIC = 1000

        private val COMENTARIO = Regex("""\(\*.*?\*\)""", RegexOption.DOT_MATCHES_ALL)
        private val BLOQUE_FUZZIFY = Regex("""\bFUZZIFY\s+(\w+)(.*?)END_FUZZIFY""", RegexOption.DOT_MATCHES_ALL)
        private val BLOQUE_DEFUZZIFY = Regex("""\bDEFUZZIFY\s+(\w+)(.*?)END_DEFUZZIFY""", RegexOption.DOT_MATCHES_ALL)
        private val BLOQUE_REGLAS = Regex("""\bRULEBLOCK\s+(\w+)(.*?)END_RULEBLOCK""", RegexOption.DOT_MATCHES_ALL)
        private val TERMINO = Regex("""TERM\s+(\w+)\s*:=\s*((?:\(\s*[-\d.]+\s*,\s*[-\d.]+\s*\)\s*)+);""")
        private val PUNTO = Regex("""\(\s*([-\d.]+)\s*,\s*([-\d.]+)\s*\)""")
        private val RANGO = Regex("""RANGE\s*:=\s*\(\s*([-\d.]+)\s*\.\.\s*([-\d.]+)\s*\)""")
        private val REGLA = Regex("""RULE\s+(\d+)\s*:\s*IF\s+(.*?)\s+THEN\s+(\w+)\s+IS\s+(\w+)\s*;""", RegexOption.DOT_MATCHES_ALL)
        private val ANTECEDENTE = Regex("""(\w+)\s+IS\s+(\w+)""")
    }
}
