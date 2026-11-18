package com.finsana.app.cuentas

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException

/*
 * ETAPA 2.1: operaciones de archivos que usa la apertura segura. Van detrás de una interfaz para poder probar la lógica de orden y de
 * restos con un sistema de archivos SIMULADO (JVM) y la implementación real en el emulador.
 */

/** El nombre ya existía (reserva exclusiva). */
class NombreYaExiste : IOException("El nombre ya existe")

interface SistemaDeArchivos {
    fun asegurarDirectorio(directorio: File)

    /** Nombres de los archivos del directorio (vacío si no existe). */
    fun listar(directorio: File): List<String>

    /** Crea el archivo VACÍO con `O_CREAT|O_EXCL`: atómico, nunca trunca ni escribe; si existía lanza [NombreYaExiste]. */
    fun reservarExclusivo(archivo: File)

    /** `fsync` de un archivo o directorio, de mejor esfuerzo: no lanza ni garantiza nada frente a pérdida de energía. */
    fun sincronizar(ruta: File)
}

object SistemaDeArchivosAndroid : SistemaDeArchivos {
    override fun asegurarDirectorio(directorio: File) {
        directorio.mkdirs()
    }

    override fun listar(directorio: File): List<String> = directorio.list()?.toList() ?: emptyList()

    override fun reservarExclusivo(archivo: File) {
        try {
            val fd = Os.open(archivo.path, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL, 384 /* 0600 */)
            Os.close(fd)
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.EEXIST) throw NombreYaExiste()
            throw IOException("No se pudo reservar el archivo (errno ${e.errno}: ${OsConstants.errnoName(e.errno)})", e)
        }
    }

    override fun sincronizar(ruta: File) {
        try {
            val fd = Os.open(ruta.path, OsConstants.O_RDONLY, 0)
            try {
                Os.fsync(fd)
            } finally {
                Os.close(fd)
            }
        } catch (_: Exception) {
            // mejor esfuerzo
        }
    }
}

/** Qué hay en disco para una cuenta, ANTES de abrir nada. */
enum class EstadoArchivos {
    /** No hay ningún archivo de la cuenta: se puede intentar la reserva exclusiva. */
    NUEVA,

    /** Existe el archivo definitivo y no hay restos de inicialización. */
    EXISTENTE,

    /** Hay restos de una inicialización anterior (temporal heredado o auxiliares huérfanos, con o sin archivo principal). Se conservan y se rechaza. */
    INTERRUMPIDA;

    companion object {
        /** Sufijo del temporal de un diseño anterior. Ya no se crea, pero los que existan siguen bloqueando y no se tocan. */
        const val SUFIJO_TEMPORAL = ".nueva"

        /**
         *  - Cualquier archivo cuyo nombre empiece por `<base>.nueva` (temporal heredado y sus auxiliares): interrumpida.
         *  - Sin archivo definitivo pero con auxiliares suyos (`<base>-…`): interrumpida (un journal viejo podría aplicarse sobre una base nueva).
         *  - Con archivo definitivo, un `-journal` o `-wal` pueden ser normales: lo decide SQLite en la validación de solo lectura.
         */
        fun clasificar(archivos: SistemaDeArchivos, directorio: File, nombreDeBase: String): EstadoArchivos {
            val nombres = archivos.listar(directorio)
            if (nombres.any { it.startsWith(nombreDeBase + SUFIJO_TEMPORAL) }) return INTERRUMPIDA
            val existe = nombres.contains(nombreDeBase)
            if (!existe && nombres.any { it.startsWith("$nombreDeBase-") }) return INTERRUMPIDA
            return if (existe) EXISTENTE else NUEVA
        }
    }
}
