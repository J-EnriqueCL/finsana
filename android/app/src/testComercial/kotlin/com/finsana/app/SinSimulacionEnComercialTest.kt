package com.finsana.app

import org.junit.Assert.assertThrows
import org.junit.Test

/** La variante `comercial` no compila NADA simulado: ni el transporte falso ni la actividad que lo instala. */
class SinSimulacionEnComercialTest {

    @Test
    fun `ni el transporte simulado ni las autopruebas existen en comercial`() {
        for (clase in listOf(
            "com.finsana.app.cuentas.autopruebas.TransporteFalso",
            "com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity",
        )) {
            assertThrows(clase, ClassNotFoundException::class.java) { Class.forName(clase) }
        }
    }
}
