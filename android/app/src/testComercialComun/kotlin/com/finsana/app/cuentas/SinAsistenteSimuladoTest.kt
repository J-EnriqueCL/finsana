package com.finsana.app.cuentas

import org.junit.Assert.assertThrows
import org.junit.Test

/** `comercial` y su gemelo depurable no compilan el proxy simulado del asistente: es de `src/prueba`. */
class SinAsistenteSimuladoTest {

    @Test
    fun `el proxy simulado del asistente no existe en esta variante`() {
        assertThrows(ClassNotFoundException::class.java) { Class.forName("com.finsana.app.cuentas.autopruebas.ProxyAsistenteSimulado") }
    }
}
