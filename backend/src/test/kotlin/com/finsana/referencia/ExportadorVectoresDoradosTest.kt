package com.finsana.referencia

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.ResultadoDifuso
import com.finsana.difuso.infrastructure.JFuzzyMotorDifusoAdapter
import com.finsana.finanzas.domain.Calculo
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.Fixtures
import com.finsana.finanzas.domain.FlujoPeriodo
import com.finsana.finanzas.domain.GastoReferenciaService
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.MotivoNoCalculo
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.Niveles
import com.finsana.finanzas.domain.ParametrosModelo
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.ReferenciaGasto
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.finanzas.domain.TotalMovimientos
import com.finsana.finanzas.domain.TransaccionesDirectas
import com.finsana.finanzas.domain.VersionModelo
import io.mockk.every
import io.mockk.mockk
import net.sourceforge.jFuzzyLogic.FIS
import net.sourceforge.jFuzzyLogic.defuzzifier.DefuzzifierContinuous
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.core.io.ClassPathResource
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.time.YearMonth
import java.util.Random
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * EXPORTADOR de vectores dorados y estudio del motor (etapa 1 de la evaluación offline). No es parte de la suite
 * normal: solo se ejecuta con la variable de entorno `FINSANA_EXPORTAR_VECTORES=1` (sin ella JUnit la omite).
 *
 * - Usa el código de PRODUCCIÓN como referencia (adaptador jFuzzyLogic, `IndicadorFinancieroService`,
 *   `GastoReferenciaService`, `ParametrosModelo`, `Niveles`) y no lo modifica.
 * - No levanta Spring, no abre conexiones a bases de datos y no escribe datos en ninguna.
 * - Todos los datos son sintéticos (rejillas, casos construidos y pseudoaleatorios con semilla fija): no hay datos
 *   personales. Los archivos no llevan marcas de tiempo, de modo que dos ejecuciones producen los mismos bytes.
 * - Destino: `referencia/vectores-dorados/v1` en la raíz del repositorio, o `FINSANA_VECTORES_DIR`.
 *
 * Formato documentado en `referencia/vectores-dorados/README.md`.
 *
 * Ejecución (PowerShell, desde `backend`):
 * `$env:FINSANA_EXPORTAR_VECTORES='1'; .\gradlew.bat test --tests com.finsana.referencia.ExportadorVectoresDoradosTest --rerun`
 */
@EnabledIfEnvironmentVariable(named = "FINSANA_EXPORTAR_VECTORES", matches = "1")
class ExportadorVectoresDoradosTest {

    private val bytesFcl: ByteArray = ClassPathResource(RECURSO_FCL).inputStream.use { it.readBytes() }
    private val motor = JFuzzyMotorDifusoAdapter(RECURSO_FCL)
    private val referencia = MotorDifusoReferencia(String(bytesFcl, UTF_8))
    private val destino: Path =
        Path.of(System.getenv("FINSANA_VECTORES_DIR") ?: "../referencia/vectores-dorados/v1").toAbsolutePath().normalize()

    private val archivos = mutableListOf<Triple<String, String, Int>>() // nombre, sha256, casos
    private val estudio = linkedMapOf<String, String>() // clave -> JSON ya serializado

    @Test
    fun `exporta vectores dorados y el estudio del motor`() {
        Files.createDirectories(destino)
        assertEquals(HUELLA_FCL_V1, JFuzzyMotorDifusoAdapter.sha256Hex(bytesFcl), "El FCL no es la versión 1: no se exporta")

        exportarMembresia()
        val frontera = conjuntoFrontera()
        val aleatorio = conjuntoAleatorio()
        val casos = conjuntoCasos()
        exportarMotor("motor-casos.json", "Seis casos de FuzzyEngineIntegrationTest y casos de recorte.", casos)
        exportarMotor("motor-frontera.json", "Producto cartesiano de vértices de cada término, ±0.01 y puntos medios.", frontera)
        exportarMotor("motor-aleatorio.json", "Entradas pseudoaleatorias con 2 decimales (java.util.Random, semilla $SEMILLA).", aleatorio)
        estudiarRejilla()
        estudiarVariantes(frontera + aleatorio)
        estudiarDiscretizacionContinua(aleatorio.take(MUESTRA_CONTINUA))
        exportarPuntajes()
        exportarIndicadores()
        exportarGastoReferencia()
        escribirEstudio()
        escribirManifiesto()
    }

    // ------------------------------------------------------------------ membresía

