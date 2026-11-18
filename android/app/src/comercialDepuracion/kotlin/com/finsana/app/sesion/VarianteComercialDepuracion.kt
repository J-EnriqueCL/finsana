package com.finsana.app.sesion

import com.finsana.app.prueba.TransporteHttp
import com.finsana.app.prueba.TransporteUrlConnection

/** Ganchos de las AUTOPRUEBAS del gemelo de depuración. No existen en el APK `comercial` que se publica. */
object GanchosDeDepuracion {
    /** Un transporte HTTP simulado para no usar la red real. `null` en el uso normal. */
    @Volatile
    var transporteSimulado: TransporteHttp? = null
}

/** El gemelo de depuración: la variante comercial completa, más el gancho del transporte simulado. */
object VarianteComercialDepuracion : VarianteComercialBase({ GanchosDeDepuracion.transporteSimulado ?: TransporteUrlConnection() })
