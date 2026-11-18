package com.finsana.app.cuentas

import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manejador de corrupción de las bases POR CUENTA: no borra, no recrea y no repara nada. El manejador por omisión de Android borra el archivo
 * corrupto y lo recrea vacío, lo que con cuentas sería pérdida silenciosa de datos. Aquí solo se cuenta el aviso: la apertura falla y los
 * archivos se conservan para recuperarlos.
 */
class ManejadorSinBorrado : DatabaseErrorHandler {
    private val avisos = AtomicInteger()

    /** Cuántas veces SQLite informó corrupción a este manejador. */
    val avisosDeCorrupcion: Int get() = avisos.get()

    override fun onCorruption(db: SQLiteDatabase) {
        avisos.incrementAndGet()
    }
}
