import { ApiError } from '../api/http'
import type { AvisoChat, EntendidoChat, FechaGuiada, OpcionGuiada, ResultadoChat, SolicitudGuiada } from '../api/chat'

/**
 * Lógica pura del MODO GUIADO del chat (Etapa 4, bloque 4.5b): el formulario, sus validaciones y qué respuestas remiten a él. Sin React ni red.
 *
 * PRIVACIDAD: ningún mensaje de error de este módulo contiene lo que la persona escribió (son textos fijos) y nada se escribe en la consola. El importe viaja
 * solo como cadena decimal hacia el teléfono; el modo guiado no usa red y nada se guarda en el navegador.
 */

// ---- las MISMAS reglas que valida el teléfono (`GuiadoDelAsistente.kt`; una prueba lee el Kotlin y las compara) ---------------------------------------------

/** Un importe: cadena decimal plana, hasta 12 enteros y 2 decimales, sin signo. Además debe ser mayor que cero. */
export const FORMA_DE_IMPORTE = /^[0-9]{1,12}(\.[0-9]{1,2})?$/
export const MAXIMO_DE_MESES = 9999
export const MAXIMO_DE_ANIO = 9999
export const MINIMO_DE_MESES = 0
export const MINIMO_DE_ANIO = 1
export const MES_MINIMO = 1
export const MES_MAXIMO = 12

/** El nombre del modo en pantalla: es el que usan los textos de las respuestas («usa el modo guiado»). */
export const ETIQUETA_MODO_GUIADO = 'Modo guiado'

export const MESES_DEL_ANIO = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre'] as const

// ---- textos (PROVISIONALES; fijos: no repiten lo que la persona escribió) -----------------------------------------------------------------------------------------

export const TEXTOS_GUIADO = {
  intro: 'Elige qué quieres hacer y llena los datos. Funciona sin conexión: no se envía nada fuera de tu teléfono y no cuenta contra tu límite de consultas.',
  importeVacio: 'Escribe el importe.',
  importeFormato: 'Escribe el importe solo con cifras y punto decimal, hasta 12 cifras enteras y 2 decimales, por ejemplo 5000 o 5000.50.',
  importeCero: 'El importe debe ser mayor que cero.',
  mesesInvalido: `Escribe cuántos meses faltan, un número entero de ${MINIMO_DE_MESES} a ${MAXIMO_DE_MESES}.`,
  anioInvalido: `Escribe el año con cifras, de ${MINIMO_DE_ANIO} a ${MAXIMO_DE_ANIO}.`,
  mesInvalido: 'Elige un mes.',
  error: 'No se pudo completar la consulta. Revisa los datos e intenta de nuevo.',
  errorDeMenu: 'No se pudo cargar el menú del modo guiado.',
  costoOpcional: 'Costo (opcional)',
  costoAyuda: 'Si aún no lo sabes, déjalo vacío: verás cuánto hay disponible y podrás indicarlo después.',
  indicarCosto: 'Indicar el costo',
  corregir: 'Corregir',
  otroMes: 'Otro mes…',
} as const

// ---- validación -------------------------------------------------------------------------------------------------------------------------------------------------------

export type MotivoImporte = 'VACIO' | 'FORMATO' | 'CERO'
export type ValidacionImporte = { ok: true; importe: string } | { ok: false; motivo: MotivoImporte }

/** Valida lo escrito como el teléfono (sin espacios en los extremos). Devuelve la cadena decimal que se enviará. */
export function validarImporte(texto: string): ValidacionImporte {
  const t = texto.trim()
  if (t.length === 0) return { ok: false, motivo: 'VACIO' }
  if (!FORMA_DE_IMPORTE.test(t)) return { ok: false, motivo: 'FORMATO' }
  if (!/[1-9]/.test(t)) return { ok: false, motivo: 'CERO' } // solo dígitos y un punto: hay algún dígito distinto de cero si y solo si es mayor que cero
  return { ok: true, importe: t }
}

export const textoDeImporte = (motivo: MotivoImporte): string =>
  motivo === 'VACIO' ? TEXTOS_GUIADO.importeVacio : motivo === 'FORMATO' ? TEXTOS_GUIADO.importeFormato : TEXTOS_GUIADO.importeCero

/** Un entero escrito solo con dígitos dentro de `[minimo, maximo]`, o `null`. */
export function entero(texto: string, minimo: number, maximo: number): number | null {
  const t = texto.trim()
  if (!/^[0-9]{1,5}$/.test(t)) return null
  const n = Number(t)
  return n >= minimo && n <= maximo ? n : null
}

