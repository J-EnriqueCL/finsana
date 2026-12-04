import { useEffect, useState, type ReactNode } from 'react'
import { ApiError, CODIGO_RED, CODIGO_TIMEOUT } from '../api/http'
import { mostrarImporte } from '../util/formato'
import { tieneCapacidad } from '../api/capacidades'
import { SelectorMesPropio } from '../diseno/SelectorMesPropio'

/** Convierte cualquier error en un ApiError (para mostrarlo de forma uniforme). */
export function aApiError(e: unknown): ApiError {
  return e instanceof ApiError ? e : new ApiError(0, 'DESCONOCIDO', 'Ocurrió un error inesperado.')
}

export interface EstadoCarga<T> {
  datos: T | null
  error: ApiError | null
  cargando: boolean
  recargar: () => void
}

/** Carga datos al montar y cuando cambian las dependencias. Los datos solo viven en memoria. */
export function useCarga<T>(cargador: () => Promise<T>, dependencias: unknown[]): EstadoCarga<T> {
  const [estado, setEstado] = useState<{ datos: T | null; error: ApiError | null; cargando: boolean }>({
    datos: null,
    error: null,
    cargando: true,
  })
  const [version, setVersion] = useState(0)

  useEffect(() => {
    let vigente = true
    setEstado((e) => ({ ...e, cargando: true, error: null }))
    cargador()
      .then((datos) => vigente && setEstado({ datos, error: null, cargando: false }))
      .catch((e) => vigente && setEstado({ datos: null, error: aApiError(e), cargando: false }))
    return () => {
      vigente = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...dependencias, version])

  return { ...estado, recargar: () => setVersion((v) => v + 1) }
}

export function Cargando({ texto = 'Cargando…' }: { texto?: string }) {
  return (
    <p className="estado" role="status">
      {texto}
    </p>
  )
}

/** Mensaje de error de la API: texto legible + detalles por campo. Cubre los tres estados de red de docs/frontend-pwa.md §6. */
export function CajaError({ error, alReintentar }: { error: ApiError | null; alReintentar?: () => void }) {
  if (!error) return null
  const sinConexion = error.codigo === CODIGO_RED || error.codigo === CODIGO_TIMEOUT
  return (
    <div className="caja error" role="alert">
      <strong>{sinConexion ? 'Sin conexión con el servidor' : 'No se pudo completar la operación'}</strong>
      <p>{error.message}</p>
      {error.detalles.length > 0 && (
        <ul>
          {error.detalles.map((d, i) => (
            <li key={i}>
              {d.campo ? <code>{d.campo}</code> : null} {d.mensaje}
            </li>
          ))}
        </ul>
      )}
      {alReintentar && (
        <button type="button" className="secundario" onClick={alReintentar}>
          Reintentar
        </button>
      )}
    </div>
  )
}

export function Aviso({ children, tono = 'info' }: { children: ReactNode; tono?: 'info' | 'ok' | 'alerta' }) {
  return <div className={`caja ${tono}`}>{children}</div>
}

export function Campo({ etiqueta, ayuda, children }: { etiqueta: string; ayuda?: string; children: ReactNode }) {
  return (
    <label className="campo">
      <span>{etiqueta}</span>
      {children}
      {ayuda && <small>{ayuda}</small>}
    </label>
  )
}

export function Dato({ etiqueta, valor, destacado }: { etiqueta: string; valor: ReactNode; destacado?: 'positivo' | 'negativo' }) {
  return (
    <div className={`dato ${destacado ?? ''}`}>
      <span className="dato-etiqueta">{etiqueta}</span>
      <span className="dato-valor">{valor}</span>
    </div>
  )
}

/** Importe con signo para el excedente: rojo si es negativo. */
export function Importe({ valor }: { valor: string | null }) {
  return <>{mostrarImporte(valor)}</>
}

/** Indicador que sabe decir por qué no se puede calcular (nunca se muestra 0 en su lugar). */
export function MostrarIndicador({ valor, motivo, mensaje, sufijo = '' }: { valor: string | null; motivo?: string | null; mensaje?: string | null; sufijo?: string }) {
  if (valor === null) return <span title={motivo ?? undefined}>No calculable{mensaje ? ` — ${mensaje}` : ''}</span>
  return <>{mostrarImporte(valor)}{sufijo}</>
}

/** Estado de conexión: la aplicación no funciona sin red (no hay operaciones offline). */
export function useEnLinea(): boolean {
  const [enLinea, setEnLinea] = useState(typeof navigator === 'undefined' ? true : navigator.onLine)
  useEffect(() => {
    const alta = () => setEnLinea(true)
    const baja = () => setEnLinea(false)
    window.addEventListener('online', alta)
    window.addEventListener('offline', baja)
    return () => {
      window.removeEventListener('online', alta)
      window.removeEventListener('offline', baja)
    }
  }, [])
  return enLinea
}

export function SelectorMes({ valor, alCambiar }: { valor: string; alCambiar: (mes: string) => void }) {
  if (tieneCapacidad('disenoNuevo')) return <SelectorMesPropio valor={valor} alCambiar={alCambiar} />
  return (
    <label className="campo en-linea">
      <span>Mes</span>
      <input type="month" value={valor} onChange={(e) => e.target.value && alCambiar(e.target.value)} />
    </label>
  )
}
