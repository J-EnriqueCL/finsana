package com.finsana.app.sesion

import com.finsana.app.api.Ruta
import com.finsana.app.cuentas.ComplementosDeCuenta

/** Lo que `prueba` añade a una cuenta abierta: el chat (con su cierre) y las rutas de los contadores de la sugerencia. */
class ComplementosDePrueba(private val asistente: ComplementosDeCuenta, rutasPropias: List<Ruta>) : ComplementosDeCuenta() {
    override val rutas: List<Ruta> = asistente.rutas + rutasPropias

    /** Hilo de datos, al cerrar la cuenta. */
    override fun cerrar() = asistente.cerrar()
}
