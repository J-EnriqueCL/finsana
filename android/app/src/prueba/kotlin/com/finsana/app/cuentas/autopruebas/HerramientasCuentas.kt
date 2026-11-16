package com.finsana.app.cuentas.autopruebas

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.finsana.app.cuentas.AperturaRechazada
import com.finsana.app.cuentas.BaseDeCuentaSqlite
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.PropiedadCuenta
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Medidas informativas que el informe de las autopruebas muestra aparte de los casos aprobados o fallidos. */
object MedidasCuentas {
    val lineas = CopyOnWriteArrayList<String>()

    fun nota(texto: String) {
        lineas += texto
        Log.i("FinSanaCuentas", texto)
    }
}

fun directorioBases(contexto: Context): File = contexto.getDatabasePath("x.db").parentFile ?: throw FalloCuentas("sin directorio de bases")

/** Archivos del directorio de bases cuyo nombre empieza por alguno de los prefijos (incluye auxiliares y temporales heredados). */
fun archivosConPrefijo(contexto: Context, prefijos: List<String>): List<File> =
    directorioBases(contexto).listFiles().orEmpty().filter { f -> prefijos.any { f.name.startsWith(it) } }

/** Borra SOLO los archivos de los prefijos dados (los que el propio caso creó). Nunca usa un patrón global y nunca toca finsana.db. */
fun borrarPrefijos(contexto: Context, prefijos: List<String>) {
    archivosConPrefijo(contexto, prefijos).forEach { it.delete() }
}

/** Descripción de los archivos presentes (solo sufijo y tamaño; sin nombres derivados de UID) para informar de restos. */
fun describirRestos(archivos: List<File>): List<String> =
    archivos.sortedBy { it.name }.map { (if (".db.nueva" in it.name) "temporal" + it.name.substringAfter(".db.nueva") else "base" + it.name.substringAfter(".db")) + " (" + it.length() + " bytes)" }

/** Huella de cada archivo de cuentas del directorio (incluidos auxiliares y temporales). */
fun foto(contexto: Context): Map<String, HuellaArchivo> =
    directorioBases(contexto).listFiles().orEmpty().filter { it.name.startsWith("finsana-") }.associate { it.name to HuellaArchivo.de(it) }

fun diferencias(antes: Map<String, HuellaArchivo>, despues: Map<String, HuellaArchivo>): List<String> =
    (antes.keys + despues.keys).sorted().mapNotNull { n ->
        val a = antes[n]
        val d = despues[n]
        when {
            a == null -> "creado ${sufijo(n)}"
            d == null -> "BORRADO ${sufijo(n)}"
            a != d -> "modificado ${sufijo(n)}"
            else -> null
        }
    }

/** Solo el sufijo del nombre (`.db`, `.db-wal`…), para no escribir nombres derivados del UID en el informe. */
private fun sufijo(nombre: String): String =
    if (".db.nueva" in nombre) "temporal" + nombre.substringAfter(".db.nueva") else "base" + nombre.substringAfter(".db")

/** Hace la marca de la cuenta con un instante fijo. */
fun marcaDe(id: CuentaId): List<String> = PropiedadCuenta.sentenciasDeCreacion(id, "2026-01-01T00:00:00.000000Z")

/**
 * Crea a mano una base (archivo, sentencias y `user_version`) para fabricar situaciones. Sin WAL de compatibilidad salvo que se pida; al cerrar la
 * última conexión SQLite deja el archivo principal completo y sin auxiliares.
 */
fun fabricarBase(archivo: File, sentencias: List<String>, version: Int, wal: Boolean) {
    archivo.parentFile?.mkdirs()
    val banderas = SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.OPEN_READWRITE or (if (wal) 0 else BaseDeCuentaSqlite.DESACTIVAR_WAL_DE_COMPATIBILIDAD)
    val bd = SQLiteDatabase.openDatabase(archivo.path, null, banderas)
    try {
        bd.rawQuery(if (wal) "PRAGMA journal_mode=WAL" else "PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
        bd.beginTransaction()
        try {
            sentencias.forEach { bd.execSQL(it) }
            bd.setTransactionSuccessful()
        } finally {
            bd.endTransaction()
        }
        bd.execSQL("PRAGMA user_version = $version")
    } finally {
        bd.close()
    }
}

fun escribirVersion(archivo: File, version: Int) {
    val bd = SQLiteDatabase.openDatabase(archivo.path, null, SQLiteDatabase.OPEN_READWRITE)
    try {
        bd.version = version
    } finally {
        bd.close()
    }
}

/** Lee un valor de un archivo con una conexión de SOLO LECTURA. */
fun escalarSoloLectura(archivo: File, sql: String): String? {
    val bd = SQLiteDatabase.openDatabase(archivo.path, null, SQLiteDatabase.OPEN_READONLY)
    try {
        return bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }
    } finally {
        bd.close()
    }
}

fun contenidoDe(archivo: File): ByteArray = archivo.readBytes()

/**
 * Mide qué hace la validación de SOLO LECTURA sobre los archivos: devuelve el resultado ("VALIDA", el motivo o la excepción) y anota qué archivos
 * aparecieron, cambiaron o desaparecieron. Exige que el archivo PRINCIPAL quede idéntico (contenido y fecha); lo que SQLite haga con los
 * auxiliares solo se mide y se informa, no se da por garantizado.
 */
fun medirSoloLectura(contexto: Context, etiqueta: String, archivo: File, id: CuentaId): String {
    val antes = foto(contexto)
    val resultado = try {
        BaseDeCuentaSqlite({ "2026-01-01T00:00:00.000000Z" }).validarSoloLectura(archivo, id)
        "VALIDA"
    } catch (e: AperturaRechazada) {
        e.motivo.name
    } catch (t: Throwable) {
        "EXCEPCION ${t.javaClass.simpleName}"
    }
    val despues = foto(contexto)
    val cambios = diferencias(antes, despues)
    afirmar(antes[archivo.name] == despues[archivo.name], { "$etiqueta: el archivo PRINCIPAL cambió durante la validación de solo lectura (${cambios})" })
    MedidasCuentas.nota("MEDIDA $etiqueta: resultado=$resultado; cambios en archivos tras la validación en solo lectura: ${if (cambios.isEmpty()) "ninguno" else cambios.joinToString(", ")}")
    return resultado
}