    private fun exportarMembresia() {
        val fis = requireNotNull(FIS.load(ByteArrayInputStream(bytesFcl), false))
        val bloque = fis.getFunctionBlock("finsana")
        var maxDif = 0.0
        var distintos = 0L
        var total = 0L
        val sb = StringBuilder()
        sb.append("{\"descripcion\":").append(s("Pertenencia calculada por jFuzzyLogic. Entradas: cada valor con 2 decimales del universo (exhaustivo). Salidas: en las abscisas reales de la discretización."))
        sb.append(",\n\"entradas\":[\n")
        referencia.entradas.values.forEachIndexed { iv, variable ->
            val jv = bloque.getVariable(variable.nombre)
            jv.estimateUniverse()
            val maxCent = BigDecimal.valueOf(jv.universeMax).movePointRight(2).intValueExact()
            if (iv > 0) sb.append(",\n")
            sb.append("{\"variable\":").append(s(variable.nombre))
                .append(",\"universo\":[").append(n(jv.universeMin)).append(',').append(n(jv.universeMax)).append(']')
                .append(",\"x\":{\"desdeCentesimas\":0,\"hastaCentesimas\":").append(maxCent)
                .append(",\"regla\":").append(s("x_i = BigDecimal(i).movePointLeft(2).toDouble()"))
                .append("},\"terminos\":{")
            variable.terminos.values.forEachIndexed { it, termino ->
                val mf = jv.getMembershipFunction(termino.nombre)
                if (it > 0) sb.append(',')
                sb.append('\n').append(s(termino.nombre)).append(":[")
                for (c in 0..maxCent) {
                    val x = BigDecimal.valueOf(c.toLong(), 2).toDouble()
                    val real = mf.membership(x)
                    val propio = termino.mu(x)
                    total++
                    if (real.toRawBits() != propio.toRawBits()) distintos++
                    maxDif = maxOf(maxDif, abs(real - propio))
                    if (c > 0) sb.append(',')
                    sb.append(n(real))
                }
                sb.append(']')
            }
            sb.append("}}")
        }
        sb.append("\n],\n\"salidas\":[\n")
        referencia.salidas.values.forEachIndexed { iv, variable ->
            val jv = bloque.getVariable(variable.nombre)
            val defuzz = jv.defuzzifier as DefuzzifierContinuous
            val xs = referencia.abscisas(variable.nombre)
            assertEquals(MotorDifusoReferencia.PUNTOS_JFUZZYLOGIC, defuzz.length, "puntos de discretización de ${variable.nombre}")
            assertEquals(variable.rango!!.start, defuzz.min)
            assertEquals((variable.rango.endInclusive - variable.rango.start) / defuzz.length, defuzz.stepSize)
            if (iv > 0) sb.append(",\n")
            sb.append("{\"variable\":").append(s(variable.nombre))
                .append(",\"rango\":[").append(n(defuzz.min)).append(',').append(n(defuzz.max)).append(']')
                .append(",\"puntos\":").append(defuzz.length)
                .append(",\"paso\":").append(n(defuzz.stepSize))
                .append(",\"regla\":").append(s("x_0 = min; x_{i+1} = x_i + paso (suma acumulada en double, sin incluir max)"))
                .append(",\n\"x\":[").append(xs.joinToString(",") { n(it) }).append(']')
                .append(",\"terminos\":{")
            variable.terminos.values.forEachIndexed { it, termino ->
                val mf = jv.getMembershipFunction(termino.nombre)
                if (it > 0) sb.append(',')
                sb.append('\n').append(s(termino.nombre)).append(":[")
                xs.forEachIndexed { i, x ->
                    val real = mf.membership(x)
                    val propio = termino.mu(x)
                    total++
                    if (real.toRawBits() != propio.toRawBits()) distintos++
                    maxDif = maxOf(maxDif, abs(real - propio))
                    if (i > 0) sb.append(',')
                    sb.append(n(real))
                }
                sb.append(']')
            }
            sb.append("}}")
        }
        sb.append("\n]}\n")
        escribir("membresia.json", sb.toString(), total.toInt())
        estudio["membresia_referencia_vs_jfuzzylogic"] =
            "{\"valores\":$total,\"bitsDistintos\":$distintos,\"maxDiferenciaAbsoluta\":${n(maxDif)}}"
    }

    // ------------------------------------------------------------------ conjuntos de entradas

    private data class Entrada(val tasa: String, val carga: String, val cobertura: String) {
        fun difusa() = EntradaDifusa(BigDecimal(tasa).toDouble(), BigDecimal(carga).toDouble(), BigDecimal(cobertura).toDouble())
    }

    /** Vértices de todos los términos de cada entrada, ±0.01, y puntos medios entre vértices consecutivos. */
    private fun valoresFrontera(variable: String): List<String> {
        val vertices = referencia.entradas.getValue(variable).terminos.values
            .flatMap { t -> t.x.map { BigDecimal.valueOf(it).setScale(2) } }.toSortedSet()
        val paso = BigDecimal("0.01")
        val valores = sortedSetOf<BigDecimal>()
        vertices.forEach { valores += it - paso; valores += it; valores += it + paso }
        vertices.zipWithNext().forEach { (a, b) -> valores += (a + b).divide(BigDecimal(2), 2, RoundingMode.HALF_UP) }
        return valores.map { it.toPlainString() }
    }

    private fun conjuntoFrontera(): List<Entrada> {
        val t = valoresFrontera("tasa_ahorro")
        val d = valoresFrontera("deuda_ingreso")
        val c = valoresFrontera("meses_emergencia")
        return t.flatMap { a -> d.flatMap { b -> c.map { e -> Entrada(a, b, e) } } }
    }

