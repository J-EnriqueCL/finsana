package com.finsana.app

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.PuertaDeAnalisis
import com.finsana.app.api.Ruta
import com.finsana.app.api.rutasBasicas
import com.finsana.app.api.rutasAnalisis
import com.finsana.app.api.rutasMovimientos
import com.finsana.app.api.rutasPatrimonio
import com.finsana.app.api.rutasPerfil
import com.finsana.app.api.rutasPeriodos
import com.finsana.app.api.rutasRequisitos
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.ActivoRepositorioSqlite
import com.finsana.app.datos.AnalisisRepositorioSqlite
import com.finsana.app.datos.ConexionSqlite
import com.finsana.app.datos.DeudaRepositorioSqlite
import com.finsana.app.datos.MovimientoRepositorioSqlite
import com.finsana.app.datos.PerfilRepositorioSqlite
import com.finsana.app.datos.PeriodoRepositorioSqlite
import com.finsana.app.datos.SaldoPeriodoRepositorioSqlite
import com.finsana.app.datos.PasivoRepositorioSqlite
import com.finsana.app.datos.PosicionPatrimonialRepositorioSqlite
import com.finsana.app.datos.TransaccionesLocales
import com.finsana.app.transporte.ProcesadorPuente
import com.finsana.finanzas.domain.ActivoService
import com.finsana.difuso.domain.MotorDifusoKotlin
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.DeudaService
import com.finsana.finanzas.domain.GastoReferenciaService
import com.finsana.finanzas.domain.GeneradorRecomendacionesPorReglas
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.MovimientoService
import com.finsana.finanzas.domain.PerfilService
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.RequisitosAnalisisService
import com.finsana.finanzas.domain.ResumenPeriodoService
import com.finsana.finanzas.domain.PasivoService
import android.content.Context
import com.finsana.app.api.rutasRespaldo
import com.finsana.app.respaldo.EntradaSalidaArchivos
import com.finsana.app.respaldo.ServicioRespaldo
import java.time.Clock

/**
 * Todo lo que se construye sobre UN almacén: transacciones, repositorios, servicios del núcleo y el router. La app crea uno
 * (sobre `finsana.db`); las autopruebas del emulador crean otros sobre bases temporales con exactamente el mismo cableado.
 */
class Servicios(
    val almacen: Almacen,
    val reloj: Clock,
    tokenCsrf: String,
    bytesFcl: ByteArray,
    contexto: Context,
    archivos: EntradaSalidaArchivos,
    verificarHilo: () -> Unit,
    /** Sin valor por omisión: quien construye `Servicios` elige EXPLÍCITAMENTE el control de acceso (ver `ControlAcceso`). */
    control: ControlAcceso,
    /** Rutas que solo ciertas variantes registran (hoy, la de `prueba`). Por omisión no hay ninguna: la app personal no cambia. */
    rutasAdicionales: List<Ruta> = emptyList(),
    /** Puerta de `POST /periodos/{mes}/analisis`. Por omisión siempre abierta: la app personal no cambia. */
    puertaAnalisis: PuertaDeAnalisis = PuertaDeAnalisis.SIEMPRE_ABIERTA,
) {
    val transacciones = TransaccionesLocales(ConexionSqlite(almacen), verificarHilo)

    val deudas = DeudaRepositorioSqlite(almacen)
    val activos = ActivoRepositorioSqlite(almacen)
    val pasivos = PasivoRepositorioSqlite(almacen)
    val posicion = PosicionPatrimonialRepositorioSqlite(almacen)
    val movimientos = MovimientoRepositorioSqlite(almacen)
    val periodos = PeriodoRepositorioSqlite(almacen)
    val saldos = SaldoPeriodoRepositorioSqlite(almacen)
    val analisisRepositorio = AnalisisRepositorioSqlite(almacen)
    val perfiles = PerfilRepositorioSqlite(almacen)

    val deudaService = DeudaService(deudas, reloj, transacciones)
    val activoService = ActivoService(activos, reloj, transacciones)
    val pasivoService = PasivoService(pasivos, reloj, transacciones)

    val movimientoService = MovimientoService(movimientos, periodos, deudas, reloj, transacciones)
    val periodoService = PeriodoService(periodos, saldos, posicion, reloj, transacciones)
    val resumenService = ResumenPeriodoService(movimientos, periodos, reloj, transacciones)
    val indicadorService = IndicadorFinancieroService()
    val motor = MotorDifusoKotlin(bytesFcl)
    val gastoReferenciaService = GastoReferenciaService(movimientos, periodos, transacciones)
    val requisitosService = RequisitosAnalisisService(periodoService, resumenService, gastoReferenciaService, indicadorService, movimientos, reloj, transacciones)
    val analisisService = AnalisisService(
        periodos, periodoService, resumenService, gastoReferenciaService, indicadorService, motor,
        GeneradorRecomendacionesPorReglas(), analisisRepositorio, reloj, transacciones,
    )

    val perfilService = PerfilService(perfiles, reloj, transacciones)

    val respaldo = ServicioRespaldo(contexto, almacen, transacciones, reloj, archivos)

    val api = ApiLocal(
        rutasBasicas(reloj, tokenCsrf) +
            rutasPatrimonio(deudaService, activoService, pasivoService) +
            rutasMovimientos(movimientoService) +
            rutasPeriodos(periodoService, resumenService, indicadorService, reloj) +
            rutasAnalisis(analisisService, puertaAnalisis) +
            rutasRequisitos(requisitosService) +
            rutasPerfil(perfilService) +
            rutasRespaldo(respaldo) +
            rutasAdicionales,
        control,
    )

    val procesador = ProcesadorPuente(api)
}
