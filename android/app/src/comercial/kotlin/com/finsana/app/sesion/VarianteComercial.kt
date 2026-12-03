package com.finsana.app.sesion

import com.finsana.app.BuildConfig
import com.finsana.app.compras.ClienteDePlayBilling
import com.finsana.app.compras.Productos
import com.finsana.app.compras.ValidadorDeFirmaPlay
import com.finsana.app.prueba.TransporteUrlConnection

/**
 * La variante `comercial` (release): el transporte REAL siempre y Google Play Billing REAL. No existe ningún gancho de simulación en este APK (solo en
 * `comercialDepuracion`) ni actividad de autopruebas. La firma de las compras se valida con la clave pública de la aplicación en Play Console
 * (`play.licenseKey` en local.properties; sin ella ninguna compra se acepta). Textos neutros provisionales; todo lo demás es de [VarianteComercialBase].
 */
object VarianteComercial : VarianteComercialBase(
    { TransporteUrlConnection() },
    { contexto -> ClienteDePlayBilling(contexto, Productos.COMPRA_INICIAL, Productos.SUSCRIPCION) },
    ValidadorDeFirmaPlay(BuildConfig.PLAY_CLAVE_PUBLICA),
)
