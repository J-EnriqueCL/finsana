import { useState } from 'react'
import * as svc from './api/servicios'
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
