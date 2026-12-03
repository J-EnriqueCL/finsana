package com.finsana.app.cuentas

import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import android.os.Looper
import com.finsana.app.datos.Migraciones
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * SQLite real de la apertura segura. Todo ocurre fuera del hilo principal. Nunca abre con el ayudante `Almacen` (que migra): usa
 * `SQLiteDatabase.openDatabase` directamente, con [ManejadorSinBorrado], y la validación es SIEMPRE de solo lectura.
 *
 * @param creadoEn instante (texto) que se guarda en la marca.
 * @param exigirHilo comprobación del hilo; por omisión, que no sea el principal.
 * @param alAntesDeConfirmar gancho SOLO de pruebas (nulo en la app): se ejecuta dentro de la transacción de la marca, antes de confirmarla.
 */
class BaseDeCuentaSqlite(
    private val creadoEn: () -> String,
    private val exigirHilo: () -> Unit = { exigirHiloNoPrincipal() },
    private val alAntesDeConfirmar: (() -> Unit)? = null,
) : BaseDeCuenta {

    private val abiertas = AtomicInteger()

    override fun conexionesAbiertas(): Int = abiertas.get()

    private fun abrir(archivo: File, banderas: Int): SQLiteDatabase {
        val bd = SQLiteDatabase.openDatabase(archivo.path, null, banderas, ManejadorSinBorrado())
        abiertas.incrementAndGet()
        return bd
    }

    private fun cerrar(bd: SQLiteDatabase) {
        try {
            bd.close()
        } finally {
            abiertas.decrementAndGet()
        }
    }

    private fun texto(bd: SQLiteDatabase, sql: String): String? = bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    override fun inicializarMarca(archivo: File, id: CuentaId, autorizacion: AutorizacionDeInicializacion) {
        exigirHilo()
        autorizacion.consumir(archivo, id) // solo con una reserva exclusiva exitosa de esta ejecución
        // El archivo ya existe (lo reservó este intento con O_EXCL): no se pide CREATE_IF_NECESSARY. DISABLE_COMPATIBILITY_WAL (1 shl 30) evita que Android
        // ponga el modo WAL de compatibilidad en la conexión; el modo se fija y se comprueba explícitamente a continuación.
        val bd = abrir(archivo, SQLiteDatabase.OPEN_READWRITE or DESACTIVAR_WAL_DE_COMPATIBILIDAD)
        try {
            val modo = texto(bd, "PRAGMA journal_mode=DELETE")
            check(modo.equals("delete", ignoreCase = true)) { "El modo de journal del temporal no es DELETE" }
            bd.execSQL("PRAGMA synchronous = FULL")
            bd.beginTransaction()
            try {
                PropiedadCuenta.sentenciasDeCreacion(id, creadoEn()).forEach { bd.execSQL(it) }
                alAntesDeConfirmar?.invoke()
                bd.setTransactionSuccessful()
            } finally {
                bd.endTransaction()
            }
            comprobarIntegridad(bd)
        } finally {
            cerrar(bd)
        }
    }

    override fun validarSoloLectura(archivo: File, id: CuentaId) {
        exigirHilo()
        val bd = try {
            abrir(archivo, SQLiteDatabase.OPEN_READONLY)
        } catch (e: SQLiteException) {
            throw clasificar(e, archivo)
        }
        try {
            try {
                comprobarIntegridad(bd)
                PropiedadCuenta.validar(bd, id)
                val version = texto(bd, "PRAGMA user_version")?.toIntOrNull() ?: 0
                if (version > Migraciones.VERSION_ACTUAL) throw AperturaRechazada(MotivoRechazo.VERSION_MAS_NUEVA)
            } catch (e: SQLiteException) {
                throw clasificar(e, archivo)
            }
        } finally {
            cerrar(bd)
        }
    }

    /** `quick_check`: detecta fallos de estructura y de páginas; NO es una garantía completa de integridad (ni del contenido de los datos). */
    private fun comprobarIntegridad(bd: SQLiteDatabase) {
        val resultado = texto(bd, "PRAGMA quick_check(1)")
        if (resultado != "ok") throw AperturaRechazada(MotivoRechazo.CORRUPTA)
    }

    private fun clasificar(e: SQLiteException, archivo: File): Throwable = when {
        e is SQLiteDatabaseCorruptException -> AperturaRechazada(MotivoRechazo.CORRUPTA, e)
        e is SQLiteReadOnlyDatabaseException -> AperturaRechazada(MotivoRechazo.RECUPERACION_REQUERIDA, e)
        e is SQLiteCantOpenDatabaseException && hayAuxiliares(archivo) -> AperturaRechazada(MotivoRechazo.RECUPERACION_REQUERIDA, e)
        else -> e
    }

    private fun hayAuxiliares(archivo: File): Boolean = listOf("-journal", "-wal", "-shm").any { File(archivo.path + it).exists() }

    companion object {
        /** `SQLiteDatabase.DISABLE_COMPATIBILITY_WAL` (oculta en el SDK público). Antes de Android 9 no existe el WAL de compatibilidad y se ignora. */
        const val DESACTIVAR_WAL_DE_COMPATIBILIDAD = 1 shl 30

        fun exigirHiloNoPrincipal() {
            check(Looper.getMainLooper().thread !== Thread.currentThread()) { "La validación de la base no puede ejecutarse en el hilo principal" }
        }
    }
}