    private fun conjuntoAleatorio(): List<Entrada> {
        val r = Random(SEMILLA)
        fun cent(desde: Int, hasta: Int) = BigDecimal.valueOf((desde + r.nextInt(hasta - desde + 1)).toLong(), 2).toPlainString()
        // Rangos algo más amplios que los universos para incluir recortes (p. ej. excedente negativo).
        return List(CASOS_ALEATORIOS) { Entrada(cent(-2_000, 6_000), cent(0, 12_000), cent(0, 1_500)) }
    }

    private fun conjuntoCasos(): List<Entrada> = listOf(
        Entrada("0.00", "60.00", "0.00"), Entrada("10.00", "30.00", "2.00"), Entrada("15.00", "25.00", "4.00"),
        Entrada("30.00", "55.00", "1.00"), Entrada("2.00", "5.00", "8.00"), Entrada("35.00", "0.00", "10.00"),
        // Recortes (mismos valores que FuzzyEngineIntegrationTest) y extremos exactos de los universos.
        Entrada("-25.00", "30.00", "4.00"), Entrada("0.00", "30.00", "4.00"),
        Entrada("80.00", "150.00", "20.00"), Entrada("50.00", "100.00", "12.00"),
        Entrada("-100.00", "0.00", "0.00"), Entrada("50.01", "100.01", "12.01"),
    )

    // ------------------------------------------------------------------ motor

    private class Estadistica {
        var casos = 0L
        var bitsIguales = 0L
        var maxAbs = 0.0
        var sumaAbs = 0.0
        var cambiosOriginal = 0L
        var cambiosMostrado = 0L
        var cambiosNivel = 0L

        fun registrar(real: Double, otro: Double, nivel: (BigDecimal) -> Any) {
            casos++
            if (real.toRawBits() == otro.toRawBits()) bitsIguales++
            val d = abs(real - otro)
            maxAbs = maxOf(maxAbs, d)
            sumaAbs += d
            if (ParametrosModelo.puntajeOriginal(real) != ParametrosModelo.puntajeOriginal(otro)) cambiosOriginal++
            val mr = ParametrosModelo.puntajeMostrado(real)
            val mo = ParametrosModelo.puntajeMostrado(otro)
            if (mr != mo) cambiosMostrado++
            if (nivel(mr) != nivel(mo)) cambiosNivel++
        }

        fun json() = "{\"casos\":$casos,\"bitsIguales\":$bitsIguales,\"maxDiferenciaAbsoluta\":${n(maxAbs)}," +
            "\"mediaDiferenciaAbsoluta\":${n(if (casos == 0L) 0.0 else sumaAbs / casos)},\"cambiosPuntajeOriginal6\":$cambiosOriginal," +
            "\"cambiosPuntajeMostrado2\":$cambiosMostrado,\"cambiosNivel\":$cambiosNivel}"
    }

    /** Distancia mínima (valor exacto del double) a una frontera de redondeo HALF_UP y conteos cercanos a ella. */
    private class Fronteras {
        var casos = 0L
        val minimo = DoubleArray(2) { Double.MAX_VALUE } // escala 2, escala 6
        val bajo1e9 = LongArray(2)
        val bajo1e12 = LongArray(2)
        val valueOfDistintoDeExacto = LongArray(2)

        fun registrar(d: Double) {
            casos++
            intArrayOf(2, 6).forEachIndexed { k, escala ->
                val exacto = BigDecimal(d)
                val escalado = exacto.movePointRight(escala)
                val fraccion = escalado - escalado.setScale(0, RoundingMode.FLOOR)
                val distancia = (fraccion - BigDecimal("0.5")).abs().movePointLeft(escala).toDouble()
                minimo[k] = minOf(minimo[k], distancia)
                if (distancia < 1e-9) bajo1e9[k]++
                if (distancia < 1e-12) bajo1e12[k]++
                if (BigDecimal.valueOf(d).setScale(escala, RoundingMode.HALF_UP) != exacto.setScale(escala, RoundingMode.HALF_UP)) {
                    valueOfDistintoDeExacto[k]++
                }
            }
        }

        fun json() = "{\"casos\":$casos," + listOf(2, 6).mapIndexed { k, e ->
            "\"escala$e\":{\"distanciaMinima\":${n(minimo[k])},\"casosAMenosDe1e-9\":${bajo1e9[k]},\"casosAMenosDe1e-12\":${bajo1e12[k]}," +
                "\"valueOfDistintoDeValorExacto\":${valueOfDistintoDeExacto[k]}}"
        }.joinToString(",") + "}"
    }

    private val fronteras = Fronteras()
    private val refSalud = Estadistica()
    private val refRiesgo = Estadistica()
    private var trazasDistintas = 0L
    private var trazasComparadas = 0L

