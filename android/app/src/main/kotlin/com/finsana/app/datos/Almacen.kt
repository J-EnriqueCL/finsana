package com.finsana.app.datos

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Base de datos local (SQLite del sistema, sin librerías). Un único objeto por archivo; toda operación debe ocurrir en el hilo de
 * datos ([verificarHilo]).
 *
 * Configuración de cada conexión:
 * - claves foráneas ACTIVADAS (en SQLite están apagadas por defecto);
 * - `synchronous = FULL` (se prefiere durabilidad a velocidad: son datos financieros y las escrituras son pocas);
 * - sin WAL: una sola conexión y un solo hilo, no hace falta concurrencia de lectores.
 *
 * Las migraciones ([Migraciones]) se ejecutan dentro de la transacción que abre `SQLiteOpenHelper`: o se aplican todas o ninguna.
 *
 * @param nombre archivo de la base; `null` crea una base en memoria (pruebas).
 * @param version versión de esquema a abrir (solo las pruebas de migración usan otra distinta de [Migraciones.VERSION_ACTUAL]).
 * @param manejadorErrores qué hacer si SQLite informa de corrupción. `null` (el valor por omisión, y el que usan la app personal y sus
 * pruebas) conserva el comportamiento de Android: el manejador por omisión BORRA la base y la recrea vacía. Solo las bases por cuenta de la
 * variante `prueba` inyectan uno que no borra nada.
 */
class Almacen(
    contexto: Context,
    nombre: String?,
    version: Int = Migraciones.VERSION_ACTUAL,
    private val verificarHilo: () -> Unit = {},
    manejadorErrores: DatabaseErrorHandler? = null,
) : SQLiteOpenHelper(contexto, nombre, null, version, manejadorErrores) {

    val bd: SQLiteDatabase
        get() {
            verificarHilo()
            return writableDatabase
        }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    private val versionObjetivo: Int = version

    override fun onCreate(db: SQLiteDatabase) {
        // Base nueva: se aplican todas las migraciones desde 0 hasta la versión pedida.
        Migraciones.sentencias(0, versionObjetivo).forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, versionAnterior: Int, versionNueva: Int) {
        Migraciones.sentencias(versionAnterior, versionNueva).forEach { db.execSQL(it) }
    }

    override fun onDowngrade(db: SQLiteDatabase, versionAnterior: Int, versionNueva: Int) {
        // Una base de una versión MÁS NUEVA que esta app no se toca: sería perder o corromper datos.
        throw IllegalStateException("La base de datos es de una versión más reciente ($versionAnterior) que esta app ($versionNueva)")
    }

    override fun onOpen(db: SQLiteDatabase) {
        db.execSQL("PRAGMA synchronous = FULL")
    }

    /** Ejecuta una consulta y mapea cada fila. Los parámetros se enlazan SIEMPRE como cadenas (nunca como números). */
    fun <T> consultar(sql: String, vararg argumentos: String, mapa: (Cursor) -> T): List<T> {
        val resultado = ArrayList<T>()
        bd.rawQuery(sql, argumentos).use { c ->
            while (c.moveToNext()) resultado += mapa(c)
        }
        return resultado
    }
}
