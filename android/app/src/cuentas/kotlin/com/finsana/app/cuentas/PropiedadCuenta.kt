package com.finsana.app.cuentas

import android.database.sqlite.SQLiteDatabase

/*
 * ETAPA 2.1 (apertura segura; solo variante `prueba`, solo bases POR CUENTA; NO conectada a la sesión ni a la interfaz).
 *
 * MARCA DE PROPIEDAD: una tabla de una sola fila con la huella SHA-256 del UID de la cuenta dueña de la base. Es una comprobación contra la
 * MEZCLA ACCIDENTAL de bases (p. ej. un archivo copiado o renombrado), no cifrado ni protección frente a quien pueda escribir en los
 * archivos de la app. Vive FUERA de las migraciones compartidas (`Migraciones`) y no existe en `finsana.db`.
 */

/** Por qué se rechazó abrir la base de una cuenta. Cada rechazo conserva los archivos tal como estaban. */
enum class MotivoRechazo {
    /** SQLite informó corrupción o `quick_check` no devolvió «ok». No se borra, no se recrea y no se repara. */
    CORRUPTA,

    /** La base existe pero no tiene la marca (o está vacía): no es nuestra, nunca se adopta ni se marca sola. */
    SIN_MARCA,

    /** La marca es de otra cuenta o no tiene la forma esperada. */
    MARCA_DISTINTA,

    /** La base es de un esquema más nuevo que esta app. */
    VERSION_MAS_NUEVA,

    /** Hay restos de una inicialización anterior (o de este mismo intento, que no pudo completarse). Se conservan; su limpieza se diseñará aparte. */
    INICIALIZACION_INTERRUMPIDA,

    /** Para leer la base SQLite necesitaría recuperación con escritura (journal activo o WAL no legible en solo lectura). No se pasa a lectura/escritura. */
    RECUPERACION_REQUERIDA,
}

/** Rechazo tipificado. El mensaje solo lleva el motivo: nunca el UID, ni la huella, ni rutas. */
class AperturaRechazada(val motivo: MotivoRechazo, causa: Throwable? = null) :
    IllegalStateException("Apertura de la base de la cuenta rechazada: $motivo", causa)

object PropiedadCuenta {
    const val TABLA = "propiedad_cuenta"

    /** Sentencias que crean la marca; se ejecutan UNA vez, dentro de la transacción de creación del temporal. */
    fun sentenciasDeCreacion(id: CuentaId, creadoEn: String): List<String> = listOf(
        "CREATE TABLE $TABLA (id INTEGER PRIMARY KEY CHECK (id = 1), huella_uid TEXT NOT NULL CHECK (length(huella_uid) = 64), creado_en TEXT NOT NULL)",
        // La fila no se modifica, no se borra y no admite una segunda: es una guardia contra accidentes, no contra quien reescriba el archivo.
        "CREATE TRIGGER ${TABLA}_sin_update BEFORE UPDATE ON $TABLA BEGIN SELECT RAISE(ABORT, 'La marca de propiedad no se modifica'); END",
        "CREATE TRIGGER ${TABLA}_sin_delete BEFORE DELETE ON $TABLA BEGIN SELECT RAISE(ABORT, 'La marca de propiedad no se borra'); END",
        "CREATE TRIGGER ${TABLA}_sin_segunda BEFORE INSERT ON $TABLA WHEN (SELECT count(*) FROM $TABLA) >= 1 BEGIN SELECT RAISE(ABORT, 'Ya hay una marca de propiedad'); END",
        "INSERT INTO $TABLA (id, huella_uid, creado_en) VALUES (1, '${id.huella}', '$creadoEn')", // la huella es hexadecimal: sin riesgo de inyección
    )

    /**
     * Comprueba la marca con una conexión que SOLO lee (no escribe nada). Lanza [AperturaRechazada] con [MotivoRechazo.SIN_MARCA] si no hay marca
     * y con [MotivoRechazo.MARCA_DISTINTA] si hay otra cosa distinta de exactamente una fila con la huella de [id].
     */
    fun validar(bd: SQLiteDatabase, id: CuentaId) {
        val existe = bd.rawQuery("SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(TABLA)).use { it.moveToFirst() && it.getLong(0) == 1L }
        if (!existe) throw AperturaRechazada(MotivoRechazo.SIN_MARCA)
        val huellas = ArrayList<String?>()
        bd.rawQuery("SELECT huella_uid FROM $TABLA", null).use { while (it.moveToNext()) huellas += it.getString(0) }
        if (huellas.isEmpty()) throw AperturaRechazada(MotivoRechazo.SIN_MARCA)
        if (huellas.size != 1 || huellas[0] != id.huella) throw AperturaRechazada(MotivoRechazo.MARCA_DISTINTA)
    }
}