    private fun compararConReferencia(r: ResultadoDifuso) {
        val e = r.entradaEvaluada
        val propio = referencia.evaluar(mapOf("tasa_ahorro" to e.tasaExcedente, "deuda_ingreso" to e.cargaDeuda, "meses_emergencia" to e.coberturaEmergencia))
        refSalud.registrar(r.saludFinanciera, propio.valores.getValue("salud_financiera"), Niveles::salud)
        refRiesgo.registrar(r.riesgoFinanciero, propio.valores.getValue("riesgo_financiero"), Niveles::riesgo)
        val trazaPropia = propio.activaciones.filter { it.grado > 0.0 }.sortedWith(compareBy({ it.bloque }, { it.numero }))
            .map { Triple(it.bloque, it.numero, it.grado.toRawBits()) }
        val trazaReal = r.reglasActivadas.map { Triple(it.bloque, it.numero, it.grado.toRawBits()) }
        trazasComparadas++
        if (trazaPropia != trazaReal) trazasDistintas++
        fronteras.registrar(r.saludFinanciera)
        fronteras.registrar(r.riesgoFinanciero)
    }

    private fun puntajeJson(bruto: Double, nivel: (BigDecimal) -> Any): String {
        val mostrado = ParametrosModelo.puntajeMostrado(bruto)
        return "{\"bruto\":${n(bruto)},\"original\":${s(ParametrosModelo.puntajeOriginal(bruto).toPlainString())}," +
            "\"mostrado\":${s(mostrado.toPlainString())},\"nivel\":${s(nivel(mostrado).toString())}}"
    }

    private fun exportarMotor(nombre: String, descripcion: String, entradas: List<Entrada>) {
        val sb = StringBuilder()
        sb.append("{\"descripcion\":").append(s(descripcion)).append(",\"casos\":[\n")
        entradas.forEachIndexed { i, entrada ->
            val r = motor.evaluar(entrada.difusa())
            assertTrue(r.saludFinanciera.isFinite() && r.riesgoFinanciero.isFinite() && r.reglasActivadas.isNotEmpty())
            compararConReferencia(r)
            if (i > 0) sb.append(",\n")
            val ev = r.entradaEvaluada
            sb.append("{\"e\":[").append(s(entrada.tasa)).append(',').append(s(entrada.carga)).append(',').append(s(entrada.cobertura)).append(']')
                .append(",\"ev\":[").append(n(ev.tasaExcedente)).append(',').append(n(ev.cargaDeuda)).append(',').append(n(ev.coberturaEmergencia)).append(']')
                .append(",\"salud\":").append(puntajeJson(r.saludFinanciera, Niveles::salud))
                .append(",\"riesgo\":").append(puntajeJson(r.riesgoFinanciero, Niveles::riesgo))
                .append(",\"traza\":[")
                .append(r.reglasActivadas.joinToString(",") {
                    "[${s(it.bloque)},${it.numero},${n(it.grado)},${s(BigDecimal.valueOf(it.grado).setScale(6, RoundingMode.HALF_UP).toPlainString())}]"
                })
                .append("]}")
        }
        sb.append("\n]}\n")
        escribir(nombre, sb.toString(), entradas.size)
    }

    /** Rejilla regular grande: solo estadísticas (no se guarda caso a caso). */
    private fun estudiarRejilla() {
        // Sin tiempos de ejecución: el estudio también debe salir idéntico en cada ejecución.
        var casos = 0L
        for (i in 0..100) for (j in 0..100) for (k in 0..48) {
            val e = EntradaDifusa(BigDecimal.valueOf(i * 50L, 2).toDouble(), BigDecimal.valueOf(j.toLong()).toDouble(), BigDecimal.valueOf(k * 25L, 2).toDouble())
            compararConReferencia(motor.evaluar(e))
            casos++
        }
        estudio["rejilla"] = "{\"descripcion\":${s("tasa 0..50 paso 0.5, carga 0..100 paso 1, cobertura 0..12 paso 0.25")},\"casos\":$casos}"
    }

    /** Variantes de implementación "razonables" que un port podría elegir por error, contra jFuzzyLogic. */
    private fun estudiarVariantes(entradas: List<Entrada>) {
        val variantes = linkedMapOf(
            "indexado_x_igual_min_mas_i_por_paso" to MotorDifusoReferencia(String(bytesFcl, UTF_8), muestreo = MotorDifusoReferencia.Muestreo.INDEXADO),
            "indexado_con_extremo_1001_puntos" to MotorDifusoReferencia(String(bytesFcl, UTF_8), muestreo = MotorDifusoReferencia.Muestreo.INDEXADO_CON_EXTREMO),
        )
        val json = variantes.map { (nombre, variante) ->
            val salud = Estadistica()
            val riesgo = Estadistica()
            entradas.forEach { entrada ->
                val r = motor.evaluar(entrada.difusa())
                val e = r.entradaEvaluada
                val v = variante.evaluar(mapOf("tasa_ahorro" to e.tasaExcedente, "deuda_ingreso" to e.cargaDeuda, "meses_emergencia" to e.coberturaEmergencia))
                salud.registrar(r.saludFinanciera, v.valores.getValue("salud_financiera"), Niveles::salud)
                riesgo.registrar(r.riesgoFinanciero, v.valores.getValue("riesgo_financiero"), Niveles::riesgo)
            }
            "${s(nombre)}:{\"salud\":${salud.json()},\"riesgo\":${riesgo.json()}}"
        }
        estudio["variantes_vs_jfuzzylogic"] = "{\"conjunto\":${s("motor-frontera + motor-aleatorio")},${json.joinToString(",")}}"
    }

