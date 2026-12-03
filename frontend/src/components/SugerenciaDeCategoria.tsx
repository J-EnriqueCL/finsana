import { etiqueta } from '../util/formato'

/**
 * Alcance D (docs/propuesta-alcance-d.md, P2 opción A): la sugerencia aparece bajo «Concepto» y la categoría NUNCA cambia sin un toque en «Usar».
 * Si la categoría elegida ya es la sugerida, la línea sigue visible y el botón queda desactivado.
 */
export function SugerenciaDeCategoria(props: { sugerida: string; elegida: string; alUsar: (codigo: string) => void }) {
  return (
    <p className="sugerencia-categoria">
      <span>Sugerido: {etiqueta(props.sugerida)}</span>
      <button type="button" className="secundario" disabled={props.elegida === props.sugerida} onClick={() => props.alUsar(props.sugerida)}>
        Usar
      </button>
    </p>
  )
}
