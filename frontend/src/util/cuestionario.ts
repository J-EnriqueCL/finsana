import type { BorradorPerfil, EnfoqueFinanciero, NivelExplicacion, VistaPreferida } from '../api/tipos'
import type { Capacidades } from '../api/capacidades'
import { NOMBRE_MODULO } from './perfil'
import {
  mostrarCampo,
  type Borrador,
  type CampoPerfil,
  type CodigoConflicto,
  type Conocimiento,
  type IdOpcion,
  type Modo,
  type OrigenLinea,
  type Situacion,
} from './personalizacion'

/**
 * B3 de la personalización (docs/personalizacion.md, §7): la parte PURA del recorrido de pantallas (qué paso sigue, qué campos muestra cada
 * pregunta, los textos y la regla de cuándo se ofrece el cuestionario). Toda decisión de contenido sale de `personalizacion.ts` (B1); aquí no hay
 * reglas nuevas del perfil, ni HTTP ni almacenamiento: las pantallas (`pages/Cuestionario.tsx`) solo combinan esto con la interfaz.
 */

export type Paso = 'BIENVENIDA' | 'P1' | 'P2' | 'P3' | 'P4' | 'P5' | 'P6' | 'REVISION'

export type PasoPregunta = Exclude<Paso, 'BIENVENIDA' | 'REVISION'>

export const PASOS: readonly Paso[] = Object.freeze<Paso[]>(['BIENVENIDA', 'P1', 'P2', 'P3', 'P4', 'P5', 'P6', 'REVISION'])
export const PREGUNTAS: readonly Paso[] = Object.freeze<Paso[]>(['P1', 'P2', 'P3', 'P4', 'P5', 'P6'])

export const siguientePaso = (p: Paso): Paso => PASOS[Math.min(PASOS.indexOf(p) + 1, PASOS.length - 1)]
export const pasoAnterior = (p: Paso): Paso => PASOS[Math.max(PASOS.indexOf(p) - 1, 0)]

// ------------------------------------------------------------------------------------------------ el paso vive en la URL

/**
 * Cada paso del recorrido es una entrada del historial (`#/personalizar?paso=P2`), de modo que «Atrás» y «Adelante» del SISTEMA recorren los pasos
 * igual que los botones de la pantalla. El borrador NO vive en la URL: sigue en el estado del componente mientras esté montado.
 */
export const RUTA_CUESTIONARIO = '/personalizar'

/** El paso que dice la URL. Sin `paso` (o con uno desconocido) es la bienvenida. «Desde la revisión» solo vale en una pregunta. */
export function pasoDesdeUrl(search: string): { paso: Paso; desdeRevision: boolean } {
  const q = new URLSearchParams(search)
  const p = q.get('paso')
  const paso: Paso = p !== null && p !== 'BIENVENIDA' && (PASOS as readonly string[]).includes(p) ? (p as Paso) : 'BIENVENIDA'
  const desdeRevision = (PREGUNTAS as readonly string[]).includes(paso) && q.get('desde') === 'revision'
  return { paso, desdeRevision }
}

/** La consulta (`?paso=P2`) de un paso; la bienvenida no lleva ninguna. */
export function buscarDelPaso(paso: Paso, desdeRevision = false): string {
  if (paso === 'BIENVENIDA') return ''
  return `?paso=${paso}${desdeRevision && paso !== 'REVISION' ? '&desde=revision' : ''}`
}

/** Cuántas entradas del historial se han empujado desde la bienvenida (se guarda en el `state` de cada entrada). 0 en la bienvenida. */
export function profundidadDe(state: unknown): number {
  const n = typeof state === 'object' && state !== null ? (state as { n?: unknown }).n : undefined
  return typeof n === 'number' && Number.isInteger(n) && n > 0 ? n : 0
}

/** «Pregunta 2 de 6». `null` fuera de las preguntas. */
export function progreso(p: Paso): { actual: number; total: number } | null {
  const i = PREGUNTAS.indexOf(p)
  return i < 0 ? null : { actual: i + 1, total: PREGUNTAS.length }
}

/** Los campos del perfil que decide cada pregunta (1 y 3 no deciden ninguno: solo sugieren). */
export function camposDelPaso(p: Paso): readonly CampoPerfil[] {
  switch (p) {
    case 'P2':
      return ['enfoque']
    case 'P4':
      return ['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis']
    case 'P5':
      return ['vista']
    case 'P6':
      return ['explicacion']
    default:
      return []
  }
}

/** La pregunta donde se cambia un campo desde la revisión. */
export function pasoDelCampo(c: CampoPerfil): Paso {
  switch (c) {
    case 'enfoque':
      return 'P2'
    case 'vista':
      return 'P5'
    case 'explicacion':
      return 'P6'
    default:
      return 'P4'
  }
}