    /** Distancia entre el COG discreto de jFuzzyLogic y una aproximación fina de la integral continua. */
    private fun estudiarDiscretizacionContinua(entradas: List<Entrada>) {
        val puntos = 100_000
        val fino = MotorDifusoReferencia(String(bytesFcl, UTF_8), puntos = puntos, muestreo = MotorDifusoReferencia.Muestreo.PUNTO_MEDIO)
        val salud = Estadistica()
        val riesgo = Estadistica()
        entradas.forEach { entrada ->
            val r = motor.evaluar(entrada.difusa())
            val e = r.entradaEvaluada
            val v = fino.evaluar(mapOf("tasa_ahorro" to e.tasaExcedente, "deuda_ingreso" to e.cargaDeuda, "meses_emergencia" to e.coberturaEmergencia))
            salud.registrar(r.saludFinanciera, v.valores.getValue("salud_financiera"), Niveles::salud)
            riesgo.registrar(r.riesgoFinanciero, v.valores.getValue("riesgo_financiero"), Niveles::riesgo)
        }
        estudio["discretizacion_jfuzzylogic_vs_continua"] =
            "{\"descripcion\":${s("COG de jFuzzyLogic (1000 puntos, suma izquierda) contra punto medio con $puntos puntos")}," +
            "\"casos\":${entradas.size},\"salud\":${salud.json()},\"riesgo\":${riesgo.json()}}"
    }

    // ------------------------------------------------------------------ puntajes y niveles

    private fun exportarPuntajes() {
        val bases = listOf(
            0.0, 100.0, 20.0, 19.99, 19.995, 39.995, 59.995, 79.995, 34.995, 64.995, 99.995, 0.005, 12.345, 2.675, 1.005,
            0.0000005, 12.3456785, 50.0000005, 0.1 + 0.2, 1.0 / 3.0, 2.0 / 3.0, 45.5, 50.0, 64.99499999999999,
        )
        val valores = bases.flatMap { listOf(Math.nextDown(it), it, Math.nextUp(it)) }.filter { it in 0.0..100.0 }.distinct()
        val sb = StringBuilder()
        sb.append("{\"descripcion\":").append(s("Puntaje bruto (double) -> Double.toString -> BigDecimal.valueOf -> setScale(2|6, HALF_UP); nivel sobre el de 2 decimales."))
        sb.append(",\"casos\":[\n")
        valores.forEachIndexed { i, d ->
            val mostrado = ParametrosModelo.puntajeMostrado(d)
            if (i > 0) sb.append(",\n")
            sb.append("{\"bruto\":").append(n(d)).append(",\"corto\":").append(s(d.toString()))
                .append(",\"exacto\":").append(s(BigDecimal(d).toPlainString()))
                .append(",\"original\":").append(s(ParametrosModelo.puntajeOriginal(d).toPlainString()))
                .append(",\"mostrado\":").append(s(mostrado.toPlainString()))
                .append(",\"nivelSalud\":").append(s(Niveles.salud(mostrado).name))
                .append(",\"nivelRiesgo\":").append(s(Niveles.riesgo(mostrado).name)).append('}')
        }
        sb.append("\n]}\n")
        escribir("puntajes.json", sb.toString(), valores.size)
    }

    // ------------------------------------------------------------------ indicadores

    private val indicadores = IndicadorFinancieroService()

    private fun calculoJson(c: Calculo): String = when (c) {
        is Calculo.Valor -> "{\"valor\":${s(c.valor.toPlainString())}}"
        is Calculo.NoCalculable -> "{\"noCalculable\":${s(c.motivo.name)}}"
    }

    private fun importeAleatorio(r: Random): String {
        val digitos = 1 + r.nextInt(14) // hasta 14 dígitos en centésimas: 999999999999.99 como máximo
        val sb = StringBuilder()
        repeat(digitos) { sb.append(r.nextInt(10)) }
        return BigDecimal(sb.toString()).movePointLeft(2).setScale(2).toPlainString()
    }

