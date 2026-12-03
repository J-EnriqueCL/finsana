package com.finsana.app.transporte

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Único hilo de datos de la app. Cada operación sobre los datos (peticiones del puente, respaldo y restauración) debe ejecutarse
 * aquí: así se serializan entre sí y nunca bloquean el hilo de interfaz.
 *
 * El ejecutor por sí solo NO resuelve la concurrencia: la atomicidad de cada operación la dan las transacciones del
 * almacenamiento; esto solo garantiza que no haya dos operaciones simultáneas sobre la misma conexión. Para que no dependa de la
 * disciplina de quien llama, el acceso al almacenamiento llama a [exigirHilo], que falla de inmediato si se invoca desde otro hilo.
 */
object EjecutorDatos {

    @Volatile
    private var hiloDeDatos: Thread? = null

    val hilo: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "finsana-datos").also { hiloDeDatos = it } }

    /** Falla si el llamador no es el hilo de datos. */
    fun exigirHilo() {
        check(Thread.currentThread() === hiloDeDatos) {
            "El acceso a los datos solo se permite desde el hilo de datos (hilo actual: ${Thread.currentThread().name})"
        }
    }
}
