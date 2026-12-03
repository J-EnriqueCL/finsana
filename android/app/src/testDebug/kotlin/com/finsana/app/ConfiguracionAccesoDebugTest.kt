package com.finsana.app

import com.finsana.app.api.ControlAbierto
import org.junit.Assert.assertSame
import org.junit.Test

/** La variante debug (app personal en desarrollo) elige EXPLÍCITAMENTE el control permisivo de siempre. */
class ConfiguracionAccesoDebugTest {
    @Test
    fun `debug declara el control permisivo de la app personal`() {
        assertSame(ControlAbierto, ConfiguracionAcceso.control())
    }
}
