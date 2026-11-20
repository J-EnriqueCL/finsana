import { lazy, Suspense } from 'react'
import { Link } from 'react-router-dom'
import type { Analisis, AnalisisResumen } from '../api/tipos'
import { Etiqueta, Tarjeta } from '../diseno/componentes'
import { hayTendencia, tonoDeRiesgo, tonoDeSalud, type PuntoDeTendencia } from '../diseno/presentacion'
import { conPunto, etiqueta, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'
import { Cargando } from './ui'

const TendenciaDelMes = lazy(() => import('./TendenciaDelMes'))

type UltimoAnalisis = Pick<AnalisisResumen | Analisis, 'id' | 'creadoEn' | 'resultado'>

/**
 * Estado de salud: el ÚLTIMO análisis guardado del mes, tal como lo calculó el motor (puntaje, nivel). Solo lee; nunca genera un análisis.
 * Cada nivel lleva texto además del color.
 */
export function EstadoDeSalud({ mes, analisis }: { mes: string; analisis: UltimoAnalisis | null }) {
  if (!analisis) return null
  const { salud, riesgo } = analisis.resultado
  return (
    <Tarjeta titulo="Tu último análisis" clase="estado-salud" acciones={<Link to={`/analisis/${analisis.id}`}>Ver análisis</Link>}>
      <div className="estado-salud-fila" data-estado="salud">
        <div>
          <span className="cifra-clave-rotulo">Salud financiera</span>
          <span className="estado-salud-puntaje">
            {mostrarImporte(salud.puntaje)}
            <small> / 100</small>
          </span>
        </div>
        <Etiqueta tono={tonoDeSalud(salud.nivel)}>{etiqueta(salud.nivel)}</Etiqueta>
      </div>
      <div className="estado-salud-fila" data-estado="riesgo">
        <div>
          <span className="cifra-clave-rotulo">Riesgo financiero</span>
          <span className="estado-salud-puntaje">
            {mostrarImporte(riesgo.puntaje)}
            <small> / 100</small>
          </span>
        </div>
        <Etiqueta tono={tonoDeRiesgo(riesgo.nivel)}>{etiqueta(riesgo.nivel)}</Etiqueta>
      </div>
      <p className="nota">
        Análisis de {mostrarMes(mes)}, calculado el {conPunto(mostrarInstante(analisis.creadoEn))}
      </p>
    </Tarjeta>
  )
}

/** Tendencia de los últimos meses: gráfica y, siempre, la tabla con las mismas cifras en texto. */
export function TendenciaReciente({ puntos, titulo = 'Últimos meses' }: { puntos: PuntoDeTendencia[] | null; titulo?: string }) {
  if (!puntos || !hayTendencia(puntos)) return null
  return (
    <Tarjeta titulo={titulo} clase="tendencia">
      <Suspense fallback={<Cargando />}>
        <TendenciaDelMes puntos={puntos} />
      </Suspense>
      <details className="tabla-plegable" data-tabla="tendencia">
        <summary>Ver cifras</summary>
        <table className="tabla">
          <thead>
            <tr>
              <th>Mes</th>
              <th className="num">Ingresos</th>
              <th className="num">Salidas</th>
              <th className="num">Resultado</th>
            </tr>
          </thead>
          <tbody>
            {puntos.map((p) => (
              <tr key={p.mes}>
                <td>{mostrarMes(p.mes)}</td>
                <td className="num">{mostrarImporte(p.ingresos)}</td>
                <td className="num">{mostrarImporte(p.salidas)}</td>
                <td className="num">{mostrarImporte(p.resultado)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </Tarjeta>
  )
}
