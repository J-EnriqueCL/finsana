import type { BorradorPerfil, EnfoqueFinanciero, NivelExplicacion, Perfil, VistaPreferida } from '../api/tipos'

/**
 * B1 de la personalización (docs/personalizacion.md): reglas PURAS del cuestionario de primer uso y de su repetición.
 *
 * Sin pantallas, sin navegación, sin HTTP, sin escrituras y sin almacenamiento del navegador: solo funciones que reciben un borrador
 * y devuelven otro. Nada de lo que hay aquí crea datos financieros: el resultado es, como mucho, un `BorradorPerfil` (los mismos
 * ocho campos del perfil que ya existe, con los mismos valores y contratos), que otro bloque decidirá cuándo enviar.
 *
 * Reglas que se cumplen aquí:
 * - Cada campo guarda su ORIGEN: ACTUAL (viene del perfil vigente), SUGERIDO o ELEGIDO.
 * - Una respuesta de conocimiento o de situación solo SUGIERE. Nada se aplica sin que la persona lo vea y lo confirme.
 * - CONGELACIÓN (D16): un campo ya mostrado no cambia por una respuesta anterior. La sugerencia nueva se ofrece aparte y solo se
 *   aplica con `aplicarSugerencia`. Los campos aún no mostrados sí toman la sugerencia vigente cuando se muestran.
 * - Las contradicciones C1 a C6 no se resuelven en silencio: se detectan y se resuelven con una opción explícita.
 * - Repetir parte del perfil vigente. Las respuestas de conocimiento y situación son opcionales, empiezan sin respuesta y no se
 *   reconstruyen (D1); omitirlas conserva la configuración vigente.
 * - Los objetos que se devuelven están congelados (`Object.freeze`) y las funciones nunca modifican lo que reciben.
 */

export type Conocimiento = 'PRINCIPIANTE' | 'INTERMEDIO' | 'AVANZADO' | 'PREFIERO_NO_DECIR'
export type Situacion = 'DEUDAS' | 'RESERVA' | 'INVERSIONES' | 'NINGUNA' | 'NO_SE'
export type Origen = 'ACTUAL' | 'SUGERIDO' | 'ELEGIDO'
/** En la revisión, un valor que nadie sugirió ni eligió se muestra como NEUTRO. */
export type OrigenLinea = Origen | 'NEUTRO'
export type Modo = 'PRIMER_USO' | 'REPETICION'

/** Los campos que el cuestionario puede decidir. Gastos y movimientos no está: siempre está activo. */
export type CampoPerfil = 'enfoque' | 'moduloDeudas' | 'moduloReserva' | 'moduloInversiones' | 'moduloAnalisis' | 'vista' | 'explicacion'

/** Orden de las preguntas que deciden campos (2, 4, 5 y 6 del cuestionario). */
export const ORDEN_CAMPOS: readonly CampoPerfil[] = Object.freeze<CampoPerfil[]>(['enfoque', 'moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis', 'vista', 'explicacion'])

export interface ValoresDeCampo {
  enfoque: EnfoqueFinanciero
  moduloDeudas: boolean
  moduloReserva: boolean
  moduloInversiones: boolean
  moduloAnalisis: boolean
  vista: VistaPreferida
  explicacion: NivelExplicacion
}

/**
 * Valores neutros: los que se proponen cuando alguien no indicó nada (D6). Solo Gastos y movimientos queda activo.
 * Diferencia consciente con `BORRADOR_INICIAL` (formulario de Mi perfil): aquel parte de «ver todo»; este es la propuesta mínima.
 */
export const NEUTRO: Readonly<BorradorPerfil> = Object.freeze({
  enfoque: 'COMPLETO',
  vista: 'SENCILLA',
  explicacion: 'VARIAS_OPCIONES',
  moduloGastos: true,
  moduloDeudas: false,
  moduloReserva: false,
  moduloInversiones: false,
  moduloAnalisis: false,
})

