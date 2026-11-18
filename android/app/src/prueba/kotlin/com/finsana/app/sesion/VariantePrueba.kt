package com.finsana.app.sesion

import com.finsana.app.api.ControlAcceso
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.app.prueba.MensajesPrueba
import com.finsana.app.prueba.TransporteHttp
import com.finsana.app.prueba.TransporteUrlConnection

/**
 * La variante `prueba`: lista de rutas de prueba, textos técnicos y el gancho de las autopruebas. Devuelve EXACTAMENTE lo que antes estaba escrito
 * dentro de la sesión y las pantallas (los guiones e2e dependen de estos textos).
 */
object VariantePrueba : VarianteDeCuentas {
    /** Gancho de las AUTOPRUEBAS (actividad protegida por DUMP): un transporte HTTP simulado para no usar la red real. `null` en el uso normal. */
    @Volatile
    var transporteDePrueba: TransporteHttp? = null

    override val control: ControlAcceso get() = ControlRestrictivoPrueba.control

    override fun transporte(): TransporteHttp = transporteDePrueba ?: TransporteUrlConnection()

    override val textos = TextosDeVariante(
        tituloAcceso = "Acceso (prueba técnica)",
        descripcionAcceso = "Inicia sesión para abrir tus datos de esta cuenta en este dispositivo. Es la variante de prueba: la sesión solo vive en memoria, " +
            "no se conecta con tu app normal y cada cuenta usa su propia base en este teléfono.",
        // Identificador técnico de verificación: los primeros 8 caracteres de la huella de la base. NO es el UID ni un dato financiero.
        barraTecnica = { huella8 -> "ID técnico de la base: $huella8 (verificación; no es tu UID)" },
        mensajeDeAcceso = { resultado, viaGoogle -> MensajesPrueba.acceso(resultado, viaGoogle) },
    )
}
