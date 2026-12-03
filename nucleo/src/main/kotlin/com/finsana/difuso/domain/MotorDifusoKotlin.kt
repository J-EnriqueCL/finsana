package com.finsana.difuso.domain

import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

/**
 * Motor difuso de PRODUCCIÓN en Kotlin puro: implementa [MotorDifusoService] interpretando `finsana.fcl` sin jFuzzyLogic.
 * Es lo que usa la app Android; el backend sigue usando el adaptador de jFuzzyLogic.
 *
 * Reproduce, con las mismas comparaciones y el mismo orden de operaciones, el algoritmo que aplica jFuzzyLogic al FCL
 * (commit `1f421d1b17`): `MembershipFunctionPieceWiseLinear.membership`, `Rule.evaluate` (AND = MIN), activación MIN,
 * acumulación MAX y centro de gravedad sobre 1000 abscisas generadas por suma acumulada (`DefuzzifierContinuous`).
 *
 * **Evidencia de que es equivalente** (docs/ESTADO.md): igualdad de bits con los vectores dorados `v1` (generados con
 * jFuzzyLogic) y con el propio jFuzzyLogic ejecutándose en la JVM sobre una rejilla de entradas, en pruebas del backend. Que este
 * archivo y `MotorDifusoReferencia` (solo pruebas) compartan receta NO es la prueba: lo son jFuzzyLogic y los vectores.
 *
 * Solo admite el subconjunto de FCL que usa FinSana: términos lineales por tramos, `AND : MIN`, `ACT : MIN`, `ACCU : MAX`,
 * `METHOD : COG`, `RANGE` en las salidas y reglas `IF a IS t AND ... THEN s IS t`, sin negación, OR ni pesos. Cualquier otra
 * construcción lanza [MotorDifusoException] en lugar de interpretarse a medias.
 *
 * No tiene estado mutable tras construirse: es seguro usarlo desde varios hilos.
 *
 * @param bytesFcl contenido EXACTO del archivo FCL; la huella se calcula sobre estos bytes.
 */
class MotorDifusoKotlin(bytesFcl: ByteArray) : MotorDifusoService {

    constructor(fcl: String) : this(fcl.toByteArray(Charsets.UTF_8))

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

    /** Grado de soporte de una regla en una inferencia (incluye las de grado 0). */
    data class Activacion(val bloque: String, val numero: Int, val grado: Double)

    /** Salida cruda de la inferencia: valor de cada variable de salida y activación de todas las reglas. */
    class Salida(val valores: Map<String, Double>, val activaciones: List<Activacion>)

    override val huellaModelo: String = MessageDigest.getInstance("SHA-256").digest(bytesFcl).joinToString("") { "%02x".format(it) }

    private class Modelo(val entradas: Map<String, Variable>, val salidas: Map<String, Variable>, val reglas: List<Regla>)

    private val modelo: Modelo = interpretar(bytesFcl)

    val entradas: Map<String, Variable> get() = modelo.entradas
    val salidas: Map<String, Variable> get() = modelo.salidas
    val reglas: List<Regla> get() = modelo.reglas

    private fun interpretar(bytes: ByteArray): Modelo {
        val m = try {
            val texto = COMENTARIO.replace(String(bytes, Charsets.UTF_8), " ")
            Modelo(
                BLOQUE_FUZZIFY.findAll(texto).associate { it.groupValues[1] to variable(it.groupValues[1], it.groupValues[2], salida = false) },
                BLOQUE_DEFUZZIFY.findAll(texto).associate { it.groupValues[1] to variable(it.groupValues[1], it.groupValues[2], salida = true) },
                BLOQUE_REGLAS.findAll(texto).flatMap { bloque(it.groupValues[1], it.groupValues[2]) }.toList(),
            )
        } catch (e: IllegalArgumentException) {
            throw MotorDifusoException("No se pudo interpretar el FCL: ${e.message}", e)
        }
        if (m.entradas.isEmpty() || m.salidas.isEmpty() || m.reglas.isEmpty()) throw MotorDifusoException("El FCL no define entradas, salidas o reglas")
        val faltantes = listOf(ENTRADA_TASA, ENTRADA_CARGA, ENTRADA_COBERTURA).filter { it !in m.entradas } +
            listOf(SALIDA_SALUD, SALIDA_RIESGO).filter { it !in m.salidas }
        if (faltantes.isNotEmpty()) throw MotorDifusoException("El FCL no define las variables requeridas: $faltantes")
        return m
    }

