import type { Activo, BorradorPerfil, EnfoqueFinanciero, ModuloPerfil, Perfil, TipoActivo, TipoMovimiento } from '../api/tipos'
import { NOMBRE_MODULO, aBorrador, cambiarModulo } from './perfil'

/**
 * B4a de la personalización (docs/personalizacion.md, §11): qué ACCESOS DE CREACIÓN y qué accesos de navegación cambia el perfil. Funciones puras.
 *
 * Principio común: se retira solo un acceso de CREACIÓN. Ningún registro existente deja de ser visible, editable ni consultable, y ningún cálculo cambia.
 * Sin perfil (`null`: perfil sin configurar o sin capacidad) todo está habilitado, como siempre. Quien llama pasa `null` cuando no hay capacidad.
 */

export type ModuloDesactivable = Exclude<ModuloPerfil, 'moduloGastos'>

/** Un módulo está activo si no hay perfil o si el perfil lo activa. Gastos y movimientos siempre. */
export function moduloActivo(perfil: Perfil | null, m: ModuloPerfil): boolean {
  return perfil === null || m === 'moduloGastos' || perfil[m]
}

export interface FuncionDesactivada {
  modulo: ModuloDesactivable
  nombre: string
}

const DESACTIVABLES: readonly ModuloDesactivable[] = ['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis']

/** Las funciones que el perfil tiene apagadas, en el orden de la pantalla de módulos. */
export function funcionesDesactivadas(perfil: Perfil | null): FuncionDesactivada[] {
  if (perfil === null) return []
  return DESACTIVABLES.filter((m) => !perfil[m]).map((modulo) => ({ modulo, nombre: NOMBRE_MODULO[modulo] }))
}

// ------------------------------------------------------------------------------------------------ Mis cuentas

export type PestanaCuentas = 'deudas' | 'activos' | 'pasivos'

/**
 * Las pestañas de Mis cuentas. «Activos y reserva» y «Otros pasivos» siempre. «Deudas» con el módulo activo o, apagado, mientras HAYA deudas
 * (sus datos siguen visibles y editables); apagado y sin deudas, la pestaña se pliega en «Funciones desactivadas».
 */
export function pestanasVisibles(perfil: Perfil | null, hayDeudas: boolean): PestanaCuentas[] {
  return moduloActivo(perfil, 'moduloDeudas') || hayDeudas ? ['deudas', 'activos', 'pasivos'] : ['activos', 'pasivos']
}

/** La pestaña inicial es la primera habilitada: nunca una oculta. */
export const pestanaInicial = (perfil: Perfil | null, hayDeudas: boolean): PestanaCuentas => pestanasVisibles(perfil, hayDeudas)[0]

/**
 * ¿Hace falta saber si HAY deudas para decidir las pestañas? Solo con la capacidad y con el perfil que tiene Deudas apagado: con Deudas activo (o sin
 * perfil) la pestaña siempre está, y no se consulta nada de más.
 */
export const necesitaExistenciaDeDeudas = (perfil: Perfil | null, conCapacidad: boolean): boolean => conCapacidad && perfil !== null && !perfil.moduloDeudas

/** «Nueva deuda» (creación) solo con el módulo Deudas activo. La lista, «Editar», «Actualizar saldo» y «Mostrar inactivas» permanecen siempre. */
export const puedeCrearDeuda = (perfil: Perfil | null): boolean => moduloActivo(perfil, 'moduloDeudas')

/** Tipos de activo al CREAR: sin Inversiones activo se retira «Inversión». Al editar se conserva el tipo del activo existente (no cambia). */
export function tiposDeActivoCreables(perfil: Perfil | null, tipos: TipoActivo[]): TipoActivo[] {
  return moduloActivo(perfil, 'moduloInversiones') ? tipos : tipos.filter((t) => t !== 'INVERSION')
}

export interface AccionesActivo {
  /** «Marcar como reserva»: solo con el módulo Reserva activo, en un activo líquido que aún no lo es. */
  marcarReserva: boolean
  /** «Quitar de la reserva»: siempre en un activo ya marcado, aunque el módulo esté apagado. */
  quitarReserva: boolean
}

export function accionesDeActivo(perfil: Perfil | null, a: Pick<Activo, 'tipo' | 'esReservaEmergencia'>): AccionesActivo {
  const liquido = a.tipo === 'LIQUIDO'
  return {
    marcarReserva: liquido && !a.esReservaEmergencia && moduloActivo(perfil, 'moduloReserva'),
    quitarReserva: liquido && a.esReservaEmergencia,
  }
}

// ------------------------------------------------------------------------------------------------ movimientos

/**
 * Tipos de movimiento del formulario. Con Deudas apagado se retira «Pago de deuda» solo al CREAR (o al cambiar el tipo de un movimiento que no lo es);
 * al editar un pago existente se conserva.
 */
