package com.finsana.app.autopruebas

import android.net.Uri
import com.finsana.app.datos.Respaldo
import com.finsana.app.respaldo.EntradaSalidaArchivos
import com.finsana.app.respaldo.SelectorArchivos

/** «Sistema de archivos» en memoria para las autopruebas del respaldo: la dirección es el texto de la `Uri`. */
class MemoriaArchivos : EntradaSalidaArchivos {
    val archivos = LinkedHashMap<String, ByteArray>()
    var fallarAlEscribir = false

    /** Simula un destino que guarda un archivo incompleto: la lectura de vuelta debe detectarlo. */
    var truncarAlEscribir = false

    override fun leer(uri: Uri, maxBytes: Long): ByteArray {
        val b = archivos[uri.toString()] ?: throw java.io.IOException("No existe $uri")
        if (b.size > maxBytes) throw Respaldo.RespaldoInvalido("El archivo es demasiado grande para ser un respaldo de FinSana.")
        return b
    }

    override fun escribir(uri: Uri, bytes: ByteArray) {
        if (fallarAlEscribir) throw java.io.IOException("Disco lleno (simulado)")
        archivos[uri.toString()] = if (truncarAlEscribir) bytes.copyOf(bytes.size - 1) else bytes.copyOf()
    }
}

/** Selector falso: anota qué se pidió; la prueba entrega el resultado llamando a `alGuardar` / `alAbrir` (o a `procesar*`). */
class SelectorFalso : SelectorArchivos {
    var nombreGuardar: String? = null
    var aperturas = 0
    override fun guardar(nombreSugerido: String) {
        nombreGuardar = nombreSugerido
    }

    override fun abrir() {
        aperturas++
    }
}
