import * as svc from '../api/servicios'
import { porcentajeAceptadas, type ContadoresDeSugerencia } from '../util/usoDeSugerencia'
import { CajaError, Cargando, useCarga } from './ui'

/** Alcance D (P3 opción A): los números de la sugerencia de categoría, a la vista en «Mi perfil». Solo existe con la capacidad `sugerencia`. */
export function UsoDeSugerencias({ visual = false }: { visual?: boolean }) {
  const uso = useCarga(svc.usoDeSugerencia, [])
  if (uso.cargando) return <Cargando />
  if (uso.error || !uso.datos) return <CajaError error={uso.error} alReintentar={uso.recargar} />
  return <TarjetaDeSugerencias contadores={uso.datos} visual={visual} />
}

export function TarjetaDeSugerencias({ contadores, visual = false }: { contadores: ContadoresDeSugerencia; visual?: boolean }) {
  const porcentaje = porcentajeAceptadas(contadores)
  const soloNumeros = (
    <p>
      <small>Son solo números guardados en este teléfono: no se guarda el texto de ningún concepto.</small>
    </p>
  )
  if (visual) {
    // Rediseño (solo `prueba`): los mismos tres números, en grande, y la barra solo si hay con qué calcularla (sin datos no es 0 %).
    const cifras: ReadonlyArray<readonly [string, string, number]> = [
      ['conConcepto', 'Movimientos nuevos con concepto', contadores.conConcepto],
      ['mostradas', 'Sugerencias mostradas', contadores.mostradas],
      ['aceptadas', 'Sugerencias aceptadas', contadores.aceptadas],
    ]
    return (
      <div className="tarjeta uso-sugerencias visual">
        <h2>Sugerencias de categoría</h2>
        <dl className="contadores">
          {cifras.map(([clave, rotulo, n]) => (
            <div key={clave} data-contador={clave}>
              <dt>{rotulo}</dt>
              <dd>{n}</dd>
            </div>
          ))}
        </dl>
        {porcentaje === null ? (
          <p data-sin-datos>Aún no hay datos</p>
        ) : (
          <>
            <p data-porcentaje>
              Aceptadas por cada movimiento con concepto: <strong>{porcentaje} %</strong>
            </p>
            <span className="progreso-barra" aria-hidden="true">
              <span style={{ width: `${Math.min(100, porcentaje)}%` }} />
            </span>
          </>
        )}
        {soloNumeros}
      </div>
    )
  }
  return (
    <div className="tarjeta uso-sugerencias">
      <h2>Sugerencias de categoría</h2>
      <ul>
        <li>Movimientos nuevos con concepto: {contadores.conConcepto}</li>
        <li>Sugerencias mostradas: {contadores.mostradas}</li>
        <li>Sugerencias aceptadas: {contadores.aceptadas}</li>
        <li>Aceptadas por cada movimiento con concepto: {porcentaje === null ? 'todavía no hay datos' : `${porcentaje} %`}</li>
      </ul>
      {soloNumeros}
    </div>
  )
}
