// La propuesta del modelo: {herramienta, parametros}. Es una entrada NO confiable. El proxy la normaliza a la forma exacta que espera el telefono
// (InterpreteDeLlamadaPropuesta.kt) y descarta todo lo demas. El telefono vuelve a validarla: esta es una defensa adicional, no la unica.

export const HERRAMIENTAS = ['resolver_fecha', 'simular_gasto', 'fuera_de_lista'] as const
export const PARAMETROS = ['importe', 'meses', 'anio', 'mes'] as const

/** Longitud maxima de un nombre o un valor (igual que MAX_TEXTO del interprete del nucleo). */
export const LONGITUD_MAXIMA_VALOR = 40

export interface Propuesta {
  herramienta: string
  parametros: Record<string, string>
}

const MARCADOR = /^\{IMPORTE_\d{1,2}}$/
const FORMATO: Record<string, RegExp> = {
  importe: MARCADOR,
  meses: /^[0-9]{1,4}$/,
  anio: /^[0-9]{4}$/,
  mes: /^[0-9]{1,2}$/,
}
const CLAVES_POR_HERRAMIENTA: Record<string, readonly string[]> = {
  resolver_fecha: ['meses', 'anio', 'mes'],
  simular_gasto: ['importe', 'meses', 'anio', 'mes'],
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
  return { herramienta, parametros }
}
