package com.finsana.app

import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.ControlAcceso

/**
 * Control de acceso de la variante DEBUG (la app personal en desarrollo y las autopruebas del emulador): PERMISIVO, como siempre.
 * Cada variante declara el suyo; `main` no define ninguno. No lo comparte con `prueba`.
 */
object ConfiguracionAcceso {
    fun control(): ControlAcceso = ControlAbierto
}
