package com.finsana.app.respaldo

import android.content.ContentResolver
import android.net.Uri
import com.finsana.app.datos.Respaldo
import java.io.ByteArrayOutputStream

/** Lectura y escritura de los archivos que la persona elige con el selector del sistema (sin permisos de almacenamiento). */
class ArchivosAndroid(private val resolver: ContentResolver) : EntradaSalidaArchivos {

    override fun leer(uri: Uri, maxBytes: Long): ByteArray {
        val entrada = resolver.openInputStream(uri) ?: throw java.io.IOException("No se pudo abrir el archivo elegido")
        entrada.use { ins ->
            val salida = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = ins.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw Respaldo.RespaldoInvalido("El archivo es demasiado grande para ser un respaldo de FinSana.")
                salida.write(buffer, 0, n)
            }
            return salida.toByteArray()
        }
    }

    override fun escribir(uri: Uri, bytes: ByteArray) {
        // "wt": escribir truncando lo que hubiera.
        val salida = resolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("No se pudo abrir el destino elegido")
        salida.use {
            it.write(bytes)
            it.flush()
        }
    }
}
