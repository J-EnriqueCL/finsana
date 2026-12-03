import * as svc from '../api/servicios'
import { porcentajeAceptadas, type ContadoresDeSugerencia } from '../util/usoDeSugerencia'
import { CajaError, Cargando, useCarga } from './ui'

/** Alcance D (P3 opción A): los números de la sugerencia de categoría, a la vista en «Mi perfil». Solo existe con la capacidad `sugerencia`. */
export function UsoDeSugerencias() {
  const uso = useCarga(svc.usoDeSugerencia, [])
  if (uso.cargando) return <Cargando />
  if (uso.error || !uso.datos) return <CajaError error={uso.error} alReintentar={uso.recargar} />
  return <TarjetaDeSugerencias contadores={uso.datos} />
}

export function TarjetaDeSugerencias({ contadores }: { contadores: ContadoresDeSugerencia }) {
  const porcentaje = porcentajeAceptadas(contadores)
  return (
    <div className="tarjeta uso-sugerencias">
      <h2>Sugerencias de categoría</h2>
      <ul>
        <li>Movimientos nuevos con concepto: {contadores.conConcepto}</li>
        <li>Sugerencias mostradas: {contadores.mostradas}</li>
        <li>Sugerencias aceptadas: {contadores.aceptadas}</li>
        <li>Aceptadas por cada movimiento con concepto: {porcentaje === null ? 'todavía no hay datos' : `${porcentaje} %`}</li>
      </ul>
      <p>
        <small>Son solo números guardados en este teléfono: no se guarda el texto de ningún concepto.</small>
      </p>
    </div>
  )
}
