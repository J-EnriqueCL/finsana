package com.finsana.app.sesion

import android.net.Uri
import com.finsana.app.Servicios
import com.finsana.app.api.Ruta
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.cuentas.PantallaDeArchivos
import com.finsana.app.respaldo.EntradaSalidaArchivos
import com.finsana.app.respaldo.SelectorArchivos
import com.finsana.app.respaldo.ServicioRespaldo

/**
 * Lo que `prueba` añade a una cuenta abierta: el chat (con su cierre), las rutas de los contadores de la sugerencia y el RESPALDO de la cuenta, con los
 * selectores de archivo del sistema (el mismo mecanismo que la comercial). El archivo no va cifrado y no incluye la marca de propiedad de la base: al
 * restaurar, la cuenta sigue siendo la misma aunque el archivo venga de otra (la interfaz lo advierte antes de confirmar).
 */
class ComplementosDePrueba(
    private val asistente: ComplementosDeCuenta,
    rutasPropias: List<Ruta>,
    override val archivos: EntradaSalidaArchivos,
) : ComplementosDeCuenta() {
    override val rutas: List<Ruta> = asistente.rutas + rutasPropias

    private var respaldo: ServicioRespaldo? = null

    @Volatile
    private var pantalla: PantallaDeArchivos? = null

    override fun alCrearServicios(servicios: Servicios) {
        respaldo = servicios.respaldo
    }

    override fun enlazar(pantalla: PantallaDeArchivos) {
        this.pantalla = pantalla
        respaldo?.selector = object : SelectorArchivos {
            override fun guardar(nombreSugerido: String) = pantalla.solicitarGuardar(CODIGO_GUARDAR, nombreSugerido)
            override fun abrir() = pantalla.solicitarAbrir(CODIGO_ABRIR)
        }
    }

    override fun desenlazar(pantalla: PantallaDeArchivos) {
        if (this.pantalla !== pantalla) return
        this.pantalla = null
        respaldo?.selector = null
    }

    override fun alResultado(codigo: Int, uri: Uri?): Boolean {
        when (codigo) {
            CODIGO_GUARDAR -> respaldo?.alGuardar(uri)
            CODIGO_ABRIR -> respaldo?.alAbrir(uri)
            else -> return false
        }
        return true
    }

    /** Hilo de datos, al cerrar la cuenta. */
    override fun cerrar() {
        pantalla = null
        respaldo?.selector = null
        asistente.cerrar()
    }

    private companion object {
        const val CODIGO_GUARDAR = 4101
        const val CODIGO_ABRIR = 4102
    }
}
