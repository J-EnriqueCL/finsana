import { ApiError } from '../api/http'
import { esResultado } from '../api/chat'
import type { AvisoChat, EstadoTarea, InicioChat, ResultadoChat } from '../api/chat'

/**
 * Lógica pura del chat financiero (Etapa 4, `docs/asistente-chat-etapa4.md`): validación del mensaje, espera de la tarea con tope y el estado de la
 * conversación. Sin React ni red: lo que toca la red se inyecta. Todo vive en memoria: ni el texto ni las respuestas se guardan en el navegador.
 */

/** Igual que `ParametrosAsistente.LONGITUD_MAXIMA_MENSAJE` del núcleo (una prueba lee el Kotlin y los compara). Se cuenta en caracteres Unicode. */
export const LIMITE_MENSAJE = 500

/** Cada cuánto se pregunta por la tarea. */
export const INTERVALO_MS = 500

/**
 * Cuánto se espera una respuesta: más que el peor caso medido leyendo el transporte (~25 s por llamada, ~50 s con renovación de sesión). Pasado el tope la
 * pantalla deja de esperar, pero la consulta puede seguir en el teléfono (otra consulta recibirá «ocupado» hasta que termine).
 */
export const TOPE_ESPERA_MS = 60_000

/** El código del `409` del teléfono cuando ya hay una consulta en la red. */
export const CODIGO_OCUPADO = 'ASISTENTE_OCUPADO'

/** Cuántos mensajes se conservan en pantalla (en memoria). */
export const MAXIMO_DE_MENSAJES = 50

// ---- textos (PROVISIONALES: decisión del usuario, se usan así para la prueba; educativos y generales, nunca asesoría) --------------------------------

export const TEXTOS = {
  titulo: 'Asistente',
  intro:
    'Pregunta si un gasto o un plan cabría en un mes, qué pasa si gastas un importe, o qué mes será dentro de unos meses. Es educativo y general: no es asesoría financiera personalizada. Para indicar dinero, escribe «pesos» o $ (por ejemplo, «2027 pesos» o «$2027»); sin eso, un número como 2027 puede leerse como año.',
  privacidad: 'Tus importes no salen de tu teléfono: el servicio solo recibe tu pregunta con marcadores en lugar de cifras.',
  vacio: 'Escribe tu pregunta.',
  largo: `El mensaje supera ${LIMITE_MENSAJE} caracteres.`,
  ocupado: 'Ya hay una consulta en curso. Espera a que termine para hacer otra.',
  agotado: 'El servicio está tardando más de lo normal. La consulta puede seguir en curso; intenta de nuevo en un momento.',
  caduco: 'La consulta ya no está disponible. Vuelve a enviarla.',
  error: 'No se pudo completar la consulta. Intenta de nuevo.',
  consultando: 'Consultando…',
} as const

// ---- validación -------------------------------------------------------------------------------------------------------------------------------------

export type ValidacionTexto = { ok: true; texto: string } | { ok: false; motivo: 'VACIO' | 'LARGO' }

/** El teléfono y el servicio vuelven a validar: esto solo evita enviar lo que se sabe que se rechazará. El texto se envía sin los espacios de los extremos. */
export function validarTexto(texto: string): ValidacionTexto {
  const limpio = texto.trim()
  if (limpio.length === 0) return { ok: false, motivo: 'VACIO' }
  if (Array.from(limpio).length > LIMITE_MENSAJE) return { ok: false, motivo: 'LARGO' }
  return { ok: true, texto: limpio }
}

export const textoDeValidacion = (motivo: 'VACIO' | 'LARGO'): string => (motivo === 'VACIO' ? TEXTOS.vacio : TEXTOS.largo)

// ---- una consulta, de punta a punta ---------------------------------------------------------------------------------------------------------------

export type ResultadoConsulta =
  | { tipo: 'RESPUESTA'; resultado: ResultadoChat }
  | { tipo: 'TEXTO_INVALIDO'; motivo: 'VACIO' | 'LARGO' }
  | { tipo: 'OCUPADO' }
  | { tipo: 'AGOTADO' }
  | { tipo: 'CADUCO' }
  | { tipo: 'ERROR'; codigo: string }
  | { tipo: 'CANCELADO' }

export interface Dependencias {
  iniciar: (texto: string) => Promise<InicioChat>
  consultar: (tarea: string) => Promise<EstadoTarea>
  ahora: () => number
  dormir: (ms: number) => Promise<void>
  /** `true` si la pantalla ya no está (se dejó de esperar). */
  cancelado: () => boolean
  topeMs?: number
  intervaloMs?: number
}

const codigoDe = (e: unknown): string => (e instanceof ApiError ? e.codigo : 'DESCONOCIDO')

