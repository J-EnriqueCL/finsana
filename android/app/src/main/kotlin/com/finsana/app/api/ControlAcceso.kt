package com.finsana.app.api

/**
 * Puerta de acceso del puente: decide si una solicitud (ya validada en su forma) puede atenderse. Es la ÚNICA autoridad nativa sobre
 * el acceso a los datos locales: lo que el frontend muestre u oculte es comodidad, no autorización.
 *
 * Reglas del contrato:
 *  - Se consulta en [ApiLocal.manejar] ANTES de buscar la ruta: una ruta desconocida, o con otro método, tampoco la elude ni revela si existe.
 *  - Se consulta UNA vez por solicitud.
 *  - Cualquier excepción (o error) al consultarla cuenta como DENEGACIÓN, nunca como autorización.
 *  - No hay valor por omisión: ni [ApiLocal] ni `Servicios` aceptan un control implícito. Cada variante de la app declara el suyo en su
 *    propio `ConfiguracionAcceso` (una variante sin él no compila), de modo que ninguna queda abierta por olvido.
 *
 * Una implementación restrictiva debería comparar método y ruta con una lista EXPLÍCITA y exacta (nunca con prefijos o comodines) y
 * denegar todo lo demás.
 */
interface ControlAcceso {
    fun permite(solicitud: Solicitud): Boolean
}

/**
 * PERMISIVO: deja pasar todo. Es el comportamiento de siempre de la app personal (sin cuentas: la protección es el bloqueo del teléfono).
 * Lo eligen EXPLÍCITAMENTE las variantes `debug` y `release` en su `ConfiguracionAcceso`, y las pruebas que no prueban el acceso.
 * La variante `prueba` NO lo usa: declara el suyo, aparte (ver `ControlTransitorioPrueba`).
 */
object ControlAbierto : ControlAcceso {
    override fun permite(solicitud: Solicitud): Boolean = true
}
