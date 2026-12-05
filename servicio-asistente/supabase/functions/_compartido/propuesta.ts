// La propuesta del modelo: {herramienta, parametros}. Es una entrada NO confiable. El proxy la normaliza a la forma exacta que espera el telefono
// (InterpreteDeLlamadaPropuesta.kt) y descarta todo lo demas. El telefono vuelve a validarla: esta es una defensa adicional, no la unica.

export const HERRAMIENTAS = ['resolver_fecha', 'simular_gasto', 'viabilidad_gasto', 'fuera_de_lista'] as const
export const PARAMETROS = ['importe', 'meses'] as const

/** Longitud maxima de un nombre o un valor (igual que MAX_TEXTO del interprete del nucleo). */
export const LONGITUD_MAXIMA_VALOR = 40

export interface Propuesta {
  herramienta: string
  parametros: Record<string, string>
}

const MARCADOR = /^\{IMPORTE_\d{1,2}}$/
const FORMATO: Record<string, RegExp> = {
  importe: MARCADOR,
  // Hasta 3 digitos: un valor de 4 digitos en «meses» (p. ej. 2027) es un anio mal colocado, no una cantidad de meses.
  meses: /^[0-9]{1,3}$/,
}
const CLAVES_POR_HERRAMIENTA: Record<string, readonly string[]> = {
  resolver_fecha: ['meses'],
  simular_gasto: ['importe', 'meses'],
  viabilidad_gasto: ['importe', 'meses'], // el importe es opcional: sin costo, el telefono informa lo disponible y lo pide
  fuera_de_lista: [],
}

const esObjetoPlano = (x: unknown): x is Record<string, unknown> => typeof x === 'object' && x !== null && !Array.isArray(x)

/** La propuesta normalizada, o `null` si no encaja EXACTAMENTE. Nada se corrige ni se adivina. */
export function normalizarPropuesta(x: unknown): Propuesta | null {
  if (!esObjetoPlano(x)) return null
  const claves = Object.keys(x).sort()
  if (claves.length !== 2 || claves[0] !== 'herramienta' || claves[1] !== 'parametros') return null
  const herramienta = x.herramienta
  if (typeof herramienta !== 'string' || !(HERRAMIENTAS as readonly string[]).includes(herramienta)) return null
  const entrada = x.parametros
  if (!esObjetoPlano(entrada)) return null
  const permitidas = CLAVES_POR_HERRAMIENTA[herramienta]
  const parametros: Record<string, string> = {}
  for (const clave of Object.keys(entrada)) {
    const valor = entrada[clave]
    if (!permitidas.includes(clave)) return null
    if (typeof valor !== 'string' || valor.length > LONGITUD_MAXIMA_VALOR || !FORMATO[clave].test(valor)) return null
    parametros[clave] = valor
  }
  if (herramienta !== 'fuera_de_lista') {
    // La fecha es SIEMPRE «meses» (las fechas de calendario las calcula fecha-calendario.ts, no el modelo).
    if (!('meses' in parametros)) return null
    if (herramienta === 'simular_gasto' && !('importe' in parametros)) return null
  }
  return { herramienta, parametros }
}
