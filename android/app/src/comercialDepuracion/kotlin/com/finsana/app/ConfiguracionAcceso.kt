package com.finsana.app

import com.finsana.app.api.ControlAcceso
import com.finsana.app.cuentas.ControlDenegarTodo
import com.finsana.app.sesion.VarianteComercialDepuracion
import com.finsana.app.sesion.VarianteDeCuentas

/** Configuración del gemelo de depuración de la variante comercial: igual que la comercial, pero con los ganchos de simulación que solo existen aquí. */
object ConfiguracionAcceso {
    fun control(): ControlAcceso = ControlDenegarTodo

    fun variante(): VarianteDeCuentas = VarianteComercialDepuracion
}
