package com.finsana.app

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.rutasBasicas
import com.finsana.app.api.rutasPatrimonio
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.ActivoRepositorioSqlite
import com.finsana.app.datos.ConexionSqlite
import com.finsana.app.datos.DeudaRepositorioSqlite
import com.finsana.app.datos.PasivoRepositorioSqlite
import com.finsana.app.datos.PosicionPatrimonialRepositorioSqlite
import com.finsana.app.datos.TransaccionesLocales
import com.finsana.app.transporte.ProcesadorPuente
import com.finsana.finanzas.domain.ActivoService
import com.finsana.finanzas.domain.DeudaService
import com.finsana.finanzas.domain.PasivoService
import java.time.Clock

/**
 * Todo lo que se construye sobre UN almacén: transacciones, repositorios, servicios del núcleo y el router. La app crea uno
 * (sobre `finsana.db`); las autopruebas del emulador crean otros sobre bases temporales con exactamente el mismo cableado.
 */
class Servicios(
    val almacen: Almacen,
    val reloj: Clock,
    tokenCsrf: String,
    verificarHilo: () -> Unit,
) {
    val transacciones = TransaccionesLocales(ConexionSqlite(almacen), verificarHilo)

    val deudas = DeudaRepositorioSqlite(almacen)
    val activos = ActivoRepositorioSqlite(almacen)
    val pasivos = PasivoRepositorioSqlite(almacen)
    val posicion = PosicionPatrimonialRepositorioSqlite(almacen)

    val deudaService = DeudaService(deudas, reloj, transacciones)
    val activoService = ActivoService(activos, reloj, transacciones)
    val pasivoService = PasivoService(pasivos, reloj, transacciones)

    val api = ApiLocal(rutasBasicas(reloj, tokenCsrf) + rutasPatrimonio(deudaService, activoService, pasivoService))

    val procesador = ProcesadorPuente(api)
}