export function tiposDeMovimiento(perfil: Perfil | null, inicial: { tipo: TipoMovimiento } | null): TipoMovimiento[] {
  const todos: TipoMovimiento[] = ['INGRESO', 'GASTO', 'PAGO_DEUDA']
  if (moduloActivo(perfil, 'moduloDeudas') || inicial?.tipo === 'PAGO_DEUDA') return todos
  return todos.filter((t) => t !== 'PAGO_DEUDA')
}

// ------------------------------------------------------------------------------------------------ reactivar

/** Un nombre o varios en prosa: «A», «A y B», «A, B y C». */
export function enLista(nombres: readonly string[]): string {
  if (nombres.length <= 1) return nombres.join('')
  return `${nombres.slice(0, -1).join(', ')} y ${nombres[nombres.length - 1]}`
}

export interface PlanDeReactivacion {
  /** El perfil completo que se guardaría (un solo `PUT /perfil`). */
  borrador: BorradorPerfil
  /** TODO lo que pasaría de apagado a activo: primero lo pedido y, después, lo que necesita (según `cambiarModulo`). */
  activados: FuncionDesactivada[]
  /** Por qué se activa algo más, si es el caso (el aviso de `cambiarModulo`). */
  aviso: string | null
}

/**
 * Qué cambiaría reactivar una función, calculado con las MISMAS reglas del perfil (`cambiarModulo`): reactivar el análisis activa también Deudas y Reserva.
 * La persona ve y confirma el conjunto completo antes de que se escriba nada.
 */
export function planDeReactivacion(perfil: Perfil, modulo: ModuloDesactivable): PlanDeReactivacion {
  const { borrador, aviso } = cambiarModulo(aBorrador(perfil), modulo, true)
  const nuevos = funcionesDesactivadas(perfil).filter((f) => borrador[f.modulo])
  const activados = [...nuevos.filter((f) => f.modulo === modulo), ...nuevos.filter((f) => f.modulo !== modulo)]
  return { borrador, activados, aviso }
}

const nombresDe = (p: PlanDeReactivacion) => enLista(p.activados.map((f) => f.nombre))

/** «Se activarán: Análisis de mi situación, Deudas y Reserva para emergencias.» */
export const textoDelConjunto = (p: PlanDeReactivacion): string => `Se ${p.activados.length > 1 ? 'activarán' : 'activará'}: ${nombresDe(p)}.`

/** «Listo: se activaron Análisis de mi situación, Deudas y Reserva para emergencias.» */
export const textoDeLoActivado = (p: PlanDeReactivacion): string => `Listo: se ${p.activados.length > 1 ? 'activaron' : 'activó'} ${nombresDe(p)}.`

// ------------------------------------------------------------------------------------------------ Inicio

export interface Atajo {
  titulo: string
  texto: string
  ruta: string
  /** Si el módulo al que apunta está apagado, el atajo lleva a reactivarlo en lugar de a una función retirada. */
  reactivar: ModuloDesactivable | null
}

export const RUTA_FUNCIONES = '/funciones-desactivadas'

/**
 * El atajo de Inicio según el `enfoque` del perfil: una tarjeta de acceso, solo un acceso adicional (no cambia ningún cálculo ni contenido).
 * «Ver todo» no tiene atajo. Sin perfil, ninguno.
 */
export function atajoDeEnfoque(perfil: Perfil | null): Atajo | null {
  if (perfil === null) return null
  const e: EnfoqueFinanciero = perfil.enfoque
  switch (e) {
    case 'CONTROL_GASTOS':
      return { titulo: 'Controlar tus gastos', texto: 'Revisa en qué se va tu dinero este mes.', ruta: '/movimientos', reactivar: null }
    case 'DEUDAS':
      return perfil.moduloDeudas
        ? { titulo: 'Salir de deudas', texto: 'Mira tus deudas, sus saldos y cuotas.', ruta: '/patrimonio?pestana=deudas', reactivar: null }
        : { titulo: 'Salir de deudas', texto: 'Elegiste este enfoque, pero Deudas está desactivado. Puedes reactivarlo.', ruta: RUTA_FUNCIONES, reactivar: 'moduloDeudas' }
    case 'RESERVA':
      return perfil.moduloReserva
        ? { titulo: 'Formar tu reserva', texto: 'Mira tus activos y marca tu reserva para emergencias.', ruta: '/patrimonio?pestana=activos', reactivar: null }
        : { titulo: 'Formar tu reserva', texto: 'Elegiste este enfoque, pero Reserva está desactivada. Puedes reactivarla.', ruta: RUTA_FUNCIONES, reactivar: 'moduloReserva' }
    case 'AHORRO':
      return { titulo: 'Ahorrar más', texto: 'Mira tus activos y lo que ya tienes guardado.', ruta: '/patrimonio?pestana=activos', reactivar: null }
    case 'COMPLETO':
      return null
  }
}
