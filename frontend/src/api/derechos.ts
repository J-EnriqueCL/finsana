import { get, post } from './http'

/**
 * Derecho a crear análisis nuevos, compra y restauración (alcance B, S8 y S9). Rutas que existen SOLO en la variante comercial (capacidad `derechos`); sin ella,
 * nada de esto se usa. El derecho solo gobierna crear análisis nuevos con el motor: ver, editar y exportar lo ya creado nunca depende de él.
 */

export type MotivoDerecho = 'VIGENTE' | 'SIN_DERECHO' | 'VENCIDO' | 'SIN_CONFIRMAR' | 'REEMBOLSADO' | 'SUSPENDIDO' | 'RELOJ_ATRASADO' | 'EN_REVISION'
export type TipoCompra = 'COMPRA_INICIAL' | 'SUSCRIPCION'
export type FaseCompra = 'INACTIVO' | 'ESPERANDO_PLAY' | 'VERIFICANDO' | 'COMPLETADA' | 'PROVISIONAL' | 'PENDIENTE' | 'CANCELADA' | 'RECHAZADA' | 'ERROR'

export interface EstadoDerecho {
  vigente: boolean
  motivo: MotivoDerecho
  vigenteHasta: string | null
  fuente: TipoCompra | null
  ultimaConfirmacion: string | null
  requiereConfirmar: boolean
  compra: { fase: FaseCompra; codigo: string | null }
  /** Precios localizados de Google Play (`null` si no se pudieron consultar). */
  productos: Array<{ tipo: TipoCompra; precio: string | null }>
  /** Si toca mostrar la oferta de compra (sin derecho y sin «Más tarde» vigente). */
  ofertaPendiente: boolean
}

/** Mientras Google Play o el servicio trabajan, hay que seguir consultando. */
export const compraEnCurso = (fase: FaseCompra) => fase === 'ESPERANDO_PLAY' || fase === 'VERIFICANDO'

export const estadoDerecho = () => get<EstadoDerecho>('/derecho')

/** Consulta el derecho SOLO si hay capacidad; sin ella no se llama a nadie y se devuelve `null` (todo queda inactivo). `consulta` se inyecta en las pruebas. */
export const consultarSiHayCapacidad = (conCapacidad: boolean, consulta: () => Promise<EstadoDerecho> = estadoDerecho): Promise<EstadoDerecho | null> =>
  conCapacidad ? consulta() : Promise.resolve(null)
export const comprar = (tipo: TipoCompra) => post<{ compra: EstadoDerecho['compra'] }>('/derecho/comprar', { tipo })
export const restaurar = () => post<{ compra: EstadoDerecho['compra'] }>('/derecho/restaurar')
/** «Más tarde» de la oferta: no vuelve en una semana y no se pierde nada. */
export const posponerOferta = () => post<void>('/derecho/oferta/posponer')

/**
 * Borra la cuenta de FinSana (criterio 20): el servicio elimina la cuenta de Supabase y su derecho, y la app cierra la sesión. `borrarDatosLocales` es una elección
 * EXPLÍCITA de la persona (nunca por omisión): solo con `true` se borran también los datos financieros de este teléfono. NO cancela la suscripción de Google Play.
 */
export const borrarCuenta = (borrarDatosLocales: boolean) =>
  post<{ borrada: boolean; datosLocales: 'BORRADOS' | 'CONSERVADOS' }>('/cuenta/borrar', { confirmar: true, borrarDatosLocales })
