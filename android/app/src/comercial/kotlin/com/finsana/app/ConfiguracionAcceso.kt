package com.finsana.app

import com.finsana.app.api.ControlAcceso
import com.finsana.app.cuentas.ControlDenegarTodo
import com.finsana.app.sesion.VarianteComercial
import com.finsana.app.sesion.VarianteDeCuentas

/**
 * Control de acceso de la variante COMERCIAL: configuración PROPIA, separada de la de la app personal (que usa `ControlAbierto`) y de la de `prueba`.
 *
 * El singleton `Composicion.servicios` (la `finsana.db` heredada) DENIEGA TODO: en esta variante esa base no se sirve nunca. Los servicios de cada
 * cuenta usan la lista explícita de [VarianteComercial], envuelta en la guardia de la cuenta. Ninguno hereda `ControlAbierto`.
 */
object ConfiguracionAcceso {
    fun control(): ControlAcceso = ControlDenegarTodo

    /** Lo que distingue a esta variante en el código común de acceso y sesión (lista de rutas, transporte y textos). */
    fun variante(): VarianteDeCuentas = VarianteComercial
}
