package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.posicion
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GeneradorRecomendacionesTest {

    private val generador = GeneradorRecomendacionesPorReglas()

    /** Escenario base sin alertas: excedente 30 %, carga 20 %, cobertura 7 meses. */
    private fun entradas(
        ingresos: String = "3000", consumo: String = "1500", pagos: String = "600",
        tasa: String? = null, carga: String = "20.00", cobertura: String = "7.00",
        reserva: String = "14000", activos: String = "20000", liquidos: String = "14000", inversiones: String = "0",
        saldoDeudas: String = "1000", pasivos: String = "0",
        metodo: MetodoGastoReferencia = MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS,
        salud: NivelSalud = NivelSalud.EXCELENTE, riesgo: NivelRiesgo = NivelRiesgo.BAJO,
    ): EntradasRecomendacion {
        val flujo = FlujoPeriodo(bd(ingresos), bd(consumo), bd(pagos))
        val tasaCalculada = tasa?.let { bd(it) }
            ?: if (flujo.ingresosNetos.signum() == 0) BigDecimal.ZERO else flujo.excedente.multiply(BigDecimal(100)).divide(flujo.ingresosNetos, 2, java.math.RoundingMode.HALF_UP)
        val pos = posicion(totales = activos, liquidos = liquidos, inversiones = inversiones, reserva = reserva, saldoDeudas = saldoDeudas, pasivos = pasivos, cuotas = "600")
        val ref = ReferenciaUsada(
            metodo, if (metodo == MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS) listOf(YearMonth.of(2026, 7), YearMonth.of(2026, 8), YearMonth.of(2026, 9)) else emptyList(),
            bd("1400"), bd("600"), bd("2000"),
        )
        return EntradasRecomendacion(flujo, pos, ref, IndicadoresGuardados(tasaCalculada, bd(carga), bd(cobertura), null, MotivoNoCalculo.ACTIVOS_TOTALES_CERO), salud, riesgo)
    }

    private fun codigos(e: EntradasRecomendacion) = generador.generar(e).map { it.codigo }

    // --- Cada regla, en sus bordes

    @Test
    fun `un escenario sin alertas solo mantiene el plan y sugiere revisar objetivos`() {
        val r = generador.generar(entradas())

        assertEquals(listOf(CodigoRecomendacion.REVISAR_OBJETIVOS, CodigoRecomendacion.MANTENER_PLAN), r.map { it.codigo })
        assertTrue(r.none { it.tipo == TipoRecomendacion.ALERTA || it.tipo == TipoRecomendacion.ACCION })
    }

    @Test
    fun `el excedente negativo es una alerta aunque el puntaje global sea excelente`() {
        val e = entradas(ingresos = "3000", consumo = "2500", pagos = "800", salud = NivelSalud.EXCELENTE, riesgo = NivelRiesgo.BAJO)

        val r = generador.generar(e)

        assertEquals(CodigoRecomendacion.EXCEDENTE_NEGATIVO, r.first().codigo)
        assertEquals(TipoRecomendacion.ALERTA, r.first().tipo)
        assertEquals(1, r.first().prioridad)
        assertTrue(CodigoRecomendacion.MANTENER_PLAN !in r.map { it.codigo }, "una alerta impide 'mantener el plan'")
        assertTrue(CodigoRecomendacion.REVISAR_OBJETIVOS !in r.map { it.codigo })
        assertEquals("-300.00", r.first().evidencia["excedente"])
    }

    @Test
    fun `la carga de deuda se alerta desde 36 por ciento sobre ingreso neto`() {
        assertTrue(CodigoRecomendacion.CARGA_DEUDA_ELEVADA !in codigos(entradas(carga = "35.99")))
        assertTrue(CodigoRecomendacion.CARGA_DEUDA_ELEVADA in codigos(entradas(carga = "36.00")))
        assertTrue(CodigoRecomendacion.CARGA_DEUDA_ELEVADA in codigos(entradas(carga = "150.00")))
    }

    @Test
    fun `la cobertura insuficiente se recomienda por debajo de 3 meses y 0 es un valor valido`() {
        assertTrue(CodigoRecomendacion.COBERTURA_INSUFICIENTE !in codigos(entradas(cobertura = "3.00")))
        assertTrue(CodigoRecomendacion.COBERTURA_INSUFICIENTE in codigos(entradas(cobertura = "2.99")))

        val sinReserva = generador.generar(entradas(cobertura = "0.00", reserva = "0")).first { it.codigo == CodigoRecomendacion.COBERTURA_INSUFICIENTE }
        assertTrue("no hay una reserva" in sinReserva.explicacion || "No hay una reserva" in sinReserva.titulo)
        val conReserva = generador.generar(entradas(cobertura = "1.50", reserva = "3000")).first { it.codigo == CodigoRecomendacion.COBERTURA_INSUFICIENTE }
        assertFalse("No hay una reserva" in conReserva.titulo)
    }

    @Test
    fun `el excedente bajo aplica entre 0 y 10 por ciento y no cuando es negativo`() {
        assertTrue(CodigoRecomendacion.EXCEDENTE_BAJO !in codigos(entradas(tasa = "10.00")))
        assertTrue(CodigoRecomendacion.EXCEDENTE_BAJO in codigos(entradas(tasa = "9.99")))
        assertTrue(CodigoRecomendacion.EXCEDENTE_BAJO in codigos(entradas(tasa = "0.00")))
        // Con excedente negativo se emite la alerta, no la acción.
        val negativo = codigos(entradas(ingresos = "3000", consumo = "2500", pagos = "800"))
        assertTrue(CodigoRecomendacion.EXCEDENTE_BAJO !in negativo)
    }

    @Test
    fun `el patrimonio negativo es informativo y la referencia estimada se avisa`() {
        val r = generador.generar(entradas(activos = "20000", saldoDeudas = "30000", metodo = MetodoGastoReferencia.ESTIMADO_USUARIO))

        val codigos = r.map { it.codigo }
        assertTrue(CodigoRecomendacion.PATRIMONIO_NEGATIVO in codigos)
        assertTrue(CodigoRecomendacion.REFERENCIA_ESTIMADA in codigos)
        assertTrue(CodigoRecomendacion.MANTENER_PLAN !in codigos, "no se afirma 'sin alertas' con patrimonio negativo")
        assertTrue(CodigoRecomendacion.REVISAR_OBJETIVOS !in codigos)
        assertTrue(r.filter { it.codigo == CodigoRecomendacion.REFERENCIA_ESTIMADA }.all { it.categoria == CategoriaRecomendacion.CALIDAD_DE_DATOS })
    }

    @Test
    fun `revisar objetivos exige cobertura de 6 meses y excedente de 20 por ciento`() {
        // Con cobertura < 6 (pero >= 3) no hay alerta de cobertura, tampoco se sugiere revisar objetivos.
        assertTrue(CodigoRecomendacion.REVISAR_OBJETIVOS !in codigos(entradas(cobertura = "5.99")))
        assertTrue(CodigoRecomendacion.REVISAR_OBJETIVOS in codigos(entradas(cobertura = "6.00")))
        assertTrue(CodigoRecomendacion.REVISAR_OBJETIVOS !in codigos(entradas(tasa = "19.99")))
        assertTrue(CodigoRecomendacion.REVISAR_OBJETIVOS in codigos(entradas(tasa = "20.00")))
    }

    @Test
    fun `mantener el plan no se emite si el puntaje es bajo o el riesgo alto aunque no haya alertas`() {
        assertTrue(CodigoRecomendacion.MANTENER_PLAN in codigos(entradas(salud = NivelSalud.MEDIA, riesgo = NivelRiesgo.MEDIO)))
        assertTrue(CodigoRecomendacion.MANTENER_PLAN !in codigos(entradas(salud = NivelSalud.BAJA)))
        assertTrue(CodigoRecomendacion.MANTENER_PLAN !in codigos(entradas(riesgo = NivelRiesgo.ALTO)))
    }

    // --- Orden, prioridades, determinismo

    private fun escenarioConTodo(): EntradasRecomendacion = entradas(
        ingresos = "3000", consumo = "2500", pagos = "800", carga = "50.00", cobertura = "1.00", reserva = "2000",
        activos = "20000", saldoDeudas = "30000", metodo = MetodoGastoReferencia.ESTIMADO_USUARIO,
        salud = NivelSalud.CRITICA, riesgo = NivelRiesgo.ALTO,
    )

    @Test
    fun `las recomendaciones salen ordenadas por tipo con prioridades consecutivas y unicas`() {
        val r = generador.generar(escenarioConTodo())

        assertEquals(
            listOf(
                CodigoRecomendacion.EXCEDENTE_NEGATIVO, CodigoRecomendacion.CARGA_DEUDA_ELEVADA, CodigoRecomendacion.COBERTURA_INSUFICIENTE,
                CodigoRecomendacion.PATRIMONIO_NEGATIVO, CodigoRecomendacion.REFERENCIA_ESTIMADA,
            ),
            r.map { it.codigo },
        )
        assertEquals((1..r.size).toList(), r.map { it.prioridad })
        assertEquals(r.sortedBy { it.tipo.ordinal }.map { it.codigo }, r.map { it.codigo }, "alertas, luego acciones, luego informativas")
    }

    @Test
    fun `es determinista`() {
        val e = escenarioConTodo()

        assertEquals(generador.generar(e), generador.generar(e))
    }

    @Test
    fun `cada recomendacion trae titulo, explicacion y la evidencia con su condicion`() {
        generador.generar(escenarioConTodo()).forEach { r ->
            assertTrue(r.titulo.isNotBlank() && r.explicacion.isNotBlank(), "${r.codigo} sin texto")
            assertNotNull(r.evidencia["condicion"], "${r.codigo} sin condición")
            assertTrue(r.evidencia.size >= 2, "${r.codigo} sin datos de evidencia")
        }
    }

    // --- Comprobación ADICIONAL de lenguaje (no es una validación semántica de los consejos)

    private val terminosProhibidos = listOf(
        "atraso", "atrasad", "mora", "moroso", "impago", "incumpl", "vencid", "vencimiento de pago",
        "comprar", "compra de", "invierte en", "te recomendamos invertir", "bitcoin", "criptomoneda", "acciones de", "etf",
        "diversificad", "diversifica", "seguro que", "sin riesgo",
    )

    private fun todosLosTextos(): List<Recomendacion> = listOf(
        escenarioConTodo(), entradas(), entradas(cobertura = "0.00", reserva = "0"), entradas(tasa = "5.00"),
        entradas(ingresos = "3000", consumo = "2500", pagos = "800"),
    ).flatMap { generador.generar(it) }

    @Test
    fun `los textos no contienen terminos prohibidos`() {
        todosLosTextos().forEach { r ->
            val texto = (r.titulo + " " + r.explicacion).lowercase()
            terminosProhibidos.forEach { assertFalse(it in texto, "${r.codigo} contiene '$it'") }
        }
    }

    @Test
    fun `mantener el plan y revisar objetivos no suenan a garantia`() {
        val r = generador.generar(entradas())
        val mantener = r.first { it.codigo == CodigoRecomendacion.MANTENER_PLAN }.explicacion
        val objetivos = r.first { it.codigo == CodigoRecomendacion.REVISAR_OBJETIVOS }.explicacion

        assertTrue("alcance limitado" in mantener && "no garantiza" in mantener.lowercase())
        assertTrue("no evalúa tus inversiones" in objetivos && "no implica una capacidad de inversión garantizada" in objetivos)
    }

    @Test
    fun `el umbral de carga se describe como parametro propio sobre ingreso neto`() {
        val texto = generador.generar(entradas(carga = "40.00")).first { it.codigo == CodigoRecomendacion.CARGA_DEUDA_ELEVADA }.explicacion

        assertTrue("parámetro académico" in texto && "ingreso neto" in texto && "no es un límite oficial" in texto && "ingreso bruto" in texto)
    }

    // --- Fijación del catálogo (reglas y textos)

    @Test
    fun `cambiar una regla o un texto exige subir la version de recomendaciones`() {
        val canonico = todosLosTextos().joinToString("\n") { r ->
            "${r.codigo}|${r.prioridad}|${r.tipo}|${r.categoria}|${r.titulo}|${r.explicacion}|${r.evidencia.toSortedMap()}"
        }
        val huella = MessageDigest.getInstance("SHA-256").digest(canonico.toByteArray()).joinToString("") { "%02x".format(it) }

        assertEquals(
            HUELLA_CATALOGO_V1, huella,
            "Cambió el catálogo de recomendaciones. Sube VersionModelo.RECOMENDACIONES y actualiza HUELLA_CATALOGO_V1.",
        )
    }

    companion object {
        /**
         * Huella de REGRESIÓN del catálogo de la versión 1 de recomendaciones (reglas, textos y evidencia en varios
         * escenarios). Se calculó a partir de la salida actual del generador: no valida que los textos sean
         * correctos, solo obliga a subir la versión cuando cambian.
         */
        const val HUELLA_CATALOGO_V1 = "428e5f3b1333090cc3561dc1435f3b723c9265e4359452b6ff1984d71cee6027"
    }
}
