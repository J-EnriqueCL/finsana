package com.finsana.app.datos

/**
 * Motor transaccional real: SQLite.
 *
 * - La transacción exterior es INMEDIATA (`beginTransactionNonExclusive`): toma el bloqueo de escritura al empezar, así que dos
 *   escrituras nunca se intercalan. Con una sola conexión y un solo hilo no hay contención; esto protege además de cualquier uso
 *   accidental de otra conexión.
 * - El modo de solo lectura lo aplica el PROPIO motor con `PRAGMA query_only = ON` mientras dura la transacción: cualquier
 *   INSERT, UPDATE o DELETE falla con `SQLiteReadOnlyException` (no hay escrituras descartadas en silencio).
 * - Revertir = terminar la transacción sin marcarla como exitosa. Si el motor ya no está en una transacción, no hace nada.
 *
 * No traduce los bloqueos de PostgreSQL (`FOR NO KEY UPDATE`): no existen bloqueos por fila en SQLite.
 */
class ConexionSqlite(private val almacen: Almacen) : ConexionTransaccional {

    override fun comenzar(soloLectura: Boolean) {
        val bd = almacen.bd
        bd.beginTransactionNonExclusive()
        if (soloLectura) {
            try {
                bd.execSQL("PRAGMA query_only = ON")
            } catch (e: RuntimeException) {
                bd.endTransaction()
                throw e
            }
        }
    }

    override fun confirmar() {
        val bd = almacen.bd
        try {
            bd.setTransactionSuccessful()
            bd.endTransaction()
        } finally {
            apagarSoloLectura()
        }
    }

    override fun revertir() {
        val bd = almacen.bd
        try {
            if (bd.inTransaction()) bd.endTransaction()
        } finally {
            apagarSoloLectura()
        }
    }

    private fun apagarSoloLectura() {
        // Siempre se deja la conexión en modo normal para la siguiente operación.
        almacen.bd.execSQL("PRAGMA query_only = OFF")
    }
}