    private fun exportarIndicadores() {
        val casos = mutableListOf<String>()
        fun flujo(i: String, c: String, p: String) {
            val f = FlujoPeriodo(BigDecimal(i), BigDecimal(c), BigDecimal(p))
            casos += "{\"tipo\":\"tasaExcedente\",\"entrada\":{\"ingresosNetos\":${s(i)},\"gastosConsumo\":${s(c)},\"pagosDeudaReales\":${s(p)}}," +
                "\"egresosTotales\":${s(f.egresosTotales.toPlainString())},\"excedente\":${s(f.excedente.toPlainString())},\"resultado\":${calculoJson(indicadores.tasaExcedente(f))}}"
        }
        fun carga(cuotas: String, ingresos: String) {
            casos += "{\"tipo\":\"cargaDeuda\",\"entrada\":{\"cuotasPrevistas\":${s(cuotas)},\"ingresosNetos\":${s(ingresos)}}," +
                "\"resultado\":${calculoJson(indicadores.cargaDeuda(BigDecimal(cuotas), BigDecimal(ingresos)))}}"
        }
        fun cobertura(reserva: String, esencial: String?, cuotas: String) {
            val ref = if (esencial == null) {
                ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO)
            } else {
                ReferenciaGasto.Disponible(MetodoGastoReferencia.ESTIMADO_USUARIO, emptyList(), BigDecimal(esencial), BigDecimal(cuotas))
            }
            casos += "{\"tipo\":\"coberturaEmergencia\",\"entrada\":{\"reservaEmergencia\":${s(reserva)},\"gastoEsencialMensual\":${esencial?.let { s(it) } ?: "null"}," +
                "\"cuotasPrevistas\":${s(cuotas)}},\"resultado\":${calculoJson(indicadores.coberturaEmergencia(BigDecimal(reserva), ref))}}"
        }
        fun deudaActivos(totales: String, liquidos: String, inversiones: String, reserva: String, saldoDeudas: String, pasivos: String) {
            val p = PosicionPatrimonial(BigDecimal(totales), BigDecimal(liquidos), BigDecimal(inversiones), BigDecimal(reserva), BigDecimal(saldoDeudas), BigDecimal(pasivos), BigDecimal.ZERO)
            casos += "{\"tipo\":\"deudaActivos\",\"entrada\":{\"activosTotales\":${s(totales)},\"activosLiquidos\":${s(liquidos)},\"inversiones\":${s(inversiones)}," +
                "\"reservaEmergencia\":${s(reserva)},\"saldoDeudas\":${s(saldoDeudas)},\"pasivosRegistrados\":${s(pasivos)}},\"pasivosTotales\":${s(p.pasivosTotales.toPlainString())}," +
                "\"resultado\":${calculoJson(indicadores.deudaActivos(p))}}"
        }

        // Casos construidos: empates HALF_UP positivos y negativos, cero con signo, divisor 0, magnitudes extremas.
        flujo("8.00", "7.00", "0.00"); flujo("800.00", "799.00", "0.00"); flujo("800.00", "801.00", "0.00")
        flujo("800.00", "800.01", "0.00"); flujo("100000.00", "100000.01", "0.00"); flujo("3.00", "2.00", "0.00")
        flujo("3.00", "1.00", "0.00"); flujo("3.00", "4.00", "0.00"); flujo("0.00", "10.00", "0.00"); flujo("0.00", "0.00", "0.00")
        flujo("1000.00", "600.00", "250.50"); flujo("999999999999.99", "0.00", "0.00"); flujo("999999999999.99", "999999999999.98", "0.00")
        flujo("0.01", "999999999999.99", "999999999999.99"); flujo("0.03", "0.01", "0.01")
        carga("36.00", "100.00"); carga("1.00", "3.00"); carga("2.00", "3.00"); carga("1.00", "8.00"); carga("0.01", "800.00")
        carga("0.01", "400.00"); carga("5.00", "0.00"); carga("0.00", "0.00"); carga("999999999999.99", "0.01"); carga("0.00", "100.00")
        cobertura("1.00", "8.00", "0.00"); cobertura("100.00", "0.00", "0.00"); cobertura("7200.00", "1500.00", "900.00")
        cobertura("0.00", "1.00", "0.00"); cobertura("1.00", "3.00", "0.00"); cobertura("2.00", "3.00", "0.00"); cobertura("5.00", null, "0.00")
        cobertura("999999999999.99", "0.01", "0.00"); cobertura("0.01", "0.00", "999999999999.99"); cobertura("1.00", "0.00", "8.00")
        deudaActivos("0.00", "0.00", "0.00", "0.00", "100.00", "0.00"); deudaActivos("800.00", "0.00", "0.00", "0.00", "1.00", "0.00")
        deudaActivos("100000.00", "10000.00", "5000.00", "7200.00", "20000.00", "5000.00"); deudaActivos("3.00", "0.00", "0.00", "0.00", "0.50", "0.50")