/**
 * Valida, inicia la consulta y, si salió a la red, espera a que termine (con tope). Un mensaje rechazado en el teléfono llega ya resuelto y no se espera nada.
 * No lanza: todo se devuelve como un [ResultadoConsulta].
 */
export async function consultarChat(texto: string, d: Dependencias): Promise<ResultadoConsulta> {
  const v = validarTexto(texto)
  if (!v.ok) return { tipo: 'TEXTO_INVALIDO', motivo: v.motivo }

  let inicio: InicioChat
  try {
    inicio = await d.iniciar(v.texto)
  } catch (e) {
    if (e instanceof ApiError && e.estado === 409 && e.codigo === CODIGO_OCUPADO) return { tipo: 'OCUPADO' }
    return { tipo: 'ERROR', codigo: codigoDe(e) }
  }
  if (d.cancelado()) return { tipo: 'CANCELADO' }
  if (esResultado(inicio)) return { tipo: 'RESPUESTA', resultado: inicio }

  const tope = d.topeMs ?? TOPE_ESPERA_MS
  const intervalo = d.intervaloMs ?? INTERVALO_MS
  const empezo = d.ahora()
  for (;;) {
    if (d.cancelado()) return { tipo: 'CANCELADO' }
    let estado: EstadoTarea
    try {
      estado = await d.consultar(inicio.tarea)
    } catch (e) {
      if (e instanceof ApiError && e.estado === 404) return { tipo: 'CADUCO' }
      return { tipo: 'ERROR', codigo: codigoDe(e) }
    }
    if (esResultado(estado)) return { tipo: 'RESPUESTA', resultado: estado }
    if (d.ahora() - empezo >= tope) return { tipo: 'AGOTADO' }
    await d.dormir(intervalo)
  }
}

// ---- avisos ---------------------------------------------------------------------------------------------------------------------------------------------

/** El tono visual de una respuesta con aviso (`null` = respuesta normal). */
export function tonoDeAviso(aviso: AvisoChat | null): 'normal' | 'info' | 'alerta' {
  if (aviso === null || aviso === 'FUERA_DE_LISTA') return 'normal'
  return aviso === 'MENSAJE_RECHAZADO' || aviso === 'FALTA_FECHA' ? 'info' : 'alerta'
}

/** Texto para los resultados que no son una respuesta del asistente (`null` si no hay nada que decir). */
export function textoDeResultado(r: ResultadoConsulta): string | null {
  switch (r.tipo) {
    case 'OCUPADO':
      return TEXTOS.ocupado
    case 'AGOTADO':
      return TEXTOS.agotado
    case 'CADUCO':
      return TEXTOS.caduco
    case 'ERROR':
      return TEXTOS.error
    case 'TEXTO_INVALIDO':
      return textoDeValidacion(r.motivo)
    default:
      return null
  }
}

// ---- la conversación (en memoria) ------------------------------------------------------------------------------------------------------------------------

export type MensajeChat =
  | { id: number; autor: 'PERSONA'; texto: string }
  | { id: number; autor: 'ASISTENTE'; resultado: ResultadoChat }
  | { id: number; autor: 'AVISO'; texto: string }

/**
 * La conversación después de una consulta ya resuelta: la pregunta de la persona y la respuesta (o un aviso). Un texto inválido o una consulta cancelada
 * no agregan nada. Conserva solo los últimos [MAXIMO_DE_MENSAJES].
 */
export function conRespuesta(previos: readonly MensajeChat[], pregunta: string, r: ResultadoConsulta, siguienteId: number): MensajeChat[] {
  if (r.tipo === 'TEXTO_INVALIDO' || r.tipo === 'CANCELADO') return [...previos]
  const nuevos: MensajeChat[] = [{ id: siguienteId, autor: 'PERSONA', texto: pregunta.trim() }]
  if (r.tipo === 'RESPUESTA') {
    nuevos.push({ id: siguienteId + 1, autor: 'ASISTENTE', resultado: r.resultado })
  } else {
    nuevos.push({ id: siguienteId + 1, autor: 'AVISO', texto: textoDeResultado(r) ?? TEXTOS.error })
  }
  return [...previos, ...nuevos].slice(-MAXIMO_DE_MENSAJES)
}

/** Cuántas consultas quedan hoy según la última respuesta que lo informó, o `null` si ninguna lo dijo. */
export function consultasRestantes(mensajes: readonly MensajeChat[]): number | null {
  for (let i = mensajes.length - 1; i >= 0; i--) {
    const m = mensajes[i]
    if (m.autor === 'ASISTENTE' && m.resultado.consultasRestantes !== null) return m.resultado.consultasRestantes
  }
  return null
}
