import { Link } from 'react-router-dom'
import { Bar, BarChart, CartesianGrid, Cell, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import * as svc from '../api/servicios'
import { Aviso, Cargando, CajaError, Dato, MostrarIndicador, SelectorMes, useCarga } from '../components/ui'
import { useMesSeleccionado } from '../hooks'
import { etiqueta, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'

/** Panel del mes: flujo de caja calculado por el servidor desde los movimientos, estado del periodo y último análisis. */
export function Resumen() {
  const { mes, setMes, errorContexto } = useMesSeleccionado()
  if (errorContexto) return <CajaError error={errorContexto} />
  if (!mes) return <Cargando />
  return <PanelMes mes={mes} alCambiarMes={setMes} />
}

function PanelMes({ mes, alCambiarMes }: { mes: string; alCambiarMes: (m: string) => void }) {
  const resumen = useCarga(() => svc.resumenPeriodo(mes), [mes])
  const periodo = useCarga(() => svc.periodo(mes), [mes])
  const ultimo = useCarga(() => svc.analisisDelPeriodo(mes, 0, 1), [mes])

  const r = resumen.datos
  const datosGrafica = (r?.porCategoria ?? []).map((c) => ({
    nombre: etiqueta(c.categoria),
    total: Number(c.total), // solo para dibujar; los importes mostrados salen de la cadena original
    tipo: c.tipo,
  }))

  return (
    <section>
      <div className="encabezado">
        <h1>Resumen de {mostrarMes(mes)}</h1>
        <SelectorMes valor={mes} alCambiar={alCambiarMes} />
      </div>

      {resumen.cargando && <Cargando />}
      <CajaError error={resumen.error} alReintentar={resumen.recargar} />

      {r && (
        <>
          <p className="chips">
            <span className={`chip ${r.estado === 'CERRADO' ? 'ok' : ''}`}>Periodo {etiqueta(r.estado).toLowerCase()}</span>
            {r.parcial && <span className="chip">Parcial: cifras hasta hoy</span>}
            <span className="chip">{r.cantidadMovimientos} movimientos</span>
          </p>

          <div className="rejilla">
            <Dato etiqueta="Ingresos netos" valor={mostrarImporte(r.ingresosNetos)} />
            <Dato etiqueta="Gastos de consumo" valor={mostrarImporte(r.gastosConsumo)} />
            <Dato etiqueta="Pagos de deuda reales" valor={mostrarImporte(r.pagosDeudaReales)} />
            <Dato etiqueta="Egresos totales" valor={mostrarImporte(r.egresosTotales)} />
            <Dato
              etiqueta="Excedente"
              valor={mostrarImporte(r.excedente)}
              destacado={Number(r.excedente) < 0 ? 'negativo' : 'positivo'}
            />
            <Dato
              etiqueta="Tasa de excedente"
              valor={<MostrarIndicador valor={r.tasaExcedente.valor} motivo={r.tasaExcedente.motivo} mensaje={r.tasaExcedente.mensaje} sufijo=" %" />}
            />
          </div>
          <p className="nota">
            Egresos totales = gastos de consumo + pagos de deuda reales. Excedente = ingresos netos − egresos totales. La tasa es un
            flujo de caja del periodo, no ahorro contable ni saldo bancario.
          </p>

          {datosGrafica.length > 0 ? (
            <div className="tarjeta">
              <h2>Por categoría</h2>
              <div className="grafica" role="img" aria-label="Totales por categoría del mes">
                <ResponsiveContainer width="100%" height={260}>
                  <BarChart data={datosGrafica} margin={{ top: 8, right: 8, bottom: 8, left: 0 }}>
                    <CartesianGrid strokeDasharray="3 3" />
                    <XAxis dataKey="nombre" interval={0} angle={-30} textAnchor="end" height={70} tick={{ fontSize: 11 }} />
                    <YAxis tick={{ fontSize: 11 }} width={60} />
                    <Tooltip formatter={(v) => mostrarImporte(String(v))} />
                    <Bar dataKey="total">
                      {datosGrafica.map((d, i) => (
                        <Cell key={i} fill={d.tipo === 'INGRESO' ? '#0f766e' : '#b45309'} />
                      ))}
                    </Bar>
                  </BarChart>
                </ResponsiveContainer>
              </div>
              <table className="tabla">
                <thead>
                  <tr>
                    <th>Categoría</th>
                    <th>Tipo</th>
                    <th className="num">Total</th>
                  </tr>
                </thead>
                <tbody>
                  {r.porCategoria.map((c) => (
                    <tr key={c.categoria}>
                      <td>
                        {etiqueta(c.categoria)} {c.esencial && <small>(esencial)</small>}
                      </td>
                      <td>{etiqueta(c.tipo)}</td>
                      <td className="num">{mostrarImporte(c.total)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <Aviso>Este mes aún no tiene movimientos. <Link to="/movimientos">Registra el primero</Link>.</Aviso>
          )}
        </>
      )}

      <div className="tarjeta">
        <h2>Periodo y análisis</h2>
        {periodo.datos && (
          <p>
            Estado: <strong>{etiqueta(periodo.datos.estado)}</strong>.{' '}
            {periodo.datos.suficiencia.suficiente
              ? 'Tiene lo necesario para un análisis definitivo.'
              : 'Aún no tiene lo necesario para un análisis definitivo:'}
          </p>
        )}
        {periodo.datos && !periodo.datos.suficiencia.suficiente && (
          <ul>
            {periodo.datos.suficiencia.motivos.map((m) => (
              <li key={m.codigo}>{m.mensaje}</li>
            ))}
          </ul>
        )}
        <CajaError error={periodo.error} />
        {ultimo.datos && ultimo.datos.elementos.length > 0 ? (
          <p>
            Último análisis: salud <strong>{mostrarImporte(ultimo.datos.elementos[0].resultado.salud.puntaje)}</strong> (
            {etiqueta(ultimo.datos.elementos[0].resultado.salud.nivel)}), riesgo{' '}
            <strong>{mostrarImporte(ultimo.datos.elementos[0].resultado.riesgo.puntaje)}</strong> (
            {etiqueta(ultimo.datos.elementos[0].resultado.riesgo.nivel)}), calculado el {mostrarInstante(ultimo.datos.elementos[0].creadoEn)}.{' '}
            <Link to={`/analisis/${ultimo.datos.elementos[0].id}`}>Ver detalle</Link>
          </p>
        ) : (
          !ultimo.cargando && <p>Este mes no tiene análisis. <Link to="/analisis">Ir a análisis</Link>.</p>
        )}
        <p className="acciones">
          <Link className="boton secundario" to="/periodos">Cerrar mes y saldos</Link>
          <Link className="boton secundario" to="/analisis">Análisis difuso</Link>
        </p>
      </div>
    </section>
  )
}
