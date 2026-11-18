package com.finsana.app.api

/**
 * Puerta de la ÚNICA ruta que puede requerir un derecho: `POST /periodos/{mes}/analisis` (alcance B, docs/suscripcion.md). Devuelve `null` si se puede
 * continuar, o la respuesta de bloqueo (`403 DERECHO_REQUERIDO`). Se evalúa ANTES de tocar ningún dato.
 *
 * El valor por omisión es [SIEMPRE_ABIERTA]: la app personal (y `prueba`) no la reciben distinta y se comportan exactamente como siempre.
 */
fun interface PuertaDeAnalisis {
    fun verificar(): Respuesta?

    companion object {
        val SIEMPRE_ABIERTA = PuertaDeAnalisis { null }
    }
}
