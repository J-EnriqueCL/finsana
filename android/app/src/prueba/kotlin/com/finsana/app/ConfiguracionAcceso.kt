package com.finsana.app

import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.Solicitud

/**
 * Control de acceso de la variante PRUEBA: configuración PROPIA y separada de la de la app personal (que usa `ControlAbierto`).
 *
 * ETAPA 1 — TRANSITORIO: la sesión real todavía no está integrada, así que este control deja pasar todo y el comportamiento visible no
 * cambia. NO es la configuración definitiva: la etapa 2 lo sustituye por un control restrictivo basado en la sesión de la cuenta y con
 * una lista explícita de rutas permitidas sin sesión. Existe como clase aparte, y con una prueba que lo fija, para que la variante no
 * quede abierta por un olvido: no hereda `ControlAbierto` ni ningún valor por omisión.
 */
object ControlTransitorioPrueba : ControlAcceso {
    override fun permite(solicitud: Solicitud): Boolean = true
}

object ConfiguracionAcceso {
    fun control(): ControlAcceso = ControlTransitorioPrueba
}
