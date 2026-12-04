import { put } from './http'

/**
 * Capacidades del entorno que la app Android (variante `prueba`) declara al inicio de cada documento:
 * `window.finsanaCapacidades = { personalizacion: true, personalizacionPospuesta: <booleano> }` (docs/personalizacion.md, §8).
 *
 * Reglas del lector:
 * - sin objeto (app personal, web, navegador o un WebView sin soporte) no hay capacidad y rige el comportamiento por defecto;
 * - solo cuenta `=== true`: cualquier otro valor (texto, número, ausente) es falso, y una `personalizacionPospuesta` sin `personalizacion` no se
 *   toma en cuenta;
 * - lee el valor cada vez que se llama (no lo guarda): el entorno lo declara al crear cada documento.
 */
export interface Capacidades {
  personalizacion: boolean
  personalizacionPospuesta: boolean
}

declare global {
  interface Window {
    finsanaCapacidades?: unknown
  }
}

const SIN_CAPACIDADES: Readonly<Capacidades> = Object.freeze({ personalizacion: false, personalizacionPospuesta: false })

export function leerCapacidades(): Readonly<Capacidades> {
  if (typeof window === 'undefined') return SIN_CAPACIDADES
  let c: unknown
  try {
    c = window.finsanaCapacidades
  } catch {
    return SIN_CAPACIDADES
  }
  if (typeof c !== 'object' || c === null) return SIN_CAPACIDADES
  const o = c as Record<string, unknown>
  if (o.personalizacion !== true) return SIN_CAPACIDADES
  return Object.freeze({ personalizacion: true, personalizacionPospuesta: o.personalizacionPospuesta === true })
}

/**
 * «Configurar después»: `PUT /personalizacion/pospuesto`, SIN cuerpo y sin parámetros (el lado nativo rechaza cualquiera, de modo que esta llamada no
 * puede indicar una cuenta ni una generación). Solo tiene sentido con la capacidad; fuera de ella la ruta no existe.
 */
export const posponerPersonalizacion = () => put<void>('/personalizacion/pospuesto')

/**
 * Capacidades de la variante comercial (alcance B), con las mismas reglas del lector: solo cuenta `=== true`, y siempre dentro del objeto que declara
 * `personalizacion: true`. `exportacion` = exportación legible, cifrado opcional y recordatorios; `derechos` = estado del derecho (`GET /derecho`);
 * `asistente` = el chat financiero de la variante `prueba` (Etapa 4; además solo existe en la construcción de prueba, ver `util/chatActivo.ts`);
 * `sugerencia` = sugerencia de categoría al registrar un movimiento (alcance D, solo `prueba`);
 * `disenoNuevo` = rediseño visual: la cabecera es nativa (con «Cuenta») y la interfaz usa el Inicio y la navegación nuevos (solo `prueba`).
 */
export type CapacidadDeCuenta = 'exportacion' | 'derechos' | 'asistente' | 'sugerencia' | 'disenoNuevo'

export function tieneCapacidad(nombre: CapacidadDeCuenta): boolean {
  if (typeof window === 'undefined') return false
  try {
    const c = window.finsanaCapacidades
    if (typeof c !== 'object' || c === null) return false
    const o = c as Record<string, unknown>
    return o.personalizacion === true && o[nombre] === true
  } catch {
    return false
  }
}
