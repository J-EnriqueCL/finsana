package com.finsana.app.sesion

import com.finsana.app.prueba.TransporteUrlConnection

/**
 * La variante `comercial` (release): el transporte REAL siempre. No existe ningún gancho de simulación en este APK (solo en `comercialDepuracion`) ni
 * actividad de autopruebas. Textos neutros provisionales sin barra técnica; el definitivo se decide en S9. Todo lo demás es de [VarianteComercialBase].
 */
object VarianteComercial : VarianteComercialBase({ TransporteUrlConnection() })
