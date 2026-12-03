import { lazy, Suspense, useMemo } from 'react'
import * as svc from '../api/servicios'
import type { Perfil } from '../api/tipos'
import { Tarjeta } from '../diseno/componentes'
import { pastelDelPanorama, pastelDelPanoramaDeDeudas, type Pastel } from '../diseno/pastel'
import { panoramaDe, type FilaDelPanorama, type Panorama } from '../diseno/presentacion'
import { useTendenciaMensual } from '../diseno/useTendencia'
import { useMesSeleccionado } from '../hooks'
import { esNegativo } from '../util/inicio'
import { mostrarImporte } from '../util/formato'
import { TendenciaReciente } from './BloquesDeInicio'
import { Cargando, useCarga } from './ui'
import { TEXTOS_DE_ACTIVOS, TEXTOS_DE_DEUDAS } from './DonaDePorciones'

const DonaDePorciones = lazy(() => import('./DonaDePorciones'))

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
 * su cifra en texto; el ancho solo ayuda a comparar. «Lo que tienes» es una dona por tipo de activo (P4) y «Lo que debes» una dona por tipo de deuda más «Otros
 * pasivos» (P5), cada una cuando hay una que cuadra con el total de la capa de datos; si no, las barras de siempre.
 */
export function PanoramaVista({ panorama, pastelActivos = null, pastelDeudas = null }: { panorama: Panorama; pastelActivos?: Pastel | null; pastelDeudas?: Pastel | null }) {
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
      {pastelActivos ? (
        <Suspense fallback={<Cargando />}>
          <DonaDePorciones pastel={pastelActivos} textos={TEXTOS_DE_ACTIVOS} />
        </Suspense>
      ) : (
        <Barras filas={panorama.activos} clase="activos" />
      )}
      {panorama.reservaDentroDelDinero && (
        <p className="nota">Dentro del dinero hay {mostrarImporte(panorama.reservaDentroDelDinero)} marcados como reserva de emergencia.</p>
      )}
      <h3>Lo que debes</h3>
      {pastelDeudas ? (
        <Suspense fallback={<Cargando />}>
          <DonaDePorciones pastel={pastelDeudas} textos={TEXTOS_DE_DEUDAS} />
        </Suspense>
      ) : (
        <Barras filas={panorama.pasivos} clase="pasivos" />
      )}
      <p className="nota">Son tus saldos de hoy, registrados por ti. Los activos totales incluyen también otros bienes que hayas registrado.</p>
    </Tarjeta>
  )
}

/** Lee la posición de hoy (solo lectura) y la presenta. Si no se puede leer, no muestra nada: «Mis cuentas» sigue funcionando igual. */
export function PanoramaDeCuentas({ perfil, version = 0 }: { perfil: Perfil | null; version?: number }) {
  const { mes } = useMesSeleccionado()
  const posicion = useCarga(async () => (mes ? (await svc.saldosSugeridos(mes)).posicion : null), [mes, version])
  // La LISTA de activos (no los saldos declarados): se lee solo para la dona. Si no se puede leer, quedan las barras de siempre.
  const inversiones = perfil?.moduloInversiones ?? true
  const activos = useCarga(() => (inversiones ? svc.activos() : Promise.resolve(null)), [version, inversiones]) // con Inversiones apagado no se pide nada de más
  const pastelActivos = useMemo(
    () => pastelDelPanorama(activos.datos, posicion.datos?.activosTotales ?? null, inversiones),
    [inversiones, posicion.datos, activos.datos],
  )
  // Las LISTAS de deudas activas y de pasivos (no los saldos declarados): se leen solo para la dona de deudas, y con Deudas apagado no se pide nada de más.
  const deudasActivas = perfil?.moduloDeudas ?? true
  const deudas = useCarga(() => (deudasActivas ? svc.deudas(true) : Promise.resolve(null)), [version, deudasActivas])
  const pasivos = useCarga(() => (deudasActivas ? svc.pasivos() : Promise.resolve(null)), [version, deudasActivas])
  const pastelDeudas = useMemo(
    () => pastelDelPanoramaDeDeudas(deudas.datos, pasivos.datos, posicion.datos?.pasivosTotales ?? null, deudasActivas),
    [deudasActivas, posicion.datos, deudas.datos, pasivos.datos],
  )
  // Se espera también a las listas (si hacen falta) para no pasar de barras a dona con un salto.
  const faltaLista = (inversiones && activos.cargando && !activos.datos) || (deudasActivas && ((deudas.cargando && !deudas.datos) || (pasivos.cargando && !pasivos.datos)))
  if ((posicion.cargando && !posicion.datos) || faltaLista) return <Cargando />
  if (!posicion.datos) return null
  return (
    <PanoramaVista
      panorama={panoramaDe(posicion.datos, { inversiones, deudas: deudasActivas })}
      pastelActivos={pastelActivos}
      pastelDeudas={pastelDeudas}
    />
  )
}

/** Ingresos contra salidas de los últimos meses, de lo que ya entrega la capa de datos. Aparece cuando hay al menos dos meses con movimientos. */
export function IngresosContraGastos() {
  const { mes } = useMesSeleccionado()
  const tendencia = useTendenciaMensual(mes)
  return <TendenciaReciente puntos={tendencia.datos} titulo="Ingresos contra gastos por mes" />
}
