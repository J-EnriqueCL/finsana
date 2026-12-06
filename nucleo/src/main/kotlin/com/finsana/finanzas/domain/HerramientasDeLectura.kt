package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.time.YearMonth

/** Lo que una herramienta puede leer del usuario: solo la posición patrimonial actual, y de solo lectura. */
fun interface FuenteDePosicionActual {
    /** `null` si el usuario no tiene saldos declarados. */
    fun posicionActual(): PosicionPatrimonial?
}

/**
 * Lo que se puede pedir. **Lista cerrada: resolver una fecha, simular un gasto y evaluar su viabilidad** (la tercera, aprobada
 * después de la primera versión). La viabilidad lee el historial de meses cerrados, pero solo devuelve agregados proyectados; no
 * entrega movimientos, deudas ni análisis, y no hay ninguna escritura. Agregar otra exige aprobación y actualizar
 * `docs/asistente-chat.md` y la prueba de exposición.
 */
sealed interface SolicitudDeHerramienta {
    data class ResolverFecha(val expresion: ExpresionDeFecha) : SolicitudDeHerramienta

    data class SimularGasto(val importe: BigDecimal, val expresion: ExpresionDeFecha) : SolicitudDeHerramienta

    /** @property importe el costo del gasto, o `null` si todavía no se sabe. */
    data class ViabilidadDeGasto(val importe: BigDecimal?, val expresion: ExpresionDeFecha) : SolicitudDeHerramienta
}

enum class MotivoHerramientaRechazada(val mensaje: String) {
    FECHA_NO_RESUELTA("No se pudo resolver la fecha."),
    IMPORTE_INVALIDO("El importe a simular debe ser mayor que cero."),
    SIN_SALDOS("No hay saldos declarados para simular."),
}

sealed interface RespuestaDeHerramienta {
    data class FechaDeterminada(val fecha: FechaResuelta) : RespuestaDeHerramienta

    data class GastoSimulado(val simulacion: ResultadoSimulacion) : RespuestaDeHerramienta

    data class ViabilidadEvaluada(val resultado: ResultadoViabilidad) : RespuestaDeHerramienta

    /** Nunca un cero inventado: lo que no se puede calcular se rechaza con su motivo. */
    data class Rechazada(
        val motivo: MotivoHerramientaRechazada,
        val motivoDeFecha: MotivoFechaNoResuelta? = null,
    ) : RespuestaDeHerramienta
}

/**
 * Fachada de las herramientas del asistente: solo lectura y simulación. Una sola puerta ([ejecutar]); no escribe en ningún
 * puerto, no crea análisis y no cierra ni abre periodos.
 */
class HerramientasDeLectura(
    private val resolutor: ResolutorDeFechas,
    private val simulador: SimuladorDeGasto,
    private val historial: FuenteDeHistorial,
    private val posicion: FuenteDePosicionActual,
) {

    private val evaluador = EvaluadorDeViabilidad()

    fun ejecutar(solicitud: SolicitudDeHerramienta): RespuestaDeHerramienta = when (solicitud) {
        is SolicitudDeHerramienta.ResolverFecha -> when (val r = resolutor.resolver(solicitud.expresion)) {
            is ResultadoFecha.Resuelta -> RespuestaDeHerramienta.FechaDeterminada(r.fecha)
            is ResultadoFecha.NoResuelta -> noResuelta(r)
        }

        is SolicitudDeHerramienta.SimularGasto -> simular(solicitud)

        is SolicitudDeHerramienta.ViabilidadDeGasto -> viabilidad(solicitud)
    }

    private fun viabilidad(solicitud: SolicitudDeHerramienta.ViabilidadDeGasto): RespuestaDeHerramienta {
        if (solicitud.importe != null && solicitud.importe.signum() <= 0) {
            return RespuestaDeHerramienta.Rechazada(MotivoHerramientaRechazada.IMPORTE_INVALIDO)
        }
        val fecha = when (val r = resolutor.resolver(solicitud.expresion)) {
            is ResultadoFecha.Resuelta -> r.fecha
            is ResultadoFecha.NoResuelta -> return noResuelta(r)
        }
        val datos = historial.leer(YearMonth.from(fecha.hoy))
        return RespuestaDeHerramienta.ViabilidadEvaluada(evaluador.evaluar(datos, solicitud.importe, fecha))
    }

    private fun simular(solicitud: SolicitudDeHerramienta.SimularGasto): RespuestaDeHerramienta {
        if (solicitud.importe.signum() <= 0) {
            return RespuestaDeHerramienta.Rechazada(MotivoHerramientaRechazada.IMPORTE_INVALIDO)
        }
        val fecha = when (val r = resolutor.resolver(solicitud.expresion)) {
            is ResultadoFecha.Resuelta -> r.fecha
            is ResultadoFecha.NoResuelta -> return noResuelta(r)
        }
        val actual = posicion.posicionActual()
            ?: return RespuestaDeHerramienta.Rechazada(MotivoHerramientaRechazada.SIN_SALDOS)
        return RespuestaDeHerramienta.GastoSimulado(simulador.simular(actual, solicitud.importe, fecha))
    }

    private fun noResuelta(r: ResultadoFecha.NoResuelta) =
        RespuestaDeHerramienta.Rechazada(MotivoHerramientaRechazada.FECHA_NO_RESUELTA, r.motivo)
}
