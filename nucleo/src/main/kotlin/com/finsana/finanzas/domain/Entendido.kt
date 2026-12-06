package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.time.YearMonth

/** Un mes que se ofrece con un botón cuando la pregunta no dice para cuándo es. */
data class OpcionDeMes(val etiqueta: String, val mes: YearMonth)

/**
 * Lo que el teléfono entendió de una pregunta, para mostrarlo («Entendí: …») y poder corregirlo. Lleva el importe real: no sale del teléfono.
 *
 * @property importe el importe usado; `null` si no hay (las líneas lo dicen: nunca se omite en silencio).
 * @property mes el mes usado, calculado en el teléfono; `null` si falta y hay que elegirlo.
 * @property lineas la frase «Entendí: …» y sus detalles, en orden.
 * @property despuesDe tras cuántas líneas de la respuesta va el bloque.
 * @property opcionesDeMes los meses que se ofrecen con botones; solo cuando falta el mes.
 */
data class Entendido(
    val opcion: OpcionDeMenu,
    val importe: BigDecimal?,
    val mes: YearMonth?,
    val lineas: List<String>,
    val despuesDe: Int,
    val opcionesDeMes: List<OpcionDeMes> = emptyList(),
)

/** La fecha que pide una solicitud, sea cual sea la herramienta. */
internal val SolicitudDeHerramienta.fecha: ExpresionDeFecha
    get() = when (this) {
        is SolicitudDeHerramienta.ResolverFecha -> expresion
        is SolicitudDeHerramienta.SimularGasto -> expresion
        is SolicitudDeHerramienta.ViabilidadDeGasto -> expresion
    }

internal fun SolicitudDeHerramienta.conFecha(nueva: ExpresionDeFecha): SolicitudDeHerramienta = when (this) {
    is SolicitudDeHerramienta.ResolverFecha -> copy(expresion = nueva)
    is SolicitudDeHerramienta.SimularGasto -> copy(expresion = nueva)
    is SolicitudDeHerramienta.ViabilidadDeGasto -> copy(expresion = nueva)
}

/** La respuesta y lo entendido. [entendido] es `null` si no hay nada coherente que mostrar (un mes que no existe). */
data class RespuestaEntendida(val respuesta: TextoDeRespuesta, val entendido: Entendido?)