/** Mostrar una pregunta es mostrar sus campos: los aún no vistos toman la sugerencia vigente (B1). Un campo ya visto no cambia (congelación). */
export function entrarEnPaso(b: Borrador, p: Paso): Borrador {
  return camposDelPaso(p).reduce((acc, c) => mostrarCampo(acc, c), b)
}

// ------------------------------------------------------------------------------------------------ textos

export const ENFOQUES: ReadonlyArray<readonly [EnfoqueFinanciero, string]> = [
  ['CONTROL_GASTOS', 'Controlar mis gastos'],
  ['DEUDAS', 'Salir de deudas'],
  ['RESERVA', 'Formar mi reserva para emergencias'],
  ['AHORRO', 'Ahorrar más'],
  ['COMPLETO', 'Ver todo'],
]

export const CONOCIMIENTOS: ReadonlyArray<readonly [Conocimiento, string]> = [
  ['PRINCIPIANTE', 'Principiante'],
  ['INTERMEDIO', 'Intermedio'],
  ['AVANZADO', 'Avanzado'],
  ['PREFIERO_NO_DECIR', 'Prefiero no decir'],
]

export const SITUACIONES: ReadonlyArray<readonly [Situacion, string]> = [
  ['DEUDAS', 'Tengo deudas'],
  ['RESERVA', 'Tengo dinero apartado para emergencias'],
  ['INVERSIONES', 'Tengo inversiones'],
  ['NINGUNA', 'Ninguna'],
  ['NO_SE', 'No sé'],
]

export const VISTAS: ReadonlyArray<readonly [VistaPreferida, string, string]> = [
  ['SENCILLA', 'Sencilla', 'Lo esencial, con menos números.'],
  ['DETALLADA', 'Detallada', 'Todos los números y el desglose.'],
]

/** Etiquetas del estilo de orientación del cuestionario (docs/personalizacion.md, §2). */
export const ESTILOS: ReadonlyArray<readonly [NivelExplicacion, string, string]> = [
  ['UNA_ACCION', 'Destacar una acción', 'Te señalamos primero la acción más importante.'],
  ['VARIAS_OPCIONES', 'Varias opciones', 'Te mostramos varias opciones para que elijas.'],
  ['SOLO_ALERTAS', 'Destacar solo lo importante', 'Solo resaltamos lo que no debes pasar por alto.'],
]

export const MODULOS_ELEGIBLES: ReadonlyArray<readonly [Exclude<CampoPerfil, 'enfoque' | 'vista' | 'explicacion'>, string, string]> = [
  ['moduloDeudas', NOMBRE_MODULO.moduloDeudas, 'Tus deudas, sus saldos y cuotas previstas.'],
  ['moduloReserva', NOMBRE_MODULO.moduloReserva, 'Marcar cuánto de tu dinero líquido es tu reserva para emergencias.'],
  ['moduloInversiones', NOMBRE_MODULO.moduloInversiones, 'Registrar lo que tienes invertido.'],
  ['moduloAnalisis', NOMBRE_MODULO.moduloAnalisis, 'Evaluar un mes cerrado con recomendaciones generales. Necesita Deudas y Reserva activas.'],
]

export const TITULO_PREGUNTA: Record<PasoPregunta, string> = {
  P1: '¿Qué tanto conoces de finanzas personales?',
  P2: '¿Qué te gustaría lograr primero?',
  P3: '¿Cuáles de estas situaciones aplican hoy?',
  P4: '¿Qué funciones quieres usar?',
  P5: '¿Cuánto detalle quieres ver?',
  P6: '¿Cómo prefieres recibir la orientación?',
}

export const AYUDA_PREGUNTA: Record<PasoPregunta, string> = {
  P1: 'Solo sirve para sugerirte cómo verlo. Es opcional y no se guarda.',
  P2: 'Decide qué se muestra primero. No cambia ningún cálculo.',
  P3: 'Puedes marcar varias. Solo sirve para sugerirte funciones: no registra ni declara nada, y no se guarda.',
  P4: 'Gastos y movimientos siempre está activo: es la base de la app. Lo que apagues no se borra y puedes reactivarlo cuando quieras.',
  P5: 'Puedes cambiarlo después en Más → Mi perfil.',
  P6: 'Los avisos importantes se muestran siempre, elijas lo que elijas.',
}

export const ETIQUETA_ORIGEN: Record<OrigenLinea, string> = {
  ACTUAL: 'Actual',
  SUGERIDO: 'Sugerido',
  ELEGIDO: 'Elegido por ti',
  NEUTRO: 'Valor neutro',
}