export type ModoDeFecha = 'MESES' | 'CALENDARIO'

export interface EntradaGuiada {
  opcion: OpcionGuiada
  importe: string
  modoFecha: ModoDeFecha
  meses: string
  anio: string
  mes: string
}

export const ENTRADA_INICIAL: EntradaGuiada = { opcion: 'SIMULAR_GASTO', importe: '', modoFecha: 'MESES', meses: '', anio: '', mes: '' }

export interface ErroresGuiado {
  importe?: string
  fecha?: string
}

export type ValidacionGuiada = { ok: true; solicitud: SolicitudGuiada } | { ok: false; errores: ErroresGuiado }

/** Valida el formulario completo y arma la solicitud exacta que espera el teléfono. Si algo no vale, devuelve textos fijos por campo y no hay solicitud. */
export function validarEntradaGuiada(e: EntradaGuiada): ValidacionGuiada {
  const errores: ErroresGuiado = {}

  let importe = ''
  // Al ver si cabe un gasto, el costo puede quedar vacío; si se escribe, se valida igual.
  if (e.opcion === 'SIMULAR_GASTO' || (e.opcion === 'VIABILIDAD_GASTO' && e.importe.trim() !== '')) {
    const v = validarImporte(e.importe)
    if (v.ok) importe = v.importe
    else errores.importe = textoDeImporte(v.motivo)
  }

  let fecha: FechaGuiada | null = null
  if (e.modoFecha === 'MESES') {
    const meses = entero(e.meses, MINIMO_DE_MESES, MAXIMO_DE_MESES)
    if (meses === null) errores.fecha = TEXTOS_GUIADO.mesesInvalido
    else fecha = { meses }
  } else {
    const anio = entero(e.anio, MINIMO_DE_ANIO, MAXIMO_DE_ANIO)
    const mes = entero(e.mes, MES_MINIMO, MES_MAXIMO)
    if (anio === null) errores.fecha = TEXTOS_GUIADO.anioInvalido
    else if (mes === null) errores.fecha = TEXTOS_GUIADO.mesInvalido
    else fecha = { anio, mes }
  }

  if (errores.importe !== undefined || errores.fecha !== undefined || fecha === null) return { ok: false, errores }
  if (e.opcion === 'SIMULAR_GASTO') return { ok: true, solicitud: { opcion: 'SIMULAR_GASTO', importe, fecha } }
  if (e.opcion === 'RESOLVER_FECHA') return { ok: true, solicitud: { opcion: 'RESOLVER_FECHA', fecha } }
  return { ok: true, solicitud: importe === '' ? { opcion: 'VIABILIDAD_GASTO', fecha } : { opcion: 'VIABILIDAD_GASTO', importe, fecha } }
}

// ---- cómo se muestra la pregunta en la conversación (solo en pantalla, en memoria) -----------------------------------------------------------------------------

function textoDeFecha(f: FechaGuiada): string {
  if ('meses' in f) return f.meses === 0 ? 'este mes' : f.meses === 1 ? 'dentro de 1 mes' : `dentro de ${f.meses} meses`
  return `en ${MESES_DEL_ANIO[f.mes - 1]} de ${f.anio}`
}

export function descripcionDeSolicitud(s: SolicitudGuiada): string {
  if (s.opcion === 'SIMULAR_GASTO') return `Simular un gasto de ${s.importe} ${textoDeFecha(s.fecha)}`
  if (s.opcion === 'RESOLVER_FECHA') return `Resolver una fecha: ${textoDeFecha(s.fecha)}`
  return s.importe === undefined ? `¿Cuánto hay disponible ${textoDeFecha(s.fecha)}?` : `¿Cabe un gasto de ${s.importe} ${textoDeFecha(s.fecha)}?`
}

// ---- seguir desde una respuesta -----------------------------------------------------------------------------------------------------------------------

/** El formulario listo para indicar el costo: el mismo mes ya resuelto (de calendario, no «dentro de N meses»). Solo en memoria. */
export const entradaParaElCosto = (m: { anio: number; mes: number }): Partial<EntradaGuiada> => ({
  opcion: 'VIABILIDAD_GASTO', importe: '', modoFecha: 'CALENDARIO', anio: String(m.anio), mes: String(m.mes),
})