const ENFOQUES: readonly EnfoqueFinanciero[] = ['CONTROL_GASTOS', 'DEUDAS', 'RESERVA', 'AHORRO', 'COMPLETO']
const VISTAS: readonly VistaPreferida[] = ['SENCILLA', 'DETALLADA']
const EXPLICACIONES: readonly NivelExplicacion[] = ['UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS']
const CONOCIMIENTOS: readonly Conocimiento[] = ['PRINCIPIANTE', 'INTERMEDIO', 'AVANZADO', 'PREFIERO_NO_DECIR']
const SITUACIONES: readonly Situacion[] = ['DEUDAS', 'RESERVA', 'INVERSIONES', 'NINGUNA', 'NO_SE']

export interface CampoBorrador<K extends CampoPerfil> {
  /** `null`: todavía no se decidió (se propone el valor neutro). */
  readonly valor: ValoresDeCampo[K] | null
  readonly origen: Origen | null
  readonly motivo: string | null
  /** Ya se mostró a la persona: queda CONGELADO frente a respuestas anteriores. */
  readonly visto: boolean
}

export type CodigoConflicto = 'C1' | 'C2' | 'C3' | 'C4' | 'C5' | 'C6'

export interface Borrador {
  readonly modo: Modo
  /** Copia del perfil vigente (solo sus ocho campos), o `null` en el primer uso. */
  readonly vigente: Readonly<BorradorPerfil> | null
  readonly conocimiento: Conocimiento | null
  readonly situaciones: readonly Situacion[] | null
  readonly campos: { readonly [K in CampoPerfil]: CampoBorrador<K> }
  /** Conflictos resueltos con «mantenerlo así» (hoy solo C5). Se invalidan si cambian los datos que los originan. */
  readonly confirmados: readonly CodigoConflicto[]
}

export interface Sugerencia<K extends CampoPerfil = CampoPerfil> {
  readonly campo: K
  readonly valor: ValoresDeCampo[K]
  readonly motivo: string
}

export interface SugerenciaPendiente {
  readonly campo: CampoPerfil
  readonly valorSugerido: ValoresDeCampo[CampoPerfil]
  readonly valorActual: ValoresDeCampo[CampoPerfil]
  readonly motivo: string
}

export type IdOpcion =
  | 'ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS'
  | 'ACTIVAR_RESERVA_Y_MANTENER_ANALISIS'
  | 'QUITAR_ANALISIS'
  | 'ACTIVAR_DEUDAS'
  | 'ACTIVAR_RESERVA'
  | 'CAMBIAR_ENFOQUE'
  | 'MANTENER_DESACTIVADO'
  | 'CORREGIR_PREGUNTA'

export interface Conflicto {
  readonly codigo: CodigoConflicto
  readonly mensaje: string
  readonly opciones: readonly IdOpcion[]
}

export type Resolucion = { opcion: Exclude<IdOpcion, 'CAMBIAR_ENFOQUE' | 'CORREGIR_PREGUNTA'> } | { opcion: 'CAMBIAR_ENFOQUE'; enfoque: EnfoqueFinanciero }

export interface LineaRevision {
  readonly campo: CampoPerfil
  readonly valor: ValoresDeCampo[CampoPerfil]
  readonly origen: OrigenLinea
  readonly motivo: string
}

export interface Revision {
  readonly lineas: readonly LineaRevision[]
  readonly conflictos: readonly Conflicto[]
  readonly sugerenciasPendientes: readonly SugerenciaPendiente[]
  /** La configuración que se propone (los ocho campos del perfil). */
  readonly configuracion: Readonly<BorradorPerfil>
  /** Igual al perfil vigente: no hay nada que escribir. Siempre falso en el primer uso. */
  readonly sinCambios: boolean
  readonly puedeConfirmar: boolean
}

export type ResultadoConfirmar =
  | { tipo: 'ESCRIBIR'; perfil: Readonly<BorradorPerfil> }
  | { tipo: 'SIN_CAMBIOS' }
  | { tipo: 'BLOQUEADO'; motivo: 'CONFLICTOS'; conflictos: readonly Conflicto[] }
  /** Faltó `prepararRevision`: hay campos que la persona nunca vio. No se escribe ni se da por «sin cambios». */
  | { tipo: 'BLOQUEADO'; motivo: 'REVISION_SIN_PREPARAR'; mensaje: string; camposSinVer: readonly CampoPerfil[]; conflictos: readonly Conflicto[] }

