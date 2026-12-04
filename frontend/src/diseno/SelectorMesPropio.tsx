import { mesAnterior, mostrarMes } from '../util/formato'
import { mesSiguiente, mesesElegibles, mesDeHoy } from './meses'

const conMayuscula = (t: string) => t.charAt(0).toUpperCase() + t.slice(1)

/**
 * Selector de mes propio (rediseño §7.2): en español (el control del sistema salía en inglés) y con flechas. La lista conserva la etiqueta «Mes» para los
 * lectores de pantalla. No deja avanzar más allá del mes actual (salvo que ya esté elegido).
 */
export function SelectorMesPropio({ valor, alCambiar, hoy = mesDeHoy() }: { valor: string; alCambiar: (mes: string) => void; hoy?: string }) {
  const meses = mesesElegibles(valor, hoy)
  const siguiente = mesSiguiente(valor)
  return (
    <div className="selector-mes">
      <button type="button" className="secundario" aria-label="Mes anterior" onClick={() => alCambiar(mesAnterior(valor))}>
        ‹
      </button>
      <label>
        <span className="solo-lectores">Mes</span>
        <select value={valor} onChange={(e) => alCambiar(e.target.value)}>
          {meses.map((m) => (
            <option key={m} value={m}>
              {conMayuscula(mostrarMes(m))}
            </option>
          ))}
        </select>
      </label>
      <button type="button" className="secundario" aria-label="Mes siguiente" disabled={siguiente > hoy} onClick={() => alCambiar(siguiente)}>
        ›
      </button>
    </div>
  )
}
