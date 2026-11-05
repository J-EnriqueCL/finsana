package com.finsana.app

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.rutasBasicas
import com.finsana.app.transporte.ProcesadorPuente
import java.time.Clock
import java.time.ZoneId
import java.util.UUID

/**
 * Raíz de composición de la app: une las piezas una sola vez por proceso. El transporte ([ProcesadorPuente]) no conoce el
 * dominio; el router ([ApiLocal]) no conoce Android.
 */
object Composicion {

    /** Zona horaria de negocio: la misma regla del backend (inicial America/Mazatlan). */
    private val ZONA = ZoneId.of("America/Mazatlan")

    val reloj: Clock = Clock.system(ZONA)

    private val tokenCsrf: String = UUID.randomUUID().toString()

    val procesador: ProcesadorPuente by lazy { ProcesadorPuente(ApiLocal(rutasBasicas(reloj, tokenCsrf))) }
}