export interface ResultadoCancelar {
  readonly borrador: null
  readonly escribir: false
  /** El perfil vigente tal como estaba (copia), o `null` si no había. */
  readonly perfilVigente: Readonly<BorradorPerfil> | null
}

// ------------------------------------------------------------------------------------------------ construcción

function congelar<T extends object>(o: T): Readonly<T> {
  return Object.freeze(o)
}

const MOTIVO_ACTUAL = 'Configuración actual.'
const MOTIVO_ELEGIDO = 'Elegido por ti.'

const MOTIVO_NEUTRO: Record<CampoPerfil, string> = {
  enfoque: 'Valor neutro: no elegiste un enfoque.',
  moduloDeudas: 'No activado: no lo elegiste.',
  moduloReserva: 'No activado: no lo elegiste.',
  moduloInversiones: 'No activado: no lo elegiste.',
  moduloAnalisis: 'No activado: no lo elegiste.',
  vista: 'Valor neutro: no indicaste tu nivel.',
  explicacion: 'Valor neutro: no indicaste cómo prefieres la orientación.',
}

function campoVacio<K extends CampoPerfil>(): CampoBorrador<K> {
  return congelar({ valor: null, origen: null, motivo: null, visto: false })
}

function campoDe<K extends CampoPerfil>(valor: ValoresDeCampo[K], origen: Origen, motivo: string): CampoBorrador<K> {
  return congelar({ valor, origen, motivo, visto: true })
}

function copiaDelPerfil(p: Readonly<BorradorPerfil>): Readonly<BorradorPerfil> {
  return congelar({
    enfoque: p.enfoque,
    vista: p.vista,
    explicacion: p.explicacion,
    moduloGastos: p.moduloGastos,
    moduloDeudas: p.moduloDeudas,
    moduloReserva: p.moduloReserva,
    moduloInversiones: p.moduloInversiones,
    moduloAnalisis: p.moduloAnalisis,
  })
}

function armar(b: Omit<Borrador, 'campos'> & { campos: { [K in CampoPerfil]: CampoBorrador<K> } }): Borrador {
  return congelar({
    modo: b.modo,
    vigente: b.vigente,
    conocimiento: b.conocimiento,
    situaciones: b.situaciones === null ? null : congelar([...b.situaciones]),
    campos: congelar({ ...b.campos }),
    confirmados: congelar([...b.confirmados]),
  })
}

/**
 * Empieza un borrador. Sin perfil vigente es el PRIMER USO: ningún campo decidido y ninguna respuesta. Con perfil vigente es una
 * REPETICIÓN: todos los campos parten del perfil vigente (origen ACTUAL, ya vistos, por lo que ninguna sugerencia los reemplaza) y
 * las respuestas de conocimiento y situación empiezan sin responder. Recibe un `Perfil` o un `BorradorPerfil`; solo lee sus ocho
 * campos y no lo modifica.
 */
export function crearBorrador(vigente: Readonly<Perfil> | Readonly<BorradorPerfil> | null = null): Borrador {
  if (vigente === null) {
    return armar({
      modo: 'PRIMER_USO',
      vigente: null,
      conocimiento: null,
      situaciones: null,
      campos: {
        enfoque: campoVacio(),
        moduloDeudas: campoVacio(),
        moduloReserva: campoVacio(),
        moduloInversiones: campoVacio(),
        moduloAnalisis: campoVacio(),
        vista: campoVacio(),
        explicacion: campoVacio(),
      },
      confirmados: [],
    })
  }
  const v = copiaDelPerfil(vigente)
  return armar({
    modo: 'REPETICION',
    vigente: v,
    conocimiento: null,
    situaciones: null,
    campos: {
      enfoque: campoDe(v.enfoque, 'ACTUAL', MOTIVO_ACTUAL),
      moduloDeudas: campoDe(v.moduloDeudas, 'ACTUAL', MOTIVO_ACTUAL),
      moduloReserva: campoDe(v.moduloReserva, 'ACTUAL', MOTIVO_ACTUAL),
      moduloInversiones: campoDe(v.moduloInversiones, 'ACTUAL', MOTIVO_ACTUAL),
      moduloAnalisis: campoDe(v.moduloAnalisis, 'ACTUAL', MOTIVO_ACTUAL),
      vista: campoDe(v.vista, 'ACTUAL', MOTIVO_ACTUAL),
      explicacion: campoDe(v.explicacion, 'ACTUAL', MOTIVO_ACTUAL),
    },
    confirmados: [],
  })
}

