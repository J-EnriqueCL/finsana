package com.finsana.app.sesion

import com.finsana.app.transporte.ProcesadorPuente
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * ETAPA 3: reparte los mensajes del puente a los servicios de la cuenta ACTUAL y descarta las respuestas que llegan tarde. No depende de Android.
 *
 *  - Si la sesión del puente ya no es vigente (se bloqueó o cerró la cuenta, o cambió la sesión), responde 401 de inmediato sin tocar datos.
 *  - La vigencia se comprueba otra vez en el hilo de datos, justo antes de procesar: una petición que estaba en cola cuando se cerró la cuenta
 *    recibe 401 y no se ejecuta.
 *  - La petición que ya está ejecutándose termina de forma atómica (el cierre de la cuenta va detrás de ella en el mismo hilo).
 *  - Si la respuesta está lista cuando la sesión ya no es vigente, se DESCARTA: no se entrega ni se registra su contenido.
 *
 * @param proveedor los servicios de la cuenta abierta; se llama en el hilo de datos. `null` (o una excepción de cuenta cerrada) = sin cuenta.
 * @param sinCuenta procesador neutro cuyo control deniega todo (401 NO_AUTENTICADO).
 */
class DespachadorDePuente(
    private val proveedor: () -> ProcesadorPuente?,
    private val sinCuenta: ProcesadorPuente,
    private val ejecutor: Executor,
    private val principal: Executor,
    private val vigente: () -> Boolean,
) {
    fun despachar(texto: String, entregar: (String) -> Unit) {
        if (!vigente()) {
            entregar(sinCuenta.procesar(texto))
            return
        }
        try {
            ejecutor.execute {
                val respuesta = if (!vigente()) sinCuenta.procesar(texto) else procesadorActual().procesar(texto)
                principal.execute { if (vigente()) entregar(respuesta) /* si no, respuesta tardía: se descarta */ }
            }
        } catch (e: RejectedExecutionException) {
            entregar(sinCuenta.rechazarMensaje(texto, 503, "APLICACION_OCUPADA", "La aplicación no puede atender la solicitud ahora"))
        }
    }

    private fun procesadorActual(): ProcesadorPuente = try {
        proveedor() ?: sinCuenta
    } catch (e: Exception) {
        sinCuenta // cuenta cerrada u otro fallo al obtener los servicios: nada se atiende
    }
}
