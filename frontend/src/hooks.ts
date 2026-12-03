import { useMemo, useState } from 'react'
import * as svc from './api/servicios'
import { leerCapacidades } from './api/capacidades'
import type { Perfil } from './api/tipos'
import { useCarga } from './components/ui'
import { mesDe } from './util/formato'

/** Mes seleccionado en una pantalla. Por defecto, el mes de la fecha de negocio del servidor (`GET /contexto`). Solo en memoria. */
export function useMesSeleccionado() {
  const contexto = useCarga(() => svc.contexto(), [])
  const [elegido, setElegido] = useState<string | null>(null)
  const porDefecto = contexto.datos ? mesDe(contexto.datos.fechaNegocio) : null
  return {
    mes: elegido ?? porDefecto,
    setMes: setElegido,
    fechaNegocio: contexto.datos?.fechaNegocio ?? null,
    errorContexto: contexto.error,
    cargandoContexto: contexto.cargando,
  }
}

export function useCatalogo() {
  return useCarga(() => svc.catalogo(), [])
}

/**
 * El perfil que condiciona los accesos (B4a, docs/personalizacion.md §11). SOLO con la capacidad de personalización: sin ella no consulta nada
 * (devuelve `perfil: null` al instante) y las pantallas se comportan como siempre. Con ella, `cargando` es verdadero hasta conocerlo, y si no se
 * puede leer el perfil se asume que no hay: todo habilitado, como siempre.
 */
export function usePerfilPersonalizado() {
  const conCapacidad = useMemo(() => leerCapacidades().personalizacion, [])
  const consulta = useCarga(() => (conCapacidad ? svc.perfil() : Promise.resolve(null)), [])
  const perfil: Perfil | null = conCapacidad ? (consulta.datos?.perfil ?? null) : null
  return { conCapacidad, cargando: conCapacidad && consulta.cargando, perfil, recargar: consulta.recargar }
}