function con(b: Borrador, cambios: Partial<Pick<Borrador, 'conocimiento' | 'situaciones' | 'confirmados'>> & { campos?: Partial<{ [K in CampoPerfil]: CampoBorrador<K> }> }): Borrador {
  return armar({
    modo: b.modo,
    vigente: b.vigente,
    conocimiento: cambios.conocimiento === undefined ? b.conocimiento : cambios.conocimiento,
    situaciones: cambios.situaciones === undefined ? b.situaciones : cambios.situaciones,
    campos: { ...b.campos, ...cambios.campos } as { [K in CampoPerfil]: CampoBorrador<K> },
    confirmados: cambios.confirmados === undefined ? b.confirmados : cambios.confirmados,
  })
}

// ------------------------------------------------------------------------------------------------ respuestas

/** Pregunta 1. `null` = sin responder (opcional). Solo sugiere; no cambia ningún campo ya visto. */
export function responderConocimiento(b: Borrador, c: Conocimiento | null): Borrador {
  if (c !== null && !CONOCIMIENTOS.includes(c)) throw new Error(`Conocimiento no válido: ${String(c)}`)
  return con(b, { conocimiento: c })
}

/**
 * Pregunta 3 (varias). `null` o lista vacía = sin responder (opcional). No se guarda en el perfil y no crea datos. Cambiar la
 * respuesta invalida un «mantenerlo así» previo de C5, que dependía de ella.
 */
export function responderSituaciones(b: Borrador, s: readonly Situacion[] | null): Borrador {
  if (s !== null) for (const x of s) if (!SITUACIONES.includes(x)) throw new Error(`Situación no válida: ${String(x)}`)
  const normalizada = s === null || s.length === 0 ? null : [...new Set(s)]
  return con(b, { situaciones: normalizada, confirmados: b.confirmados.filter((c) => c !== 'C5') })
}

// ------------------------------------------------------------------------------------------------ sugerencias

function enfoqueDecidido(b: Borrador): EnfoqueFinanciero | null {
  const c = b.campos.enfoque
  // El enfoque ACTUAL de una repetición no es una respuesta de esta sesión: no se usa como fuente de sugerencias ni de conflictos nuevos.
  return c.valor !== null && c.origen !== 'ACTUAL' ? c.valor : null
}

/** La sugerencia vigente de un campo según las respuestas de ahora, o `null`. Solo propone ACTIVAR módulos, nunca desactivarlos. */
export function sugerir<K extends CampoPerfil>(b: Borrador, campo: K): Sugerencia<K> | null {
  const s = (valor: ValoresDeCampo[CampoPerfil], motivo: string) => ({ campo, valor, motivo }) as unknown as Sugerencia<K>
  const tiene = (x: Situacion) => b.situaciones?.includes(x) === true
  const enfoque = enfoqueDecidido(b)
  switch (campo as CampoPerfil) {
    case 'vista':
      if (b.conocimiento === 'PRINCIPIANTE') return s('SENCILLA', 'tu respuesta de conocimiento (principiante)')
      if (b.conocimiento === 'AVANZADO') return s('DETALLADA', 'tu respuesta de conocimiento (avanzado)')
      return null
    case 'explicacion':
      return b.conocimiento === 'PRINCIPIANTE' ? s('UNA_ACCION', 'tu respuesta de conocimiento (principiante)') : null
    case 'moduloDeudas':
      if (tiene('DEUDAS')) return s(true, 'tu respuesta: tienes deudas')
      return enfoque === 'DEUDAS' ? s(true, 'tu enfoque: salir de deudas') : null
    case 'moduloReserva':
      if (tiene('RESERVA')) return s(true, 'tu respuesta: tienes dinero apartado para emergencias')
      return enfoque === 'RESERVA' ? s(true, 'tu enfoque: formar tu reserva') : null
    case 'moduloInversiones':
      return tiene('INVERSIONES') ? s(true, 'tu respuesta: tienes inversiones') : null
    case 'enfoque':
    case 'moduloAnalisis':
      return null // el enfoque y el análisis solo los decide la persona
  }
}

