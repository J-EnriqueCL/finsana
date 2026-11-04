import { Link, useParams } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { Analisis } from '../api/tipos'
import { Aviso, Cargando, CajaError, Dato, MostrarIndicador, useCarga } from '../components/ui'
import { etiqueta, mostrarFecha, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'

export function AnalisisDetalle() {
  const { id } = useParams()
  const numero = Number(id)
  const analisis = useCarga(() => svc.analisis(numero), [numero])

  if (!Number.isInteger(numero) || numero <= 0) return <p className="estado">Identificador de análisis no válido.</p>
  return (
    <section>
      <p>
        <Link to="/analisis">← Volver a análisis</Link>
      </p>
      {analisis.cargando && <Cargando />}
      <CajaError error={analisis.error} alReintentar={analisis.recargar} />
      {analisis.error?.estado === 404 && <p className="caja info">Ese análisis no existe.</p>}
      {analisis.datos && <Contenido a={analisis.datos} />}
    </section>
  )
}

function Medidor({ titulo, puntaje, nivel, inverso }: { titulo: string; puntaje: string; nivel: string; inverso?: boolean }) {
  const n = Math.max(0, Math.min(100, Number(puntaje)))
  return (
    <div className="tarjeta medidor">
      <h2>{titulo}</h2>
      <p className="puntaje">
        {mostrarImporte(puntaje)} <small>/ 100</small>
      </p>
      <div
        className={`barra-medidor ${inverso ? 'inverso' : ''}`}
        role="img"
        aria-label={`${titulo}: ${mostrarImporte(puntaje)} de 100, nivel ${etiqueta(nivel)}`}
      >
        <span style={{ left: `${n}%` }} />
      </div>
      <p>
        Nivel: <strong>{etiqueta(nivel)}</strong>
      </p>
    </div>
  )
}

function Contenido({ a }: { a: Analisis }) {
  const recomendaciones = [...a.recomendaciones].sort((x, y) => x.prioridad - y.prioridad)
  const f = a.datos.flujo
  const p = a.datos.patrimonio
  const r = a.datos.referenciaGasto
  return (
    <>
      <h1>
        Análisis #{a.id} · {mostrarMes(a.periodo)}
      </h1>
      <p className="nota">
        Calculado el {mostrarInstante(a.creadoEn)}. Es una fotografía inmutable: no cambia si después editas movimientos o saldos. Modelo{' '}
        <code>{a.versionModelo}</code> · huella FCL <code>{a.huellaModelo.slice(0, 12)}…</code>
      </p>

      <div className="rejilla dos">
        <Medidor titulo="Salud financiera" puntaje={a.resultado.salud.puntaje} nivel={a.resultado.salud.nivel} />
        <Medidor titulo="Riesgo financiero" puntaje={a.resultado.riesgo.puntaje} nivel={a.resultado.riesgo.nivel} inverso />
      </div>
      <p className="nota">
        El riesgo <strong>no</strong> es una probabilidad de impago ni una calificación crediticia. Los niveles usan cortes fijos del proyecto,
        no una escala validada.
      </p>
      {a.hayAlertas && <Aviso tono="alerta">Este análisis incluye alertas; revisa las recomendaciones de abajo aunque el puntaje parezca bueno.</Aviso>}

      <h2>Recomendaciones</h2>
      <p className="nota">Educativas y generales. No son asesoría financiera personalizada.</p>
      <ul className="lista">
        {recomendaciones.map((rec) => (
          <li key={rec.codigo} className={`fila recomendacion ${rec.tipo.toLowerCase()}`}>
            <div className="fila-principal">
              <strong>
                {rec.prioridad}. {rec.titulo}
              </strong>
              <span className={`chip ${rec.tipo === 'ALERTA' ? 'alerta' : ''}`}>{etiqueta(rec.tipo)}</span>
            </div>
            <p>{rec.explicacion}</p>
            {Object.keys(rec.evidencia).length > 0 && (
              <details>
                <summary>Datos que la justifican</summary>
                <ul>
                  {Object.entries(rec.evidencia).map(([k, v]) => (
                    <li key={k}>
                      <code>{k}</code>: {v}
                    </li>
                  ))}
                </ul>
              </details>
            )}
          </li>
        ))}
      </ul>

      <h2>Indicadores que entraron al motor</h2>
      <table className="tabla">
        <thead>
          <tr>
            <th>Indicador</th>
            <th className="num">Original</th>
            <th className="num">Evaluado</th>
            <th>Recortado</th>
          </tr>
        </thead>
        <tbody>
          {a.explicacion.porIndicadores.map((i) => (
            <tr key={i.variableFcl}>
              <td>
                {i.significado}
                <br />
                <small>
                  Universo del modelo [{mostrarImporte(i.universoMinimo)}, {mostrarImporte(i.universoMaximo)}]. {i.nota}
                </small>
              </td>
              <td className="num">{mostrarImporte(i.valorOriginal)}</td>
              <td className="num">{mostrarImporte(i.valorEvaluado)}</td>
              <td>{i.recortado ? 'Sí' : 'No'}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p>
        Deuda sobre activos (complementario, no alimenta el motor):{' '}
        <MostrarIndicador valor={a.indicadores.deudaActivos.valor} motivo={a.indicadores.deudaActivos.motivo} mensaje={a.indicadores.deudaActivos.mensaje} sufijo=" %" />
      </p>

      <h2>Datos usados</h2>
      <p className="nota">
        Saldos al {mostrarFecha(a.datos.saldos.fechaSaldo)} ({etiqueta(a.datos.saldos.procedencia)}, capturados el {mostrarInstante(a.datos.saldos.capturadoEn)}). Mes
        cerrado el {mostrarInstante(a.datos.periodoCerradoEn)}.
      </p>
      <div className="rejilla">
        <Dato etiqueta="Ingresos netos" valor={mostrarImporte(f.ingresosNetos)} />
        <Dato etiqueta="Gastos de consumo" valor={mostrarImporte(f.gastosConsumo)} />
        <Dato etiqueta="Pagos de deuda reales" valor={mostrarImporte(f.pagosDeudaReales)} />
        <Dato etiqueta="Egresos totales" valor={mostrarImporte(f.egresosTotales)} />
        <Dato etiqueta="Excedente" valor={mostrarImporte(f.excedente)} destacado={Number(f.excedente) < 0 ? 'negativo' : 'positivo'} />
        <Dato etiqueta="Activos totales" valor={mostrarImporte(p.activosTotales)} />
        <Dato etiqueta="Reserva de emergencia" valor={mostrarImporte(p.reservaEmergencia)} />
        <Dato etiqueta="Pasivos totales" valor={mostrarImporte(p.pasivosTotales)} />
        <Dato etiqueta="Patrimonio" valor={mostrarImporte(p.patrimonio)} destacado={Number(p.patrimonio) < 0 ? 'negativo' : undefined} />
        <Dato etiqueta="Cuotas previstas" valor={mostrarImporte(p.cuotasPrevistas)} />
      </div>
      <p className="nota">
        Gasto de referencia mensual {mostrarImporte(r.gastoReferenciaMensual)} = gasto esencial {mostrarImporte(r.gastoEsencialMensual)} + cuotas previstas{' '}
        {mostrarImporte(r.cuotasPrevistas)}. Método: {etiqueta(r.metodo)}
        {r.mesesUtilizados.length > 0 ? ` (${r.mesesUtilizados.map(mostrarMes).join(', ')})` : ''}.
      </p>

      <h2>Reglas activadas del motor</h2>
      {a.explicacion.trazaInferencia ? (
        <>
          <p className="nota">
            {a.explicacion.trazaInferencia.descripcion} El grado es la <strong>intensidad de activación</strong> de la regla (0 a 1), no una probabilidad.
          </p>
          <table className="tabla">
            <thead>
              <tr>
                <th>Bloque</th>
                <th className="num">Regla</th>
                <th className="num">Grado</th>
              </tr>
            </thead>
            <tbody>
              {a.explicacion.trazaInferencia.reglas.map((g) => (
                <tr key={`${g.bloque}-${g.numero}`}>
                  <td>{g.bloque}</td>
                  <td className="num">{g.numero}</td>
                  <td className="num">{g.grado}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      ) : (
        <p className="estado">La traza del motor no está disponible para este análisis.</p>
      )}

      <h2>Limitaciones</h2>
      <ul>
        {a.explicacion.limitaciones.map((l, i) => (
          <li key={i}>{l}</li>
        ))}
      </ul>
    </>
  )
}
