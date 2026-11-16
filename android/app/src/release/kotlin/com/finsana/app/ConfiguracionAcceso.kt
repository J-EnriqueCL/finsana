package com.finsana.app

import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.ControlAcceso

/**
 * Control de acceso de la variante RELEASE (la app personal instalable): PERMISIVO, como siempre; esta etapa no cambia su comportamiento.
 * Cada variante declara el suyo; `main` no define ninguno. No lo comparte con `prueba`.
 */
object ConfiguracionAcceso {
    fun control(): ControlAcceso = ControlAbierto
}
