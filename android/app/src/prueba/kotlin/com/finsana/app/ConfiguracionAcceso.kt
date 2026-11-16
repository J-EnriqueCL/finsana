package com.finsana.app

import com.finsana.app.api.ControlAcceso
import com.finsana.app.cuentas.ControlDenegarTodo

/**
 * Control de acceso de la variante PRUEBA: configuración PROPIA y separada de la de la app personal (que usa `ControlAbierto`).
 *
 * ETAPA 3: el singleton `Composicion.servicios` (la `finsana.db` heredada) queda con un control que DENIEGA TODO: en esta variante esa base no se
 * sirve nunca, aunque algo llegara a invocar sus servicios. Los servicios de cada cuenta (`ServiciosDeCuenta`) usan el control restrictivo por
 * lista explícita (`ControlRestrictivoPrueba`), envuelto en la guardia de la cuenta. Ninguno hereda `ControlAbierto` ni un valor por omisión.
 */
object ConfiguracionAcceso {
    fun control(): ControlAcceso = ControlDenegarTodo
}
