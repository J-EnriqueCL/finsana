package com.finsana.finanzas.domain

import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NivelesYVersionTest {

    private fun bd(v: String) = BigDecimal(v)

    // --- Cortes: cada límite inferior pertenece al nivel superior

    @Test
    fun `los niveles de salud cambian exactamente en 20, 40, 60 y 80`() {
        val esperados = listOf(
            "0" to NivelSalud.CRITICA, "19.99" to NivelSalud.CRITICA, "20.00" to NivelSalud.BAJA, "39.99" to NivelSalud.BAJA,
            "40.00" to NivelSalud.MEDIA, "59.99" to NivelSalud.MEDIA, "60.00" to NivelSalud.BUENA, "79.99" to NivelSalud.BUENA,
            "80.00" to NivelSalud.EXCELENTE, "100" to NivelSalud.EXCELENTE,
        )
        esperados.forEach { (puntaje, nivel) -> assertEquals(nivel, Niveles.salud(bd(puntaje)), "salud $puntaje") }
    }

    @Test
    fun `los niveles de riesgo cambian exactamente en 35 y 65`() {
        val esperados = listOf(
            "0" to NivelRiesgo.BAJO, "34.99" to NivelRiesgo.BAJO, "35.00" to NivelRiesgo.MEDIO, "64.99" to NivelRiesgo.MEDIO,
            "65.00" to NivelRiesgo.ALTO, "100" to NivelRiesgo.ALTO,
        )
        esperados.forEach { (puntaje, nivel) -> assertEquals(nivel, Niveles.riesgo(bd(puntaje)), "riesgo $puntaje") }
    }

    // --- Regla de redondeo explícita y consistente con el valor mostrado

    @Test
    fun `el puntaje mostrado se redondea a 2 decimales HALF_UP`() {
        assertEquals(bd("17.03"), ParametrosModelo.puntajeMostrado(17.025))
        assertEquals(bd("39.52"), ParametrosModelo.puntajeMostrado(39.5187))
        assertEquals(bd("9.26"), ParametrosModelo.puntajeMostrado(9.2592))
        assertEquals(bd("75.00"), ParametrosModelo.puntajeMostrado(75.0))
        assertEquals(bd("39.518700"), ParametrosModelo.puntajeOriginal(39.5187)) // el original conserva 6 decimales
    }

    @Test
    fun `el nivel se calcula sobre el valor mostrado y no sobre el original`() {
        // 39.996 se MUESTRA como 40.00, así que su nivel es MEDIA aunque el original sea menor que 40.
        val mostrado = ParametrosModelo.puntajeMostrado(39.996)
        assertEquals(bd("40.00"), mostrado)
        assertEquals(NivelSalud.MEDIA, Niveles.salud(mostrado))
        // 39.994 se muestra como 39.99: sigue siendo BAJA.
        assertEquals(NivelSalud.BAJA, Niveles.salud(ParametrosModelo.puntajeMostrado(39.994)))
        // Lo mismo para el riesgo en 65.
        assertEquals(NivelRiesgo.ALTO, Niveles.riesgo(ParametrosModelo.puntajeMostrado(64.996)))
        assertEquals(NivelRiesgo.MEDIO, Niveles.riesgo(ParametrosModelo.puntajeMostrado(64.994)))
    }

    // --- Versionado

    @Test
    fun `la version identifica fórmulas, referencia, FCL, niveles y recomendaciones`() {
        assertEquals("formulas=1;referencia=1;fcl=1;niveles=1;recomendaciones=1", VersionModelo.completa)
        assertTrue(VersionModelo.completa.length <= 120, "debe caber en version_modelo")
    }

    @Test
    fun `cambiar un parametro exige subir la version`() {
        val huella = huella(
            "salud=${ParametrosModelo.CORTES_SALUD.joinToString(",")};riesgo=${ParametrosModelo.CORTES_RIESGO.joinToString(",")};" +
                "carga=${ParametrosModelo.UMBRAL_CARGA_DEUDA_PCT};cobMin=${ParametrosModelo.COBERTURA_MINIMA_MESES};" +
                "cobSol=${ParametrosModelo.COBERTURA_SOLIDA_MESES};excBajo=${ParametrosModelo.EXCEDENTE_BAJO_PCT};" +
                "excAmplio=${ParametrosModelo.EXCEDENTE_AMPLIO_PCT};escala=${ParametrosModelo.ESCALA_PUNTAJE},${ParametrosModelo.ESCALA_PUNTAJE_ORIGINAL}",
        )

        assertEquals(
            HUELLA_PARAMETROS_V1, huella,
            "Cambió un parámetro del modelo. Sube VersionModelo.NIVELES o VersionModelo.RECOMENDACIONES y actualiza HUELLA_PARAMETROS_V1.",
        )
    }

    @Test
    fun `los umbrales de recomendaciones son los aprobados`() {
        assertEquals(bd("36"), ParametrosModelo.UMBRAL_CARGA_DEUDA_PCT)
        assertEquals(bd("3"), ParametrosModelo.COBERTURA_MINIMA_MESES)
        assertEquals(bd("6"), ParametrosModelo.COBERTURA_SOLIDA_MESES)
        assertEquals(bd("10"), ParametrosModelo.EXCEDENTE_BAJO_PCT)
        assertEquals(bd("20"), ParametrosModelo.EXCEDENTE_AMPLIO_PCT)
    }

    private fun huella(texto: String): String =
        MessageDigest.getInstance("SHA-256").digest(texto.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        /** Fija los parámetros de la versión 1 del modelo: un cambio accidental hace fallar la prueba. */
        const val HUELLA_PARAMETROS_V1 = "57136cf87e1d72ce0e30144e48deac2ecb7834af1d5e0534d0b3bec822ac66b0"
    }
}
