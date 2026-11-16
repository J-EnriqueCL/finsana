import type { BorradorPerfil, ModuloPerfil, Perfil } from '../api/tipos'

/**
 * Reglas del perfil en el cliente (las mismas que aplica el núcleo; el servidor es quien decide). El perfil solo cambia qué se muestra
 * y en qué orden: nunca una fórmula, un resultado ni una recomendación. Sin perfil guardado, la app se comporta como siempre.
 */

/** Punto de partida del formulario cuando no hay perfil. NO se guarda nada hasta que la persona pulsa «Guardar». */
export const BORRADOR_INICIAL: BorradorPerfil = {
  enfoque: 'COMPLETO',
  vista: 'DETALLADA',
  explicacion: 'VARIAS_OPCIONES',
  moduloGastos: true,
  moduloDeudas: true,
  moduloReserva: true,
  moduloInversiones: false,
  moduloAnalisis: true,
}

export const aBorrador = (p: Perfil): BorradorPerfil => ({
  enfoque: p.enfoque,
  vista: p.vista,
  explicacion: p.explicacion,
  moduloGastos: p.moduloGastos,
  moduloDeudas: p.moduloDeudas,
  moduloReserva: p.moduloReserva,
  moduloInversiones: p.moduloInversiones,
  moduloAnalisis: p.moduloAnalisis,
})

export const NOMBRE_MODULO: Record<ModuloPerfil, string> = {
  moduloGastos: 'Gastos y movimientos',
  moduloDeudas: 'Deudas',
  moduloReserva: 'Reserva para emergencias',
  moduloInversiones: 'Inversiones',
  moduloAnalisis: 'Análisis de mi situación',
}

export interface CambioModulo {
  borrador: BorradorPerfil
  /** Lo que la persona debe saber que pasó además de lo que pidió; `null` si fue solo el cambio pedido. */
  aviso: string | null
}

/**
 * Activa o desactiva un módulo respetando las reglas:
 * - Gastos y movimientos no se puede desactivar.
 * - Activar el análisis activa también Deudas y Reserva (y se avisa).
 * - Desactivar Deudas o Reserva desactiva el análisis, que las necesita (y se avisa).
 */
export function cambiarModulo(b: BorradorPerfil, modulo: ModuloPerfil, activo: boolean): CambioModulo {
  if (modulo === 'moduloGastos') return { borrador: { ...b, moduloGastos: true }, aviso: 'Gastos y movimientos siempre está activo: es la base de la app.' }
  if (modulo === 'moduloAnalisis' && activo) {
    const tambien = [!b.moduloDeudas && 'Deudas', !b.moduloReserva && 'Reserva para emergencias'].filter(Boolean) as string[]
    return {
      borrador: { ...b, moduloAnalisis: true, moduloDeudas: true, moduloReserva: true },
      aviso: tambien.length > 0 ? `Análisis de mi situación necesita ${tambien.join(' y ')}: también se ${tambien.length > 1 ? 'activarán' : 'activará'}.` : null,
    }
  }
  if ((modulo === 'moduloDeudas' || modulo === 'moduloReserva') && !activo && b.moduloAnalisis) {
    return {
      borrador: { ...b, [modulo]: false, moduloAnalisis: false },
      aviso: `Análisis de mi situación necesita ${NOMBRE_MODULO[modulo]}: también se desactivará.`,
    }
  }
  return { borrador: { ...b, [modulo]: activo }, aviso: null }
}

export type EstadoModulo = 'ACTIVO' | 'ACTIVO_SIN_DATOS' | 'DESACTIVADO' | 'DESACTIVADO_CON_DATOS'

/** «Módulo desactivado» y «no hay datos» son cosas distintas; y un módulo apagado con datos no esconde que existen. */
export function estadoModulo(activo: boolean, hayDatos: boolean): EstadoModulo {
  if (activo) return hayDatos ? 'ACTIVO' : 'ACTIVO_SIN_DATOS'
  return hayDatos ? 'DESACTIVADO_CON_DATOS' : 'DESACTIVADO'
}

export interface AccesoAnalisis {
  disponible: boolean
  /** Por qué no está disponible (solo si `disponible` es falso). */
  explicacion: string | null
}

/**
 * Acceso a «Análisis de mi situación». Sin perfil: disponible, como siempre. Con perfil: necesita el módulo, Deudas y Reserva.
 * Nunca desaparece: si no está disponible se explica y se ofrece activar lo que falta.
 */
export function accesoAnalisis(perfil: Perfil | null): AccesoAnalisis {
  if (!perfil) return { disponible: true, explicacion: null }
  const faltan = [!perfil.moduloDeudas && 'Deudas', !perfil.moduloReserva && 'Reserva para emergencias'].filter(Boolean) as string[]
  if (faltan.length > 0) {
    return { disponible: false, explicacion: `Necesita que ${faltan.join(' y ')} ${faltan.length > 1 ? 'estén activas' : 'esté activa'} en tu perfil.` }
  }
  if (!perfil.moduloAnalisis) return { disponible: false, explicacion: 'Está desactivado en tu perfil.' }
  return { disponible: true, explicacion: null }
}
