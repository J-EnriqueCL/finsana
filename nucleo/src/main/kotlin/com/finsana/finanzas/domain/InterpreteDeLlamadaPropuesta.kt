package com.finsana.finanzas.domain

/**
 * Lo que el modelo propone: el nombre de una herramienta y sus parámetros **en texto**. El JSON lo analiza otra capa; este
 * tipo no lleva dependencias. Es una entrada **no confiable**.
 */
data class LlamadaPropuesta(val herramienta: String, val parametros: Map<String, String>)

enum class MotivoLlamadaInvalida {
    HERRAMIENTA_DESCONOCIDA,
    PARAMETROS_INVALIDOS,

    /** El importe no es un marcador `{IMPORTE_n}`: el modelo no debe llevar cifras reales. */
    IMPORTE_NO_ES_MARCADOR,

    /** El marcador no existe en la pregunta enmascarada de esta consulta. */
    MARCADOR_INEXISTENTE,
}

sealed interface ResultadoInterpretacion {
    data class Valida(val solicitud: SolicitudDeHerramienta) : ResultadoInterpretacion

    /** El modelo dice que la pregunta no cabe en la lista. */
    data object FueraDeLista : ResultadoInterpretacion

    data class Invalida(val motivo: MotivoLlamadaInvalida) : ResultadoInterpretacion
}

/**
 * Valida una [LlamadaPropuesta] y la convierte en una [SolicitudDeHerramienta], o la rechaza. Todo lo que no encaje
 * exactamente en la lista cerrada es inválido (se cuenta como llamada fallida, `docs/asistente-chat.md` §5); nada se
 * «corrige» ni se adivina. El importe real sale de la extracción local, nunca del modelo.
 */
class InterpreteDeLlamadaPropuesta {

    /**
     * @param extraccion la pregunta enmascarada de **esta** consulta; `null` si la pregunta no tenía importes.
     */
    fun interpretar(propuesta: LlamadaPropuesta, extraccion: ResultadoExtraccion.Enmascarada?): ResultadoInterpretacion {
        if (propuesta.herramienta.length > MAX_TEXTO || propuesta.parametros.size > MAX_PARAMETROS ||
            propuesta.parametros.any { (k, v) -> k.length > MAX_TEXTO || v.length > MAX_TEXTO }
        ) {
            return invalida(MotivoLlamadaInvalida.PARAMETROS_INVALIDOS)
        }
        return when (propuesta.herramienta) {
            FUERA_DE_LISTA -> if (propuesta.parametros.isEmpty()) {
                ResultadoInterpretacion.FueraDeLista
            } else {
                invalida(MotivoLlamadaInvalida.PARAMETROS_INVALIDOS)
            }

            RESOLVER_FECHA -> {
                val fecha = fecha(propuesta.parametros, permitidosExtra = emptySet())
                    ?: return invalida(MotivoLlamadaInvalida.PARAMETROS_INVALIDOS)
                ResultadoInterpretacion.Valida(SolicitudDeHerramienta.ResolverFecha(fecha))
            }

            SIMULAR_GASTO -> {
                val marcador = propuesta.parametros[P_IMPORTE]
                    ?: return invalida(MotivoLlamadaInvalida.PARAMETROS_INVALIDOS)
                val fecha = fecha(propuesta.parametros, permitidosExtra = setOf(P_IMPORTE))
                    ?: return invalida(MotivoLlamadaInvalida.PARAMETROS_INVALIDOS)
                if (!MARCADOR.matches(marcador)) return invalida(MotivoLlamadaInvalida.IMPORTE_NO_ES_MARCADOR)
                val importe = extraccion?.importeDe(marcador) ?: return invalida(MotivoLlamadaInvalida.MARCADOR_INEXISTENTE)
                ResultadoInterpretacion.Valida(SolicitudDeHerramienta.SimularGasto(importe, fecha))
            }

            VIABILIDAD_GASTO -> {
                val fecha = fecha(propuesta.parametros, permitidosExtra = setOf(P_IMPORTE))
                    ?: return invalida(MotivoLlamadaInvalida.PARAMETROS_INVALIDOS)
                // El costo es opcional; si viene, solo como marcador de ESTA pregunta.
                val marcador = propuesta.parametros[P_IMPORTE]
                    ?: return ResultadoInterpretacion.Valida(SolicitudDeHerramienta.ViabilidadDeGasto(null, fecha))
                if (!MARCADOR.matches(marcador)) return invalida(MotivoLlamadaInvalida.IMPORTE_NO_ES_MARCADOR)
                val importe = extraccion?.importeDe(marcador) ?: return invalida(MotivoLlamadaInvalida.MARCADOR_INEXISTENTE)
                ResultadoInterpretacion.Valida(SolicitudDeHerramienta.ViabilidadDeGasto(importe, fecha))
            }

            else -> invalida(MotivoLlamadaInvalida.HERRAMIENTA_DESCONOCIDA)
        }
    }

    private fun invalida(m: MotivoLlamadaInvalida) = ResultadoInterpretacion.Invalida(m)

    /**
     * Exactamente una de dos formas, sin parámetros de más: `meses`, o `anio` y `mes`. `null` si no encaja.
     * Los valores son solo dígitos; el rango (p. ej. más de 24 meses) lo decide después el resolutor.
     */
    private fun fecha(p: Map<String, String>, permitidosExtra: Set<String>): ExpresionDeFecha? {
        val claves = p.keys - permitidosExtra
        return when (claves) {
            setOf(P_MESES) -> ExpresionDeFecha.EnMeses(entero(p.getValue(P_MESES), 4) ?: return null)
            setOf(P_ANIO, P_MES) -> ExpresionDeFecha.MesCalendario(
                entero(p.getValue(P_ANIO), 4) ?: return null,
                entero(p.getValue(P_MES), 2) ?: return null,
            )
            else -> null
        }
    }

    /** Solo dígitos ASCII, sin signo, espacios ni separadores. */
    private fun entero(texto: String, maxDigitos: Int): Int? =
        if (texto.length in 1..maxDigitos && texto.all { it in '0'..'9' }) texto.toInt() else null

    companion object {
        const val RESOLVER_FECHA = "resolver_fecha"
        const val SIMULAR_GASTO = "simular_gasto"
        const val FUERA_DE_LISTA = "fuera_de_lista"

        /** Fecha obligatoria e importe opcional. Llega por el modo guiado y por la propuesta del proxy. */
        const val VIABILIDAD_GASTO = "viabilidad_gasto"
        const val P_IMPORTE = "importe"
        const val P_MESES = "meses"
        const val P_ANIO = "anio"
        const val P_MES = "mes"
        private const val MAX_TEXTO = 40
        private const val MAX_PARAMETROS = 6
        private val MARCADOR = Regex("""\{IMPORTE_\d{1,2}\}""")
    }
}
