package com.finsana.app.sesion

import com.finsana.app.api.ControlAcceso
import com.finsana.app.cuentas.ControlRestrictivoComercial
import com.finsana.app.prueba.MensajesPrueba
import com.finsana.app.prueba.ResultadoAcceso
import com.finsana.app.prueba.TransporteHttp
import com.finsana.app.prueba.TransporteUrlConnection

/**
 * La variante `comercial`: su propia lista de rutas, el transporte REAL siempre (sin gancho de simulación, que solo existe en `prueba`) y textos
 * NEUTROS PROVISIONALES sin barra técnica. El texto definitivo se decide en S9.
 */
object VarianteComercial : VarianteDeCuentas {
    override val control: ControlAcceso get() = ControlRestrictivoComercial.control

    override fun transporte(): TransporteHttp = TransporteUrlConnection()

    override val textos = TextosDeVariante(
        tituloAcceso = "Acceso",
        descripcionAcceso = "Inicia sesión para abrir tus datos de esta cuenta en este dispositivo.",
        barraTecnica = null,
        // Provisional: nunca muestra UID ni correo; los errores reutilizan el texto técnico actual hasta S9.
        mensajeDeAcceso = { resultado, viaGoogle ->
            if (resultado is ResultadoAcceso.Exito) "Sesión iniciada." else MensajesPrueba.acceso(resultado, viaGoogle)
        },
    )
}