        // Casos pseudoaleatorios con magnitudes de 0.01 a 999999999999.99.
        val r = Random(SEMILLA + 1)
        repeat(CASOS_INDICADOR) {
            flujo(importeAleatorio(r), importeAleatorio(r), importeAleatorio(r))
            carga(importeAleatorio(r), importeAleatorio(r))
            cobertura(importeAleatorio(r), importeAleatorio(r), importeAleatorio(r))
            val totales = BigDecimal(importeAleatorio(r))
            val liquidos = totales.multiply(BigDecimal.valueOf(r.nextInt(101).toLong(), 2)).setScale(2, RoundingMode.DOWN)
            val inversiones = (totales - liquidos).multiply(BigDecimal.valueOf(r.nextInt(101).toLong(), 2)).setScale(2, RoundingMode.DOWN)
            val reserva = liquidos.multiply(BigDecimal.valueOf(r.nextInt(101).toLong(), 2)).setScale(2, RoundingMode.DOWN)
            deudaActivos(totales.toPlainString(), liquidos.toPlainString(), inversiones.toPlainString(), reserva.toPlainString(), importeAleatorio(r), importeAleatorio(r))
        }
        escribir(
            "indicadores.json",
            "{\"descripcion\":${s("IndicadorFinancieroService real. Porcentajes: numerador*100/divisor a 2 decimales HALF_UP; cobertura: reserva/gasto de referencia a 2 decimales HALF_UP.")}," +
                "\"casos\":[\n${casos.joinToString(",\n")}\n]}\n",
            casos.size,
        )
    }

    // ------------------------------------------------------------------ gasto de referencia

    private fun exportarGastoReferencia() {
        val octubre = YearMonth.of(2026, 10)
        val anteriores = listOf(octubre.minusMonths(3), octubre.minusMonths(2), octubre.minusMonths(1))
        val casos = mutableListOf<String>()

        fun caso(estados: List<EstadoPeriodo?>, totales: List<List<TotalMovimientos>>, estimado: String?, cuotas: String) {
            val movimientos = mockk<MovimientoRepositorio>()
            val periodos = mockk<PeriodoRepositorio>()
            every { periodos.estados(1L, any()) } returns anteriores.zip(estados).filter { it.second != null }.associate { it.first to it.second!! }
            anteriores.forEachIndexed { i, mes ->
                every { movimientos.totales(1L, mes.atDay(1), mes.plusMonths(1).atDay(1)) } returns totales[i]
            }
            val saldo = SaldoPeriodo(
                periodoId = 1, fechaSaldo = octubre.atEndOfMonth(), capturadoEn = Instant.EPOCH,
                procedencia = ProcedenciaSaldos.DECLARADO_USUARIO, posicion = Fixtures.posicion(cuotas = cuotas),
                gastoEsencialEstimado = estimado?.let { BigDecimal(it) }, requiereReconfirmacion = false,
            )
            val resultado = when (val ref = GastoReferenciaService(movimientos, periodos, TransaccionesDirectas).calcular(1L, octubre, saldo)) {
                is ReferenciaGasto.Disponible -> "{\"metodo\":${s(ref.metodo.name)},\"mesesUtilizados\":[${ref.mesesUtilizados.joinToString(",") { s(it.toString()) }}]," +
                    "\"gastoEsencialMensual\":${s(ref.gastoEsencialMensual.toPlainString())},\"cuotasPrevistas\":${s(ref.cuotasPrevistas.toPlainString())}," +
                    "\"gastoReferenciaMensual\":${s(ref.gastoReferenciaMensual.toPlainString())}}"
                is ReferenciaGasto.NoDisponible -> "{\"noDisponible\":${s(ref.motivo.name)}}"
            }
            val meses = anteriores.indices.joinToString(",") { i ->
                "{\"mes\":${s(anteriores[i].toString())},\"estado\":${estados[i]?.let { s(it.name) } ?: "null"},\"totales\":[" +
                    totales[i].joinToString(",") { "[${s(it.tipo.name)},${it.categoria?.let { c -> s(c.name) } ?: "null"},${s(it.total.toPlainString())}]" } + "]}"
            }
            casos += "{\"mesAnalizado\":${s(octubre.toString())},\"anteriores\":[$meses],\"gastoEsencialEstimado\":${estimado?.let { s(it) } ?: "null"}," +
                "\"cuotasPrevistas\":${s(cuotas)},\"resultado\":$resultado}"
        }

        fun gasto(categoria: CategoriaMovimiento, total: String) = TotalMovimientos(TipoMovimiento.GASTO, categoria, BigDecimal(total), 1)
        val c = EstadoPeriodo.CERRADO
        val a = EstadoPeriodo.ABIERTO
        val vacio = listOf(emptyList<TotalMovimientos>(), emptyList(), emptyList())

        // Promedio con residuos de la división entre 3 (1/3 y 2/3 de centésima) y meses en cero confirmado.
        listOf("0.01", "0.02", "0.04", "0.05", "1.00", "2.00", "1000.00", "999999999999.99").forEach { total ->
            caso(listOf(c, c, c), listOf(listOf(gasto(CategoriaMovimiento.VIVIENDA, total)), emptyList(), emptyList()), null, "0.00")
        }
        caso(
            listOf(c, c, c),
            listOf(
                listOf(gasto(CategoriaMovimiento.VIVIENDA, "1200.00"), gasto(CategoriaMovimiento.ENTRETENIMIENTO, "500.00"), TotalMovimientos(TipoMovimiento.INGRESO, CategoriaMovimiento.SALARIO, BigDecimal("9000.00"), 1)),
                listOf(gasto(CategoriaMovimiento.ALIMENTACION, "1000.00"), TotalMovimientos(TipoMovimiento.PAGO_DEUDA, null, BigDecimal("700.00"), 1)),
                listOf(gasto(CategoriaMovimiento.SERVICIOS, "1100.01"), gasto(CategoriaMovimiento.OTROS_GASTOS, "50.00")),
            ),
            "5000.00", "900.00",
        )
        caso(listOf(c, c, c), vacio, "5000.00", "900.00") // tres meses cerrados sin gastos: promedio 0, no el estimado
        caso(listOf(c, a, c), vacio, "5000.00", "900.00") // un mes abierto: estimado
        caso(listOf(c, null, c), vacio, "5000.00", "900.00") // un mes sin cabecera: estimado
        caso(listOf(c, a, c), vacio, null, "900.00") // sin estimado: no disponible
        caso(listOf(c, c, c), vacio, null, "0.00") // promedio 0 y cuotas 0: gasto de referencia 0

        val r = Random(SEMILLA + 2)
        val esenciales = CategoriaMovimiento.entries.filter { it.tipo == TipoMovimiento.GASTO }
        repeat(CASOS_GASTO_REFERENCIA) {
            val estados = List(3) { listOf(c, c, c, a, null)[r.nextInt(5)] }
            val totales = List(3) { List(r.nextInt(4)) { gasto(esenciales[r.nextInt(esenciales.size)], importeAleatorio(r)) } }
            caso(estados, totales, if (r.nextBoolean()) importeAleatorio(r) else null, importeAleatorio(r))
        }
        escribir(
            "gasto-referencia.json",
            "{\"descripcion\":${s("GastoReferenciaService real con repositorios simulados. Promedio = suma esencial de 3 meses cerrados / 3 a 2 decimales HALF_UP.")}," +
                "\"casos\":[\n${casos.joinToString(",\n")}\n]}\n",
            casos.size,
        )
    }

    // ------------------------------------------------------------------ estudio y manifiesto

    private fun escribirEstudio() {
        estudio["referencia_vs_jfuzzylogic"] = "{\"descripcion\":${s("MotorDifusoReferencia (1000 puntos, x acumulado) contra el adaptador de producción; conjuntos guardados + rejilla")}," +
            "\"salud\":${refSalud.json()},\"riesgo\":${refRiesgo.json()},\"trazasComparadas\":$trazasComparadas,\"trazasDistintas\":$trazasDistintas}"
        estudio["fronteras_de_redondeo"] = "{\"descripcion\":${s("Distancia del valor exacto de cada salida de jFuzzyLogic a la frontera HALF_UP más cercana (x.xx5 o x.xxxxxx5)")},\"valores\":${fronteras.json()}}"
        val sb = StringBuilder("{\n")
        sb.append(estudio.entries.joinToString(",\n") { "${s(it.key)}:${it.value}" })
        sb.append("\n}\n")
        escribir("estudio.json", sb.toString(), estudio.size)
    }

    private fun escribirManifiesto() {
        val sb = StringBuilder()
        sb.append("{\"formato\":\"finsana-vectores-dorados\",\"version\":1,\n")
        sb.append("\"generador\":{\"clase\":").append(s(this::class.qualifiedName!!))
            .append(",\"motor\":\"jFuzzyLogic\",\"commit\":\"1f421d1b17\",\"java\":").append(s(System.getProperty("java.version")))
            .append(",\"vendedorJava\":").append(s(System.getProperty("java.vendor"))).append("},\n")
        sb.append("\"fcl\":{\"recurso\":").append(s(RECURSO_FCL)).append(",\"sha256\":").append(s(JFuzzyMotorDifusoAdapter.sha256Hex(bytesFcl))).append("},\n")
        sb.append("\"versionModelo\":").append(s(VersionModelo.completa)).append(",\n")
        sb.append("\"semilla\":").append(SEMILLA).append(",\n")
        sb.append("\"archivos\":[\n")
        sb.append(archivos.joinToString(",\n") { (nombre, sha, casos) -> "{\"nombre\":${s(nombre)},\"sha256\":${s(sha)},\"elementos\":$casos}" })
        sb.append("\n]}\n")
        Files.writeString(destino.resolve("manifiesto.json"), sb.toString(), UTF_8)
    }

    private fun escribir(nombre: String, contenido: String, elementos: Int) {
        val bytes = contenido.toByteArray(UTF_8)
        Files.write(destino.resolve(nombre), bytes)
        archivos += Triple(nombre, sha256(bytes), elementos)
    }

    companion object {
        private const val RECURSO_FCL = "fuzzy/finsana.fcl"
        private const val HUELLA_FCL_V1 = "d45f840a1c5356d7efa2b70be0101201aab098476e666826ba26eeb39a58edad"
        private const val SEMILLA = 20261104L
        private const val CASOS_ALEATORIOS = 4_000
        private const val MUESTRA_CONTINUA = 500
        private const val CASOS_INDICADOR = 400
        private const val CASOS_GASTO_REFERENCIA = 300

        private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** Cadena JSON. */
        private fun s(v: String): String = buildString {
            append('"')
            v.forEach { c ->
                when {
                    c == '"' -> append("\\\"")
                    c == '\\' -> append("\\\\")
                    c < ' ' -> append("\\u%04x".format(c.code))
                    else -> append(c)
                }
            }
            append('"')
        }

        /** Número JSON: `Double.toString` (en JDK 19+ es la representación decimal más corta que vuelve al mismo double). */
        private fun n(d: Double): String {
            require(d.isFinite()) { "Valor no finito en un vector: $d" }
            return d.toString()
        }
    }
}
