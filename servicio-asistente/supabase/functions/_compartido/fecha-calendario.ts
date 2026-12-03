// Fechas de calendario («marzo de 2027»). El MODELO no las interpreta (en la prueba real fallaba 0 de 5 en «marzo de 2027»): su contrato es solo "meses".
// Si la pregunta trae un mes y un anio, el CODIGO los extrae y los entrega al telefono como "anio" y "mes" (forma que el telefono ya entiende): el telefono los
// resuelve con SU reloj y su zona de negocio, asi que el proxy NO necesita saber que dia es hoy y no hay desfase de zona horaria entre ambos.
// Pasada, mas alla del horizonte o mes imposible: las rechaza el resolutor del telefono con su mensaje. Aqui solo se decide lo que se puede decidir sin reloj:
// un mes sin anio, un anio sin mes, varias fechas o mes y anio separados dan "fuera_de_lista" (NO es un fallo de la persona).

import type { Propuesta } from './propuesta.ts'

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

const FUERA: Propuesta = { herramienta: 'fuera_de_lista', parametros: {} }

/**
 * Aplica la fecha de calendario de la pregunta a una propuesta ya validada. "fuera_de_lista" no se toca. Con un par mes-anio, el "meses" del modelo se
 * SUSTITUYE por "anio" y "mes" (el importe se conserva). No depende de ningun reloj.
 */
export function aplicarFechaCalendario(pregunta: string, propuesta: Propuesta): Propuesta {
  if (propuesta.herramienta === 'fuera_de_lista') return propuesta
  const f = extraerFechaCalendario(pregunta)
  if (f.tipo === 'NINGUNA') return propuesta
  if (f.tipo === 'AMBIGUA') return { ...FUERA, parametros: {} }
  const { meses: _descartado, ...resto } = propuesta.parametros
  return { herramienta: propuesta.herramienta, parametros: { ...resto, anio: String(f.anio), mes: String(f.mes) } }
}