/**
 * Muestra un campo a la persona. Si todavía no se había mostrado (primer uso), toma la sugerencia vigente como valor
 * PRESELECCIONADO con origen SUGERIDO, o queda neutro si no hay ninguna. Un campo ya mostrado no cambia (congelación).
 */
export function mostrarCampo(b: Borrador, campo: CampoPerfil): Borrador {
  if (b.campos[campo].visto) return b
  const sug = sugerir(b, campo)
  const nuevo = sug ? campoDe(sug.valor, 'SUGERIDO', `Sugerido por ${sug.motivo}. Puedes cambiarlo.`) : congelar({ valor: null, origen: null, motivo: null, visto: true })
  return con(b, { campos: { [campo]: nuevo } })
}

function valorValido(campo: CampoPerfil, valor: unknown): boolean {
  switch (campo) {
    case 'enfoque':
      return ENFOQUES.includes(valor as EnfoqueFinanciero)
    case 'vista':
      return VISTAS.includes(valor as VistaPreferida)
    case 'explicacion':
      return EXPLICACIONES.includes(valor as NivelExplicacion)
    default:
      return typeof valor === 'boolean'
  }
}

/** La persona elige un valor: origen ELEGIDO y campo congelado. Gastos y movimientos no se puede elegir (siempre activo). */
export function elegirCampo<K extends CampoPerfil>(b: Borrador, campo: K, valor: ValoresDeCampo[K]): Borrador {
  if (!ORDEN_CAMPOS.includes(campo)) throw new Error(`Campo no editable en el cuestionario: ${String(campo)}`)
  if (!valorValido(campo, valor)) throw new Error(`Valor no válido para ${campo}: ${String(valor)}`)
  const confirmados = campo === 'moduloDeudas' ? b.confirmados.filter((c) => c !== 'C5') : b.confirmados
  return con(b, { campos: { [campo]: campoDe(valor, 'ELEGIDO', MOTIVO_ELEGIDO) }, confirmados })
}

function valoresEfectivos(b: Borrador): ValoresDeCampo {
  const v = <K extends CampoPerfil>(k: K): ValoresDeCampo[K] => (b.campos[k].valor ?? NEUTRO[k]) as ValoresDeCampo[K]
  return {
    enfoque: v('enfoque'),
    moduloDeudas: v('moduloDeudas'),
    moduloReserva: v('moduloReserva'),
    moduloInversiones: v('moduloInversiones'),
    moduloAnalisis: v('moduloAnalisis'),
    vista: v('vista'),
    explicacion: v('explicacion'),
  }
}

/**
 * Sugerencias que cambiarían un campo YA MOSTRADO: «tu nueva respuesta sugeriría X; mantienes Y». Un campo aún no mostrado no
 * aparece aquí (tomará la sugerencia al mostrarse). Nada de esto se aplica solo.
 */
export function sugerenciasPendientes(b: Borrador): readonly SugerenciaPendiente[] {
  const efectivos = valoresEfectivos(b)
  const salida: SugerenciaPendiente[] = []
  for (const campo of ORDEN_CAMPOS) {
    if (!b.campos[campo].visto) continue
    const sug = sugerir(b, campo)
    if (sug && efectivos[campo] !== sug.valor) {
      salida.push({ campo, valorSugerido: sug.valor, valorActual: efectivos[campo], motivo: sug.motivo })
    }
  }
  return congelar(salida.map((x) => congelar(x)))
}

