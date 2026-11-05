package com.finsana.caracterizacion

import com.finsana.finanzas.domain.EntradasRecomendacion
import com.finsana.finanzas.domain.FlujoPeriodo
import com.finsana.finanzas.domain.GeneradorRecomendacionesPorReglas
import com.finsana.finanzas.domain.IndicadoresGuardados
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.NivelRiesgo
import com.finsana.finanzas.domain.NivelSalud
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ReferenciaUsada
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * CARACTERIZACIÓN de `GeneradorRecomendacionesPorReglas` antes de moverlo al núcleo. Recorre una rejilla determinista de
 * entradas alrededor de cada umbral de `ParametrosModelo` (excedente, carga, cobertura, tasa, patrimonio, reserva, método
 * de referencia y niveles) y escribe, por combinación, los códigos con su prioridad, tipo y categoría y la SHA-256 del texto
 * completo (título, explicación y evidencia). El informe `build/caracterizacion/recomendaciones-rejilla.md` se compara antes
 * y después; la prueba solo afirma invariantes de forma (prioridades consecutivas, tipos ordenados).
 */
class RecomendacionesCaracterizacionTest {

    private val generador = GeneradorRecomendacionesPorReglas()

    private fun bd(v: String) = BigDecimal(v)

    private val flujos = listOf(
        "excedente+" to FlujoPeriodo(bd("3000.00"), bd("1000.00"), bd("0.00")),
        "excedente0" to FlujoPeriodo(bd("3000.00"), bd("2100.00"), bd("900.00")),
        "excedente-" to FlujoPeriodo(bd("3000.00"), bd("2600.00"), bd("900.00")),
    )
    private val cargas = listOf("35.99", "36.00")
    private val coberturas = listOf("0.00", "2.99", "3.00", "6.00")
    private val tasas = listOf("-16.67", "0.00", "9.99", "10.00", "20.00")
    private val posiciones = listOf(
        "reserva0,patrimonio+" to PosicionPatrimonial(bd("12200.00"), bd("7200.00"), bd("5000.00"), bd("0.00"), bd("5000.00"), bd("0.00"), bd("900.00")),
        "reserva+,patrimonio+" to PosicionPatrimonial(bd("12200.00"), bd("7200.00"), bd("5000.00"), bd("7200.00"), bd("5000.00"), bd("0.00"), bd("900.00")),
        "reserva0,patrimonio-" to PosicionPatrimonial(bd("1000.00"), bd("500.00"), bd("0.00"), bd("0.00"), bd("5000.00"), bd("300.00"), bd("900.00")),
        "reserva+,patrimonio-" to PosicionPatrimonial(bd("1000.00"), bd("500.00"), bd("0.00"), bd("500.00"), bd("5000.00"), bd("300.00"), bd("900.00")),
    )
    private val referencias = listOf(
        ReferenciaUsada(MetodoGastoReferencia.PROMEDIO_TRES_MESES_CERRADOS, listOf(7, 8, 9).map { YearMonth.of(2026, it) }, bd("1100.00"), bd("900.00"), bd("2000.00")),
        ReferenciaUsada(MetodoGastoReferencia.ESTIMADO_USUARIO, emptyList(), bd("1100.00"), bd("900.00"), bd("2000.00")),
    )

    private fun sha256(texto: String) = MessageDigest.getInstance("SHA-256").digest(texto.toByteArray()).joinToString("") { "%02x".format(it) }

    @Test
    fun `rejilla de recomendaciones alrededor de cada umbral`() {
        val lineas = mutableListOf<String>()
        for ((nf, flujo) in flujos) for (carga in cargas) for (cobertura in coberturas) for (tasa in tasas) for ((np, pos) in posiciones)
            for (ref in referencias) for (salud in NivelSalud.entries) for (riesgo in NivelRiesgo.entries) {
                val ind = IndicadoresGuardados(bd(tasa), bd(carga), bd(cobertura), bd("40.98"), null)
                val recs = generador.generar(EntradasRecomendacion(flujo, pos, ref, ind, salud, riesgo))

                assertEquals((1..recs.size).toList(), recs.map { it.prioridad }, "prioridades consecutivas")
                assertEquals(recs.map { it.tipo.ordinal }.sorted(), recs.map { it.tipo.ordinal }, "alertas, acciones e informativas, en ese orden")

                val salida = recs.joinToString(",") { "${it.prioridad}:${it.codigo}:${it.tipo}:${it.categoria}" }
                val texto = recs.joinToString("\n") { "${it.titulo}\n${it.explicacion}\n${it.evidencia}" }
                lineas += "| $nf $carga $cobertura $tasa $np ${ref.metodo} $salud $riesgo | $salida | ${sha256(texto)} |"
            }

        assertEquals(3 * 2 * 4 * 5 * 4 * 2 * 5 * 3, lineas.size)
        assertTrue(lineas.any { it.contains("EXCEDENTE_NEGATIVO") } && lineas.any { it.contains("MANTENER_PLAN") } && lineas.any { it.contains("REVISAR_OBJETIVOS") })

        val ruta = Path.of("build/caracterizacion/recomendaciones-rejilla.md")
        Files.createDirectories(ruta.parent)
        Files.writeString(
            ruta,
            buildString {
                appendLine("# Caracterización de GeneradorRecomendacionesPorReglas (rejilla de ${lineas.size} combinaciones)")
                appendLine()
                appendLine("Huella de todas las líneas: ${sha256(lineas.joinToString("\n"))}")
                appendLine()
                appendLine("| Entradas (flujo carga cobertura tasa posición método salud riesgo) | Recomendaciones | SHA-256 del texto |")
                appendLine("|---|---|---|")
                lineas.forEach { appendLine(it) }
            },
        )
    }
}
