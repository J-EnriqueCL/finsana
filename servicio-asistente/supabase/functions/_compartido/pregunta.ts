// Validacion de la pregunta que llega al proxy. El proxy NO confia en el cliente: el telefono ya enmascara los importes con marcadores
// ({IMPORTE_1}...), y aqui se vuelve a comprobar que no se cuelan cifras de dinero (docs/asistente-chat.md §3 y §5).
//
// Reglas (deben ir de la mano con ExtractorDeImportes.kt del nucleo):
//  - texto de 1 a 500 caracteres (se cuentan caracteres, no unidades UTF-16);
//  - sin caracteres de control (salvo salto de linea y tabulador);
//  - las unicas llaves permitidas son las de un marcador {IMPORTE_n};
//  - nada que parezca un importe: ni `$`, ni cifras sueltas largas, ni `5k`, ni importes con palabras. Los numeros de fecha pasan (1 o 2 digitos, y anios
//    como 2027). Un numero de 3 digitos, o de 4 que no sea un anio 20xx, es un importe sin enmascarar y se rechaza.
//
// Limite conocido: un numero de 1 o 2 digitos no se distingue de una fecha; un anio 20xx escrito como importe pasaria.

export const LONGITUD_MAXIMA = 500

/** Mismo texto que la expresion del nucleo (Kotlin); una prueba de contrato los compara. */
export const PATRON_MARCADOR = String.raw`\{IMPORTE_\d{1,2}}`

export type MotivoPregunta = 'NO_ES_TEXTO' | 'VACIA' | 'DEMASIADO_LARGA' | 'CARACTERES_NO_PERMITIDOS' | 'LLAVES_NO_PERMITIDAS' | 'CONTIENE_IMPORTE'

export type ResultadoPregunta = { ok: true; pregunta: string } | { ok: false; motivo: MotivoPregunta }

const UNIDADES_DE_TIEMPO = new Set(['mes', 'meses', 'dia', 'dias', 'semana', 'semanas', 'ano', 'anos'])
const SIEMPRE_IMPORTE = new Set([
  'mil', 'millon', 'millones', 'cien', 'ciento', 'doscientos', 'doscientas', 'trescientos', 'trescientas', 'cuatrocientos', 'cuatrocientas',
  'quinientos', 'quinientas', 'seiscientos', 'seiscientas', 'setecientos', 'setecientas', 'ochocientos', 'ochocientas', 'novecientos', 'novecientas',
])
const NUMERO_EN_PALABRAS = new Set([
  'cero', 'dos', 'tres', 'cuatro', 'cinco', 'seis', 'siete', 'ocho', 'nueve', 'diez', 'once', 'doce', 'trece', 'catorce', 'quince', 'dieciseis',
  'diecisiete', 'dieciocho', 'diecinueve', 'veinte', 'veintiuno', 'veintidos', 'veintitres', 'veinticuatro', 'veinticinco', 'veintiseis',
  'veintisiete', 'veintiocho', 'veintinueve', 'treinta', 'cuarenta', 'cincuenta', 'sesenta', 'setenta', 'ochenta', 'noventa',
])

const plano = (t: string) => t.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '')

function parecenImporte(sinMarcadores: string): boolean {
  if (sinMarcadores.includes('$')) return true
  // Cualquier digito que no sea ASCII (p. ej. cifras de ancho completo) es un intento de esquivar las reglas.
  if (/\p{Nd}/u.test(sinMarcadores.replace(/[0-9]/g, ''))) return true
  for (const corrida of sinMarcadores.match(/[0-9]+/g) ?? []) {
    if (corrida.length <= 2) continue
    if (/^20[0-9]{2}$/.test(corrida)) continue // un anio
    return true
  }
  // `5k`, `5 k`, `5K` (la k pegada a una cifra o separada por espacios).
  if (/[0-9]\s*k(?![a-z])/i.test(sinMarcadores)) return true
  const palabras = plano(sinMarcadores).match(/[a-z]+/g) ?? []
  for (let i = 0; i < palabras.length; i++) {
    const p = palabras[i]
    if (SIEMPRE_IMPORTE.has(p)) return true
    if (NUMERO_EN_PALABRAS.has(p) && !UNIDADES_DE_TIEMPO.has(palabras[i + 1] ?? '')) return true
  }
  return false
}

export function validarPregunta(x: unknown): ResultadoPregunta {
  if (typeof x !== 'string') return { ok: false, motivo: 'NO_ES_TEXTO' }
  if (x.trim().length === 0) return { ok: false, motivo: 'VACIA' }
  if (Array.from(x).length > LONGITUD_MAXIMA) return { ok: false, motivo: 'DEMASIADO_LARGA' }
  if (/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/.test(x)) return { ok: false, motivo: 'CARACTERES_NO_PERMITIDOS' }
  const sinMarcadores = x.replace(new RegExp(PATRON_MARCADOR, 'g'), ' ')
  if (/[{}]/.test(sinMarcadores)) return { ok: false, motivo: 'LLAVES_NO_PERMITIDAS' }
  if (parecenImporte(sinMarcadores)) return { ok: false, motivo: 'CONTIENE_IMPORTE' }
  return { ok: true, pregunta: x }
}
