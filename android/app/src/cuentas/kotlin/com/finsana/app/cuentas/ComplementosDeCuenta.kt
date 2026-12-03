package com.finsana.app.cuentas

import android.net.Uri
import com.finsana.app.Servicios
import com.finsana.app.api.PuertaDeAnalisis
import com.finsana.app.api.Ruta

/** Lo que la pantalla de datos sabe hacer por un complemento: abrir los selectores de archivo del sistema (el resultado vuelve por `alResultado`). */
interface PantallaDeArchivos {
    /** La pantalla (para flujos del sistema que necesitan una actividad, como el pago de Google Play). */
    val actividad: android.app.Activity

    fun solicitarGuardar(codigo: Int, nombreSugerido: String)
    fun solicitarAbrir(codigo: Int)
}

/**
 * Lo PROPIO de la variante para UNA cuenta abierta: archivos reales, rutas adicionales y la puerta del análisis. Se crea al abrir la cuenta y se cierra con
 * ella. La implementación base ([NINGUNO]) es la de `prueba`: archivos rechazados, ninguna ruta de más y la puerta siempre abierta; así `prueba` no cambia.
 */
open class ComplementosDeCuenta {
    /** Entrada y salida de archivos de los servicios de la cuenta. Por omisión se rechazan (sin respaldo). */
    open val archivos: com.finsana.app.respaldo.EntradaSalidaArchivos = ArchivosRechazados

    open val rutas: List<Ruta> = emptyList()

    open val puerta: PuertaDeAnalisis = PuertaDeAnalisis.SIEMPRE_ABIERTA

    /** Se llama una vez construidos los [Servicios] de la cuenta (para los complementos que necesitan, por ejemplo, el servicio de respaldo). */
    open fun alCrearServicios(servicios: Servicios) {}

    /** Una pantalla de datos vigente se enlaza (y se desenlaza al destruirse) para poder abrir los selectores de archivo. */
    open fun enlazar(pantalla: PantallaDeArchivos) {}

    open fun desenlazar(pantalla: PantallaDeArchivos) {}

    /** Resultado de un selector. Devuelve `true` si el código era suyo. Se llama desde el hilo principal; el trabajo pasa al hilo de datos. */
    open fun alResultado(codigo: Int, uri: Uri?): Boolean = false

    /** Se cierra junto con la cuenta (hilo de datos). */
    open fun cerrar() {}

    companion object {
        /** Sin complementos: el comportamiento de `prueba`. */
        val NINGUNO = ComplementosDeCuenta()
    }
}
