package com.finsana.app.transporte

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Único hilo de datos de la app. Cada operación sobre los datos (peticiones del puente y, más adelante, el respaldo y la
 * restauración) debe ejecutarse aquí: así se serializan entre sí y nunca bloquean el hilo de interfaz.
 *
 * El ejecutor por sí solo NO resuelve la concurrencia: la atomicidad de cada operación la dan las transacciones del
 * almacenamiento; esto solo garantiza que no haya dos operaciones simultáneas sobre la misma conexión.
 */
object EjecutorDatos {
    val hilo: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "finsana-datos") }
}
