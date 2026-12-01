package com.finsana.app.asistente

import com.finsana.finanzas.domain.MotivoCuotaAgotada

/**
 * ETAPA 4 (bloque 4.1), SOLO variante `prueba`: lo que el teléfono sabe del proxy del asistente (`servicio-asistente/`, Edge Function de Supabase),
 * como tipos puros. El cliente HTTP real llega en el bloque 4.2; aquí solo está el contrato y se prueba con un cliente falso.
 *
 * Contrato del proxy (leído en `servicio-asistente/supabase/functions/_compartido/manejador.ts`, ver `docs/asistente-chat-etapa4.md` §3.B):
 * la entrada es SOLO la pregunta ya enmascarada (`{IMPORTE_n}`); nada de cifras reales sale del teléfono.
 */

/** Motivos del `422 PREGUNTA_INVALIDA`: los valores exactos de `MotivoPregunta` en `pregunta.ts` (nótese `DEMASIADO_LARGA`). */
enum class MotivoPreguntaDelProxy {
    NO_ES_TEXTO,
    VACIA,
    DEMASIADO_LARGA,
    CARACTERES_NO_PERMITIDOS,
    LLAVES_NO_PERMITIDAS,
    CONTIENE_IMPORTE,
}

/** Lo que devuelve una consulta al proxy, ya clasificado. Ninguna variante guarda la pregunta ni un cuerpo de respuesta. */
sealed interface RespuestaDelProxy {
    /** `200`: una propuesta del modelo (todavía NO confiable: la valida el `InterpreteDeLlamadaPropuesta`). */
    data class Propuesta(
        val herramienta: String,
        val parametros: Map<String, String>,
        val consultasRestantes: Int?,
        val fallosRestantes: Int?,
    ) : RespuestaDelProxy

    /** `422`: el proxy rechazó la pregunta (defensa doble: el teléfono debió filtrarla antes). No cuenta como fallo. */
    data class PreguntaInvalida(val motivo: MotivoPreguntaDelProxy) : RespuestaDelProxy

    /** `429`: 20 consultas o 5 fallos del día. A partir de aquí el asistente sigue en modo local. */
    data class CuotaAgotada(val motivo: MotivoCuotaAgotada) : RespuestaDelProxy

    /**
     * `500`, `502`, `503`, errores de forma de la petición (`400`, `405`, `413`) o cualquier respuesta que no se entiende. [codigo] es un código fijo
     * sin datos de la persona (nunca un cuerpo).
     */
    data class ServicioNoDisponible(val codigo: String) : RespuestaDelProxy

    /** `401` que persiste tras renovar la sesión una vez (lo decide el cliente HTTP del bloque 4.2). */
    data object SesionVencida : RespuestaDelProxy

    /** Sin respuesta: sin conexión o tiempo agotado. No se sabe qué contó el proxy. */
    data object SinRed : RespuestaDelProxy
}

/** Una consulta al proxy. Recibe SOLO la pregunta con marcadores. Puede bloquear hasta el tiempo límite del cliente: no llamar desde el hilo de datos. */
fun interface ClienteDelProxy {
    fun consultar(preguntaEnmascarada: String): RespuestaDelProxy
}
