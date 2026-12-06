package com.finsana.app

import org.junit.Assert.assertThrows
import org.junit.Test

/** La app personal no compila nada simulado: ni el transporte falso, ni el proxy simulado del asistente, ni la actividad que los instala. */
class SinSimulacionEnPersonalTest {

    @Test
    fun `ni el transporte ni el proxy simulados existen en la app personal`() {
        for (clase in listOf(
            "com.finsana.app.cuentas.autopruebas.TransporteFalso",
            "com.finsana.app.cuentas.autopruebas.ProxyAsistenteSimulado",
            "com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity",
        )) {
            assertThrows(clase, ClassNotFoundException::class.java) { Class.forName(clase) }
        }
    }
}