/** Aplica EXPLÍCITAMENTE la sugerencia pendiente de un campo. Sin sugerencia pendiente es un error de uso. */
export function aplicarSugerencia(b: Borrador, campo: CampoPerfil): Borrador {
  const pendiente = sugerenciasPendientes(b).find((p) => p.campo === campo)
  if (!pendiente) throw new Error(`No hay una sugerencia pendiente para ${campo}`)
  return con(b, { campos: { [campo]: campoDe(pendiente.valorSugerido as never, 'SUGERIDO', `Sugerido por ${pendiente.motivo}. Puedes cambiarlo.`) } })
}

// ------------------------------------------------------------------------------------------------ conflictos

const MENSAJES: Record<CodigoConflicto, string> = {
  C1:
    'El análisis necesita el módulo Deudas activo (es una regla del perfil, no una exigencia del motor). Puedes activarlo aunque no tengas ' +
    'deudas: no se crea ninguna y la sección quedará vacía.',
  C2:
    'El análisis necesita el módulo Reserva activo (es una regla del perfil, no una exigencia del motor). Puedes activarlo aunque no tengas ' +
    'reserva: no se crea ningún activo y el análisis tomará 0 de reserva si no marcas una.',
  C3: 'Elegiste salir de deudas, pero el módulo Deudas está desactivado.',
  C4: 'Elegiste formar tu reserva, pero el módulo Reserva está desactivado.',
  C5: 'Dijiste que tienes deudas, pero el módulo Deudas está desactivado.',
  C6: 'Marcaste «Ninguna» junto con otra situación. Corrige la pregunta.',
}

const OPCIONES: Record<CodigoConflicto, readonly IdOpcion[]> = {
  C1: ['ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS', 'QUITAR_ANALISIS'],
  C2: ['ACTIVAR_RESERVA_Y_MANTENER_ANALISIS', 'QUITAR_ANALISIS'],
  C3: ['ACTIVAR_DEUDAS', 'CAMBIAR_ENFOQUE'],
  C4: ['ACTIVAR_RESERVA', 'CAMBIAR_ENFOQUE'],
  C5: ['ACTIVAR_DEUDAS', 'MANTENER_DESACTIVADO'],
  C6: ['CORREGIR_PREGUNTA'],
}

/**
 * En una repetición, una contradicción que YA existía en el perfil vigente no es una contradicción de esta sesión (omitir las
 * preguntas conserva la configuración vigente tal como está), pero solo mientras los DOS campos implicados conserven el origen
 * ACTUAL. No basta con que el valor final coincida con el original: si la persona eligió de nuevo (o aplicó una sugerencia sobre)
 * alguno de ellos, el campo ya tiene otro origen y se aplica la detección normal.
 */
function heredada(b: Borrador, codigo: CodigoConflicto, efectivos: ValoresDeCampo): boolean {
  const v = b.vigente
  if (b.modo !== 'REPETICION' || v === null) return false
  const actual = (campo: CampoPerfil) => b.campos[campo].origen === 'ACTUAL'
  switch (codigo) {
    case 'C3':
      return (
        v.enfoque === 'DEUDAS' && !v.moduloDeudas && efectivos.enfoque === v.enfoque && efectivos.moduloDeudas === v.moduloDeudas &&
        actual('enfoque') && actual('moduloDeudas')
      )
    case 'C4':
      return (
        v.enfoque === 'RESERVA' && !v.moduloReserva && efectivos.enfoque === v.enfoque && efectivos.moduloReserva === v.moduloReserva &&
        actual('enfoque') && actual('moduloReserva')
      )
    default:
      return false // C1 y C2 no pueden existir en un perfil vigente (regla del perfil); C5 y C6 dependen de respuestas de esta sesión
  }
}

