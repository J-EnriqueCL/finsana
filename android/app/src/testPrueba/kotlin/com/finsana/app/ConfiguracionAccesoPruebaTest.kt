package com.finsana.app

import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.ControlDenegarTodo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * ETAPA 3: la variante prueba declara su control APARTE del de la app personal y es RESTRICTIVO: el singleton de la `finsana.db` heredada deniega
 * todo (esa base no se sirve nunca en esta variante). Los servicios de cada cuenta usan el control por lista (ver `ControlRestrictivoTest`).
 */
class ConfiguracionAccesoPruebaTest {

    @Test
    fun `prueba deniega todo en el singleton heredado y no reutiliza el control permisivo de la app personal`() {
        val control = ConfiguracionAcceso.control()
        assertSame(ControlDenegarTodo, control)
        assertNotSame("prueba no comparte el control permisivo de la app personal", ControlAbierto, control)
    }

    @Test
    fun `el control del singleton heredado deniega cualquier solicitud`() {
        val control = ConfiguracionAcceso.control()
        for ((metodo, ruta) in listOf("GET" to "/activos", "POST" to "/deudas", "GET" to "/contexto", "GET" to "/auth/csrf", "GET" to "/respaldo/estado", "GET" to "/no-existe")) {
            assertFalse("$metodo $ruta", control.permite(Solicitud("n1", metodo, ruta, emptyMap(), null)))
        }
    }
}
