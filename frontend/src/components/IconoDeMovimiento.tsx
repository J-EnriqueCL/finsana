import { colorDeMovimiento } from '../diseno/pastel'
import { IconoIngreso, IconoSalida } from './Iconos'

/**
 * El círculo con el icono de un movimiento. Los ingresos llevan el verde de siempre; los gastos, el color de su categoría (el mismo de la dona), y los pagos de
 * deuda, el suyo. Es decorativo: el nombre y el importe van escritos al lado.
 */
export function IconoDeMovimiento({ m, clase }: { m: { tipo: string; categoria: string | null }; clase: 'fila-icono' | 'reciente-icono' }) {
  if (m.tipo === 'INGRESO') {
    return (
      <span className={`${clase} ingreso`}>
        <IconoIngreso />
      </span>
    )
  }
  const color = colorDeMovimiento(m.tipo, m.categoria)
  return (
    <span className={`${clase} cat`} style={{ ['--cat' as string]: `var(--c-${color})` }}>
      <IconoSalida />
    </span>
  )
}