/** Contradicciones pendientes. No cambian ningún valor: solo se informan. */
export function conflictos(b: Borrador): readonly Conflicto[] {
  const e = valoresEfectivos(b)
  const ninguna = b.situaciones?.includes('NINGUNA') === true
  const condiciones: Array<[CodigoConflicto, boolean]> = [
    ['C1', e.moduloAnalisis && !e.moduloDeudas],
    ['C2', e.moduloAnalisis && !e.moduloReserva],
    ['C3', e.enfoque === 'DEUDAS' && !e.moduloDeudas],
    ['C4', e.enfoque === 'RESERVA' && !e.moduloReserva],
    ['C5', b.situaciones?.includes('DEUDAS') === true && !e.moduloDeudas && !b.confirmados.includes('C5')],
    ['C6', ninguna && (b.situaciones?.length ?? 0) > 1],
  ]
  return congelar(
    condiciones
      .filter(([codigo, activa]) => activa && !heredada(b, codigo, e))
      .map(([codigo]) => congelar({ codigo, mensaje: MENSAJES[codigo], opciones: congelar([...OPCIONES[codigo]]) })),
  )
}

/**
 * Resuelve un conflicto con una opción EXPLÍCITA de las que ofrece. Lanza si el conflicto no está pendiente o la opción no le
 * corresponde. C6 no se resuelve aquí: se corrige volviendo a responder la pregunta (`responderSituaciones`).
 */
export function resolverConflicto(b: Borrador, codigo: CodigoConflicto, resolucion: Resolucion): Borrador {
  const pendiente = conflictos(b).find((c) => c.codigo === codigo)
  if (!pendiente) throw new Error(`El conflicto ${codigo} no está pendiente`)
  if (!pendiente.opciones.includes(resolucion.opcion)) throw new Error(`La opción ${resolucion.opcion} no corresponde al conflicto ${codigo}`)
  switch (resolucion.opcion) {
    case 'ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS':
    case 'ACTIVAR_DEUDAS':
      return elegirCampo(b, 'moduloDeudas', true)
    case 'ACTIVAR_RESERVA_Y_MANTENER_ANALISIS':
    case 'ACTIVAR_RESERVA':
      return elegirCampo(b, 'moduloReserva', true)
    case 'QUITAR_ANALISIS':
      return elegirCampo(b, 'moduloAnalisis', false)
    case 'MANTENER_DESACTIVADO':
      return con(b, { confirmados: [...b.confirmados, 'C5'] })
    case 'CAMBIAR_ENFOQUE': {
      const nuevo = resolucion.enfoque
      if ((codigo === 'C3' && nuevo === 'DEUDAS') || (codigo === 'C4' && nuevo === 'RESERVA')) {
        throw new Error(`Elegir ${nuevo} no resuelve el conflicto ${codigo}`)
      }
      return elegirCampo(b, 'enfoque', nuevo)
    }
    default:
      throw new Error('Esta opción se resuelve corrigiendo la pregunta, no con una resolución')
  }
}

// ------------------------------------------------------------------------------------------------ revisión

function configuracionDe(e: ValoresDeCampo): Readonly<BorradorPerfil> {
  return congelar({
    enfoque: e.enfoque,
    vista: e.vista,
    explicacion: e.explicacion,
    moduloGastos: true,
    moduloDeudas: e.moduloDeudas,
    moduloReserva: e.moduloReserva,
    moduloInversiones: e.moduloInversiones,
    moduloAnalisis: e.moduloAnalisis,
  })
}

function iguales(a: Readonly<BorradorPerfil>, b: Readonly<BorradorPerfil>): boolean {
  return (
    a.enfoque === b.enfoque &&
    a.vista === b.vista &&
    a.explicacion === b.explicacion &&
    a.moduloGastos === b.moduloGastos &&
    a.moduloDeudas === b.moduloDeudas &&
    a.moduloReserva === b.moduloReserva &&
    a.moduloInversiones === b.moduloInversiones &&
    a.moduloAnalisis === b.moduloAnalisis
  )
}