/** «Corregir»: el formulario con lo entendido. El mes va de calendario, para que no cambie si pasa el mes. Nada se calcula hasta «Consultar». */
export const entradaParaCorregir = (e: EntendidoChat): Partial<EntradaGuiada> => ({
  opcion: e.opcion, importe: e.importe ?? '', modoFecha: 'CALENDARIO', anio: String(e.anio ?? ''), mes: String(e.mes ?? ''),
})

/** «Otro mes…»: la herramienta y el importe puestos, y el mes por elegir. */
export const entradaParaOtroMes = (e: EntendidoChat): Partial<EntradaGuiada> => ({
  opcion: e.opcion, importe: e.importe ?? '', modoFecha: 'CALENDARIO', anio: '', mes: '',
})

/** Un botón de mes: se calcula en el teléfono por el modo guiado, sin gastar otra consulta. */
export function solicitudDeMesElegido(e: EntendidoChat, m: { anio: number; mes: number }): SolicitudGuiada {
  const comun = { fecha: { anio: m.anio, mes: m.mes }, mesElegido: true as const }
  if (e.opcion === 'RESOLVER_FECHA') return { opcion: 'RESOLVER_FECHA', ...comun }
  if (e.opcion === 'SIMULAR_GASTO') return { opcion: 'SIMULAR_GASTO', importe: e.importe ?? '', ...comun }
  return e.importe === undefined ? { opcion: 'VIABILIDAD_GASTO', ...comun } : { opcion: 'VIABILIDAD_GASTO', importe: e.importe, ...comun }
}

/** Aplica una sugerencia al formulario. «Otro importe» (solo vacía el importe) no saca de «¿Cabe un gasto?». */
export function conSugerencia(entrada: EntradaGuiada, parte: Partial<EntradaGuiada>): EntradaGuiada {
  const soloOtroImporte = parte.opcion === 'SIMULAR_GASTO' && parte.importe === '' && parte.modoFecha === undefined
  const nueva = { ...entrada, ...parte }
  return soloOtroImporte && entrada.opcion === 'VIABILIDAD_GASTO' ? { ...nueva, opcion: 'VIABILIDAD_GASTO' } : nueva
}

// ---- qué respuestas remiten al modo guiado ---------------------------------------------------------------------------------------------------------------------

/**
 * Los avisos cuyo texto dice «usa el modo guiado» (sesión vencida, sin conexión, servicio no disponible, cuota de consultas, cuota de fallos y respuesta
 * inválida del modelo). Para cada uno la pantalla ofrece un botón que lleva al modo guiado. La pregunta sin fecha tiene sus propios botones de mes. Una
 * prueba lee los textos de Kotlin y comprueba que son exactamente los que lo mencionan.
 */
const REMITEN_AL_MODO_GUIADO: ReadonlySet<AvisoChat> = new Set<AvisoChat>([
  'SESION', 'SIN_RED', 'SERVICIO_NO_DISPONIBLE', 'CUOTA_CONSULTAS', 'CUOTA_FALLOS', 'RESPUESTA_INVALIDA',
])

export const ofreceModoGuiado = (aviso: AvisoChat | null): boolean => aviso !== null && REMITEN_AL_MODO_GUIADO.has(aviso)

// ---- una consulta guiada de punta a punta --------------------------------------------------------------------------------------------------------------------------

export type ResultadoGuiado =
  | { tipo: 'RESPUESTA'; resultado: ResultadoChat; descripcion: string }
  | { tipo: 'INVALIDO'; errores: ErroresGuiado }
  | { tipo: 'ERROR'; codigo: string; descripcion: string }

/**
 * Valida y consulta al teléfono (`consulta` se inyecta). No lanza. En un error solo se devuelve el CÓDIGO que dio el teléfono (o `DESCONOCIDO`), nunca un mensaje
 * que pudiera repetir lo escrito.
 */
export async function consultarGuiado(e: EntradaGuiada, consulta: (s: SolicitudGuiada) => Promise<ResultadoChat>): Promise<ResultadoGuiado> {
  const v = validarEntradaGuiada(e)
  if (!v.ok) return { tipo: 'INVALIDO', errores: v.errores }
  const descripcion = descripcionDeSolicitud(v.solicitud)
  try {
    return { tipo: 'RESPUESTA', resultado: await consulta(v.solicitud), descripcion }
  } catch (err) {
    return { tipo: 'ERROR', codigo: err instanceof ApiError ? err.codigo : 'DESCONOCIDO', descripcion }
  }
}
