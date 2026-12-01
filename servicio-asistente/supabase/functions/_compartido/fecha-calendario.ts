// Fechas de calendario («marzo de 2027»). El MODELO ya no las interpreta (en la prueba real fallaba 0 de 5 en «marzo de 2027»): el contrato con el modelo y con el
// telefono es solo `meses`. Si la pregunta trae un mes y un anio, el proxy calcula la diferencia con SU reloj (zona de negocio) y sustituye `meses`.
// Nada se adivina: un mes sin anio, un anio sin mes, varias fechas, una fecha pasada o demasiado lejana dan `fuera_de_lista` (NO es un fallo de la persona).

import { diaDeNegocio } from './dia.ts'
import type { Propuesta } from './propuesta.ts'

/** Igual que el formato de `meses` en propuesta.ts (hasta 3 digitos). */
export const MAXIMO_DE_MESES = 999

const NOMBRES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre']
const MES_DE: Record<string, number> = { ...Object.fromEntries(NOMBRES.map((n, i) => [n, i + 1])), setiembre: 9 }
const ALTERNATIVA = Object.keys(MES_DE).join('|')
const RE_MES = new RegExp(String.raw`\b(${ALTERNATIVA})\b`, 'g')
const RE_ANIO = /\b20[0-9]{2}\b/g
const RE_PAR = new RegExp(String.raw`\b(${ALTERNATIVA})\s+(?:de\s+|del\s+)?(20[0-9]{2})\b`, 'g')

export type FechaEnPregunta =
  | { tipo: 'NINGUNA' }
  | { tipo: 'MES_ANIO'; anio: number; mes: number }
  | { tipo: 'AMBIGUA' }

const normalizar = (t: string) => t.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()

/** Busca un mes y un anio en la pregunta (ya enmascarada). Exactamente UN par «mes [de] anio» y nada mas; cualquier otra mencion es ambigua. */
export function extraerFechaCalendario(pregunta: string): FechaEnPregunta {
  const t = normalizar(pregunta)
  const meses = t.match(RE_MES) ?? []
  const anios = t.match(RE_ANIO) ?? []
  if (meses.length === 0 && anios.length === 0) return { tipo: 'NINGUNA' }
  const pares = [...t.matchAll(RE_PAR)]
  if (meses.length !== 1 || anios.length !== 1 || pares.length !== 1) return { tipo: 'AMBIGUA' }
  return { tipo: 'MES_ANIO', mes: MES_DE[pares[0][1]], anio: Number(pares[0][2]) }
}

/** Meses (puede ser negativo) del mes de `hoy` al mes pedido. Solo cuenta meses de calendario, no dias: el bisiesto no cambia nada. */
export const mesesHasta = (hoy: { anio: number; mes: number }, anio: number, mes: number): number => (anio - hoy.anio) * 12 + (mes - hoy.mes)

/** Anio y mes de calendario de `ahora` en la zona de negocio. */
export function mesDeNegocio(ahora: Date): { anio: number; mes: number } {
  const [a, m] = diaDeNegocio(ahora).split('-')
  return { anio: Number(a), mes: Number(m) }
}

const FUERA: Propuesta = { herramienta: 'fuera_de_lista', parametros: {} }

/** Aplica la fecha de calendario de la pregunta a una propuesta ya validada. `fuera_de_lista` no se toca. */
export function aplicarFechaCalendario(pregunta: string, propuesta: Propuesta, hoy: { anio: number; mes: number }): Propuesta {
  if (propuesta.herramienta === 'fuera_de_lista') return propuesta
  const f = extraerFechaCalendario(pregunta)
  if (f.tipo === 'NINGUNA') return propuesta
  if (f.tipo === 'AMBIGUA') return { ...FUERA, parametros: {} }
  const n = mesesHasta(hoy, f.anio, f.mes)
  if (n < 0 || n > MAXIMO_DE_MESES) return { ...FUERA, parametros: {} }
  return { herramienta: propuesta.herramienta, parametros: { ...propuesta.parametros, meses: String(n) } }
}