/**
 * Prepara la pantalla de revisión y devuelve el borrador actualizado (operación pura: no modifica el que recibe). Todo campo que
 * aún no se había mostrado se muestra ahora: toma la sugerencia vigente (origen SUGERIDO) o queda neutro, y desde ese momento queda
 * CONGELADO, de modo que cambiar después una respuesta anterior solo produce una sugerencia pendiente, nunca un valor distinto.
 * Quien muestre la revisión debe llamarla antes de `revisar`. `revisar` no hace esto por su cuenta: no tiene efectos ocultos.
 */
export function prepararRevision(b: Borrador): Borrador {
  return ORDEN_CAMPOS.reduce((acc, campo) => mostrarCampo(acc, campo), b)
}

/** Lo que se le muestra a la persona antes de confirmar: cada ajuste con su origen y motivo, los conflictos y las sugerencias nuevas. */
export function revisar(b: Borrador): Revision {
  const e = valoresEfectivos(b)
  const configuracion = configuracionDe(e)
  const pendientes = conflictos(b)
  const lineas = ORDEN_CAMPOS.map((campo) => {
    const c = b.campos[campo]
    const origen: OrigenLinea = c.origen ?? 'NEUTRO'
    return congelar({ campo, valor: e[campo], origen, motivo: c.motivo ?? MOTIVO_NEUTRO[campo] })
  })
  return congelar({
    lineas: congelar(lineas),
    conflictos: pendientes,
    sugerenciasPendientes: sugerenciasPendientes(b),
    configuracion,
    sinCambios: b.vigente !== null && iguales(configuracion, b.vigente),
    puedeConfirmar: pendientes.length === 0,
  })
}

/** Las reglas del perfil existente. Con cero conflictos pendientes siempre se cumplen; se comprueban igualmente como defensa. */
function exigirReglasDelPerfil(p: Readonly<BorradorPerfil>): void {
  if (!p.moduloGastos) throw new Error('MODULO_GASTOS_OBLIGATORIO')
  if (p.moduloAnalisis && !(p.moduloDeudas && p.moduloReserva)) throw new Error('ANALISIS_REQUIERE_DEUDAS_Y_RESERVA')
}

/**
 * Decide qué hay que hacer al confirmar, sin hacerlo: bloqueado si falta preparar la revisión (motivo REVISION_SIN_PREPARAR) o si
 * quedan conflictos (motivo CONFLICTOS); sin cambios si la configuración propuesta es
 * idéntica al perfil vigente (no se escribe nada); o el perfil completo a escribir. Quien llame decide cuándo y cómo enviarlo.
 */
export function confirmar(b: Borrador): ResultadoConfirmar {
  // Requisito previo: los siete campos deben haberse mostrado (`prepararRevision`). Si no, habría valores neutros que la persona nunca vio.
  const sinVer = ORDEN_CAMPOS.filter((c) => !b.campos[c].visto)
  if (sinVer.length > 0) {
    return congelar({
      tipo: 'BLOQUEADO',
      motivo: 'REVISION_SIN_PREPARAR' as const,
      mensaje: 'Falta preparar la revisión: hay ajustes que todavía no se han mostrado, y nada se escribe sin que la persona los vea.',
      camposSinVer: congelar([...sinVer]),
      conflictos: congelar([]),
    })
  }
  const r = revisar(b)
  if (!r.puedeConfirmar) return congelar({ tipo: 'BLOQUEADO', motivo: 'CONFLICTOS' as const, conflictos: r.conflictos })
  if (r.sinCambios) return congelar({ tipo: 'SIN_CAMBIOS' })
  exigirReglasDelPerfil(r.configuracion)
  return congelar({ tipo: 'ESCRIBIR', perfil: r.configuracion })
}

/** Cancelar: se descarta el borrador y no se escribe nada. El perfil vigente queda como estaba. */
export function cancelar(b: Borrador): ResultadoCancelar {
  return congelar({ borrador: null, escribir: false, perfilVigente: b.vigente === null ? null : copiaDelPerfil(b.vigente) })
}
