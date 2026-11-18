import type { NivelExplicacion, Recomendacion } from '../api/tipos'

/**
 * B4b de la personalización (docs/personalizacion.md, §11 «Alertas: tres zonas»): cómo se AGRUPAN las recomendaciones de un análisis según el estilo de
 * orientación. Solo presentación: no cambia qué recomendaciones hay, su contenido ni su prioridad, y ninguna se quita (todas quedan a un toque).
 *
 * Reglas:
 * - Las ALERTAS salen siempre completas y abiertas, en cualquier estilo, y nunca se pliegan ni se reducen a un contador.
 * - «Destacar una acción» marca como «Empieza por aquí» la primera ACCIÓN (por prioridad), solo si hay al menos una.
 * - El resto (las demás acciones y las informativas) puede plegarse bajo «Otras recomendaciones (n)».
 *   · «Destacar una acción»: el resto va plegado (la acción destacada ya está a la vista); con solo informativas, abierto.
 *   · «Destacar solo lo importante»: el resto se pliega SOLO cuando hay alertas (la intención es reducir el ruido cuando las hay). Sin alertas, las acciones
 *     y las informativas se muestran abiertas: nunca queda toda la orientación oculta tras un pliegue.
 * - Sin ninguna recomendación: «Este análisis no generó recomendaciones.» (caso defensivo), en los tres estilos.
 * - «Varias opciones» —y la ausencia de estilo (sin capacidad o sin perfil)— es la lista de siempre, sin agrupar, cuando hay recomendaciones.
 * Cada recomendación conserva su número de prioridad original en cualquier agrupación.
 */

export interface Presentacion {
  /** `LISTA`: la lista de siempre, ordenada por prioridad. `ZONAS`: alertas, acción destacada y resto. */
  modo: 'LISTA' | 'ZONAS'
  /** Todas las recomendaciones por prioridad (la lista de siempre cuando `modo` es `LISTA`). */
  todas: Recomendacion[]
  alertas: Recomendacion[]
  destacada: Recomendacion | null
  resto: Recomendacion[]
  /** El resto va tras «Otras recomendaciones (n)». Nunca es el único contenido de la pantalla. */
  restoPlegado: boolean
  /** No hay ninguna recomendación. */
  vacio: boolean
}

const porPrioridad = (a: Recomendacion, b: Recomendacion) => a.prioridad - b.prioridad

/** `estilo` es `null` sin capacidad o sin perfil configurado: entonces es la presentación de siempre. */
export function presentarRecomendaciones(recomendaciones: readonly Recomendacion[], estilo: NivelExplicacion | null): Presentacion {
  const todas = [...recomendaciones].sort(porPrioridad)
  if (estilo === null || estilo === 'VARIAS_OPCIONES') {
    return { modo: 'LISTA', todas, alertas: [], destacada: null, resto: [], restoPlegado: false, vacio: todas.length === 0 }
  }
  const alertas = todas.filter((r) => r.tipo === 'ALERTA')
  const acciones = todas.filter((r) => r.tipo === 'ACCION')
  const informativas = todas.filter((r) => r.tipo === 'INFORMATIVA')
  const destacada = estilo === 'UNA_ACCION' && acciones.length > 0 ? acciones[0] : null
  const resto = [...acciones.filter((r) => r !== destacada), ...informativas].sort(porPrioridad)
  // «Destacar solo lo importante» pliega el resto solo cuando hay alertas; «Destacar una acción», salvo que solo haya informativas (serían todo el contenido).
  const soloInformativas = alertas.length === 0 && acciones.length === 0 && informativas.length > 0
  const restoPlegado = estilo === 'SOLO_ALERTAS' ? alertas.length > 0 : !soloInformativas
  return { modo: 'ZONAS', todas, alertas, destacada, resto, restoPlegado, vacio: todas.length === 0 }
}
