package com.finsana.finanzas.domain

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReconocedorDeFechaTest {

    private fun reconoce(vararg fechas: String) {
        for (f in fechas) assertTrue(ReconocedorDeFecha.dicePara("¿Puedo viajar $f?"), f)
    }

    private fun noReconoce(vararg frases: String) {
        for (f in frases) assertFalse(ReconocedorDeFecha.dicePara("¿Puedo viajar $f?"), f)
    }

    @Test
    fun `una cantidad de meses en cifras o en palabras`() = reconoce(
        "dentro de 2 meses", "en 3 meses", "de aquí a 5 meses", "en 1 mes", "en un mes", "dentro de dos meses", "en veinticuatro meses",
        "en 0 meses", "DENTRO DE 12 MESES",
    )

    @Test
    fun `este mes y el mes siguiente`() = reconoce(
        "este mes", "a finales de este mes", "el mes que entra", "el mes que viene", "el próximo mes", "el proximo mes", "el mes próximo",
        "el siguiente mes", "el mes siguiente",
    )

    @Test
    fun `un mes con anio`() = reconoce("en marzo de 2027", "en marzo del 2027", "para marzo 2027", "el 15 de Setiembre de 2027", "en DICIEMBRE de 2026")

    @Test
    fun `sin fecha no se reconoce nada`() {
        assertFalse(ReconocedorDeFecha.dicePara("¿Es posible viajar a Miami?"))
        assertFalse(ReconocedorDeFecha.dicePara("¿Puedo gastar {IMPORTE_1}?"))
    }

    @Test
    fun `fechas incompletas, otras unidades y festividades no cuentan`() = noReconoce(
        "en marzo", "en 2027", "en el 2027", "para 2027", "a {IMPORTE_1}", "en el {IMPORTE_1}", "marzo del {IMPORTE_1}", "hoy", "mañana",
        "en 6 semanas", "dentro de 10 días", "en 2 años", "en Navidad", "en vacaciones", "el 15", "en 2027-03", "dentro de {IMPORTE_1} meses",
    )

    @Test
    fun `lo pasado y lo que habla de meses sin decir cual no cuenta`() = noReconoce(
        "como el mes pasado", "este mes pasado", "el mes próximo pasado", "como hace 3 meses", "si ahorro cada mes", "si gano más al mes",
        "después de los últimos 3 meses", "en los próximos meses", "en unos meses",
    )
}