export const NOMBRE_CAMPO: Record<CampoPerfil, string> = {
  enfoque: 'Enfoque',
  moduloDeudas: NOMBRE_MODULO.moduloDeudas,
  moduloReserva: NOMBRE_MODULO.moduloReserva,
  moduloInversiones: NOMBRE_MODULO.moduloInversiones,
  moduloAnalisis: NOMBRE_MODULO.moduloAnalisis,
  vista: 'Detalle',
  explicacion: 'Orientación',
}

/** El valor de un campo tal como se lee en la revisión. */
export function textoDeValor(campo: CampoPerfil, valor: BorradorPerfil[keyof BorradorPerfil]): string {
  switch (campo) {
    case 'enfoque':
      return ENFOQUES.find(([v]) => v === valor)?.[1] ?? String(valor)
    case 'vista':
      return VISTAS.find(([v]) => v === valor)?.[1] ?? String(valor)
    case 'explicacion':
      return ESTILOS.find(([v]) => v === valor)?.[1] ?? String(valor)
    default:
      return valor === true ? 'Activado' : 'Desactivado'
  }
}

export const TEXTO_OPCION: Record<IdOpcion, string> = {
  ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS: 'Activar Deudas y mantener el análisis',
  ACTIVAR_RESERVA_Y_MANTENER_ANALISIS: 'Activar Reserva y mantener el análisis',
  QUITAR_ANALISIS: 'Quitar el análisis por ahora',
  ACTIVAR_DEUDAS: 'Activar Deudas',
  ACTIVAR_RESERVA: 'Activar Reserva',
  CAMBIAR_ENFOQUE: 'Cambiar el enfoque',
  MANTENER_DESACTIVADO: 'Mantenerlo desactivado',
  CORREGIR_PREGUNTA: 'Corregir la pregunta',
}

/** Los enfoques que SÍ resuelven un conflicto de enfoque: elegir el mismo enfoque que lo causó no lo resuelve. */
export function enfoquesParaResolver(codigo: CodigoConflicto): ReadonlyArray<readonly [EnfoqueFinanciero, string]> {
  const causa: EnfoqueFinanciero | null = codigo === 'C3' ? 'DEUDAS' : codigo === 'C4' ? 'RESERVA' : null
  return ENFOQUES.filter(([v]) => v !== causa)
}

// ------------------------------------------------------------------------------------------------ cuándo se ofrece

/**
 * Estado EN MEMORIA DEL DOCUMENTO de la oferta automática. Vive en el módulo (y por eso muere con la WebView): una WebView recreada, si la
 * apertura no se pospuso y el perfil sigue sin configurar, vuelve a ofrecer el cuestionario desde el principio (docs/personalizacion.md, §9).
 * Evita que «Cancelar» o «Configurar después» vuelvan a abrir el cuestionario en el mismo documento. Nunca va a localStorage ni a sessionStorage.
 */
const oferta = { mostrada: false }
export const ofertaMostrada = () => oferta.mostrada
export const marcarOfertaMostrada = () => {
  oferta.mostrada = true
}
/** Solo para pruebas. */
export const reiniciarOferta = () => {
  oferta.mostrada = false
}

/**
 * Regla general: se ofrece SOLO con la capacidad, con el perfil sin configurar, con la apertura no pospuesta y si no se ofreció ya en este
 * documento. En cualquier otro caso no se ofrece de forma automática («Personalizar mi app» sigue disponible).
 */
export function debeOfrecer(c: Readonly<Capacidades>, configurado: boolean, yaMostrada: boolean): boolean {
  return c.personalizacion && !c.personalizacionPospuesta && !configurado && !yaMostrada
}

/**
 * La comprobación de primer uso. Sin la capacidad NO consulta nada (ni el perfil): la app se comporta como siempre. Con ella, una sola lectura
 * del perfil; si falla, ni se ofrece ni se exige (un fallo de lectura nunca impide entrar a la aplicación).
 *
 * Con `obligatorio` (rediseño, V8: solo `prueba`) una cuenta sin perfil guardado debe completar el cuestionario: haberlo pospuesto o cancelado antes no
 * lo evita.
 */
export async function comprobarPrimerUso(
  capacidades: Readonly<Capacidades>,
  leerConfigurado: () => Promise<boolean>,
  obligatorio = false,
): Promise<'EXIGIR' | 'OFRECER' | 'NADA'> {
  if (!capacidades.personalizacion || (!obligatorio && (capacidades.personalizacionPospuesta || ofertaMostrada()))) return 'NADA'
  try {
    const configurado = await leerConfigurado()
    if (obligatorio) return configurado ? 'NADA' : 'EXIGIR'
    return debeOfrecer(capacidades, configurado, ofertaMostrada()) ? 'OFRECER' : 'NADA'
  } catch {
    return 'NADA'
  }
}

export type { Modo }
