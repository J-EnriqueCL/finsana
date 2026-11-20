import type { ReactNode } from 'react'
import { INDICADORES } from '../util/glosario'

/**
 * «¿Qué significa?»: la definición en lenguaje sencillo de un indicador, a un toque y plegada. Solo explica qué mide; no aconseja ni cambia ningún resultado.
 * Sin definición para esa clave no muestra nada.
 */
export function QueSignifica({ clave, resumen = '¿Qué significa?' }: { clave: string; resumen?: string }) {
  const d = INDICADORES[clave]
  if (!d) return null
  return (
    <details className="explicacion" data-explicacion={clave}>
      <summary>{resumen}</summary>
      <div className="explicacion-cuerpo">
        <p>
          <strong>{d.titulo}.</strong> {d.quees}
        </p>
        <p>{d.comoLeerlo}</p>
      </div>
    </details>
  )
}

/** Un pliegue «¿Por qué me dicen esto?» con el contenido que se le pase. */
export function PorQueMeLoDicen({ children }: { children: ReactNode }) {
  return (
    <details className="explicacion" data-explicacion="por-que">
      <summary>¿Por qué me dicen esto?</summary>
      <div className="explicacion-cuerpo">{children}</div>
    </details>
  )
}
