import * as svc from '../api/servicios'
import type { Perfil } from '../api/tipos'
import { Tarjeta } from '../diseno/componentes'
import { panoramaDe, type FilaDelPanorama, type Panorama } from '../diseno/presentacion'
import { useTendenciaMensual } from '../diseno/useTendencia'
import { useMesSeleccionado } from '../hooks'
import { esNegativo } from '../util/inicio'
import { mostrarImporte } from '../util/formato'
import { TendenciaReciente } from './BloquesDeInicio'
import { Cargando, useCarga } from './ui'

function Barras({ filas, clase }: { filas: FilaDelPanorama[]; clase: string }) {
  return (
    <ul className={`barras ${clase}`}>
      {filas.map((f) => (
        <li key={f.clave} data-fila={f.clave} className={f.clave === 'activosTotales' || f.clave === 'pasivosTotales' ? 'total' : undefined}>
          <span className="barras-rotulo">{f.rotulo}</span>
          <span className="barras-valor">{mostrarImporte(f.valor)}</span>
          <span className="barras-pista" aria-hidden="true">
            <i className={f.tipo} style={{ width: `${f.ancho}%` }} />
          </span>
        </li>
      ))}
    </ul>
  )
}

/**
 * Presentación pura del panorama: lo que tienes, lo que debes y el patrimonio, con las cifras de la posición que entrega la capa de datos. Cada barra lleva
 * su cifra en texto; el ancho solo ayuda a comparar.
 */
export function PanoramaVista({ panorama }: { panorama: Panorama }) {
  if (panorama.vacio) {
    return (
      <Tarjeta titulo="Tu panorama de hoy" clase="panorama">
        <p className="estado" data-panorama="vacio">
          Cuando registres tus activos y deudas, aquí verás de un vistazo lo que tienes, lo que debes y tu patrimonio.
        </p>
      </Tarjeta>
    )
  }
  return (
    <Tarjeta titulo="Tu panorama de hoy" clase="panorama">
      <p className="panorama-patrimonio">
        <span className="cifra-clave-rotulo">Patrimonio</span>
        <span className={`panorama-cifra ${esNegativo(panorama.patrimonio) ? 'negativo' : ''}`}>{mostrarImporte(panorama.patrimonio)}</span>
      </p>
      <h3>Lo que tienes</h3>
      <Barras filas={panorama.activos} clase="activos" />
      {panorama.reservaDentroDelDinero && (
        <p className="nota">Dentro del dinero hay {mostrarImporte(panorama.reservaDentroDelDinero)} marcados como reserva de emergencia.</p>
      )}
      <h3>Lo que debes</h3>
      <Barras filas={panorama.pasivos} clase="pasivos" />
      <p className="nota">Son tus saldos de hoy, registrados por ti. Los activos totales incluyen también otros bienes que hayas registrado.</p>
    </Tarjeta>
  )
}

/** Lee la posición de hoy (solo lectura) y la presenta. Si no se puede leer, no muestra nada: «Mis cuentas» sigue funcionando igual. */
export function PanoramaDeCuentas({ perfil, version = 0 }: { perfil: Perfil | null; version?: number }) {
  const { mes } = useMesSeleccionado()
  const posicion = useCarga(async () => (mes ? (await svc.saldosSugeridos(mes)).posicion : null), [mes, version])
  if (posicion.cargando && !posicion.datos) return <Cargando />
  if (!posicion.datos) return null
  return <PanoramaVista panorama={panoramaDe(posicion.datos, { inversiones: perfil?.moduloInversiones ?? true, deudas: perfil?.moduloDeudas ?? true })} />
}

/** Ingresos contra salidas de los últimos meses, de lo que ya entrega la capa de datos. Aparece cuando hay al menos dos meses con movimientos. */
export function IngresosContraGastos() {
  const { mes } = useMesSeleccionado()
  const tendencia = useTendenciaMensual(mes)
  return <TendenciaReciente puntos={tendencia.datos} titulo="Ingresos contra gastos por mes" />
}