    /** Abscisas de la discretización de una salida, en el orden en que se recorren (suma acumulada, como jFuzzyLogic). */
    fun abscisas(salida: String): DoubleArray {
        val r = requireNotNull(salidas.getValue(salida).rango)
        val minimo = r.start
        val paso = (r.endInclusive - minimo) / PUNTOS
        var x = minimo
        return DoubleArray(PUNTOS) { val actual = x; x += paso; actual }
    }

    private val abscisasPorSalida: Map<String, DoubleArray> = salidas.keys.associateWith { abscisas(it) }

    override fun evaluar(entrada: EntradaDifusa): ResultadoDifuso {
        // Recorte ANTES de evaluar: el modelo no recorta por sí mismo.
        val evaluada = entrada.recortada()
        val s = try {
            inferir(
                mapOf(ENTRADA_TASA to evaluada.tasaExcedente, ENTRADA_CARGA to evaluada.cargaDeuda, ENTRADA_COBERTURA to evaluada.coberturaEmergencia),
            )
        } catch (e: MotorDifusoException) {
            throw e
        } catch (e: RuntimeException) {
            throw MotorDifusoException("Falló la evaluación del FCL con entrada $evaluada", e)
        }

        // Si algún bloque no activó ninguna regla, la salida sería el DEFAULT del FCL (0): no es un resultado.
        val sinActivacion = s.activaciones.groupBy { it.bloque }.filterValues { reglas -> reglas.sumOf { it.grado } <= 0.0 }.keys
        if (sinActivacion.isNotEmpty()) {
            throw MotorDifusoException(
                "Ninguna regla del bloque ${sinActivacion.joinToString()} se activó para la entrada $evaluada; " +
                    "el valor por defecto del FCL no es un resultado válido",
            )
        }
        val salud = s.valores.getValue(SALIDA_SALUD)
        val riesgo = s.valores.getValue(SALIDA_RIESGO)
        if (!salud.isFinite() || !riesgo.isFinite()) {
            throw MotorDifusoException("El FCL devolvió un valor no finito (salud=$salud, riesgo=$riesgo) para la entrada $evaluada")
        }
        return ResultadoDifuso(
            saludFinanciera = salud,
            riesgoFinanciero = riesgo,
            entradaOriginal = entrada,
            entradaEvaluada = evaluada,
            reglasActivadas = s.activaciones.filter { it.grado > 0.0 }
                .map { ReglaActivada(it.bloque, it.numero, it.grado) }
                .sortedWith(compareBy({ it.bloque }, { it.numero })),
        )
    }

    /** Inferencia con entradas YA recortadas (el recorte es del dominio: [EntradaDifusa.recortada]). */
    fun inferir(valores: Map<String, Double>): Salida {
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

            // ACT : MIN y ACCU : MAX sobre cada abscisa (se recorre aunque el grado sea 0).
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
        /** `DefuzzifierContinuous.DEFAULT_NUMBER_OF_POINTS` (verificado en el bytecode de jFuzzyLogic: `sipush 1000`). */
        const val PUNTOS = 1000

        // Nombres de variable del FCL (no se renombran). Significado: tasa de excedente, carga comprometida de deuda y
        // cobertura de emergencia, respectivamente.
        const val ENTRADA_TASA = "tasa_ahorro"
        const val ENTRADA_CARGA = "deuda_ingreso"
        const val ENTRADA_COBERTURA = "meses_emergencia"
        const val SALIDA_SALUD = "salud_financiera"
        const val SALIDA_RIESGO = "riesgo_financiero"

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
