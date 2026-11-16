import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import { MotivosPendientes } from '../components/MotivosPendientes'
import { Aviso, Cargando, CajaError, SelectorMes, aApiError, useCarga } from '../components/ui'
import { useMesSeleccionado } from '../hooks'
import { etiqueta, listaDeMeses, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'
import { motivosDeError, type DestinoAccion } from '../util/mensajes'

export function AnalisisLista() {
  const { mes, setMes, errorContexto } = useMesSeleccionado()
  if (errorContexto) return <CajaError error={errorContexto} />
  if (!mes) return <Cargando />
  return <Historial mes={mes} setMes={setMes} />
}

function Historial({ mes, setMes }: { mes: string; setMes: (m: string) => void }) {
  const navegar = useNavigate()
  const [pagina, setPagina] = useState(0)
  const [calculando, setCalculando] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  const lista = useCarga(() => svc.analisisDelPeriodo(mes, pagina, 10), [mes, pagina])
  const requisitos = useCarga(() => svc.requisitosAnalisis(mes), [mes])
  const req = requisitos.datos
  const contexto = { mes, fuente: req?.referencia.fuente, mesesHistorial: req ? listaDeMeses(req.historial.meses.map((m) => m.mes)) : undefined }
  const alAccion = (d: DestinoAccion) => navegar(d === 'MOVIMIENTOS' ? '/movimientos' : d === 'PERIODOS' ? '/periodos' : `/analizar?mes=${mes}`)

  async function calcular() {
    setError(null)
    setCalculando(true)
    try {
      const nuevo = await svc.calcularAnalisis(mes)
      navegar(`/analisis/${nuevo.id}`)
    } catch (e) {
      setError(aApiError(e))
      setCalculando(false)
    }
  }

  const p = lista.datos
  return (
    <section>
      <div className="encabezado">
        <h1>Análisis difuso</h1>
        <SelectorMes
          valor={mes}
          alCambiar={(m) => {
            setMes(m)
            setPagina(0)
            setError(null)
          }}
        />
      </div>

      <Aviso>
        El análisis es <strong>educativo</strong>: puntúa salud y riesgo financieros de un mes <strong>cerrado</strong> con reglas difusas y supuestos
        no calibrados. No es una predicción ni asesoría financiera personalizada. Cada cálculo crea una evaluación nueva; las anteriores no cambian.
      </Aviso>

      <div className="tarjeta">
        <h2>Calcular el análisis de {mostrarMes(mes)}</h2>
        {req && !req.puedeAnalizar && <MotivosPendientes codigos={req.motivos.map((m) => m.codigo)} contexto={contexto} alAccion={alAccion} />}
        <p>
          <Link to={`/analizar?mes=${mes}`}>Analizar con ayuda, paso a paso</Link>
        </p>
        <p className="acciones">
          <button type="button" onClick={calcular} disabled={calculando}>
            {calculando ? 'Calculando…' : 'Calcular análisis'}
          </button>
        </p>
        {error?.codigo === 'DATOS_INSUFICIENTES' ? (
          <MotivosPendientes codigos={motivosDeError(error)} contexto={contexto} alAccion={alAccion} />
        ) : (
          <CajaError error={error} />
        )}
        {error?.codigo === 'ANALISIS_PERIODO_ABIERTO' && (
          <p className="caja info">
            El mes debe estar cerrado. <Link to="/periodos">Cierra el mes en Periodos</Link>.
          </p>
        )}
      </div>

      <h2>Historial de {mostrarMes(mes)}</h2>
      {lista.cargando && <Cargando />}
      <CajaError error={lista.error} alReintentar={lista.recargar} />
      {p && p.elementos.length === 0 && <p className="estado">Este mes no tiene análisis todavía.</p>}
      {p && p.elementos.length > 0 && (
        <>
          <ul className="lista">
            {p.elementos.map((a) => (
              <li key={a.id} className="fila">
                <div className="fila-principal">
                  <strong>
                    <Link to={`/analisis/${a.id}`}>Análisis #{a.id}</Link>
                  </strong>
                  <span>{mostrarInstante(a.creadoEn)}</span>
                </div>
                <div className="fila-secundaria">
                  <span>
                    Salud <strong>{mostrarImporte(a.resultado.salud.puntaje)}</strong> ({etiqueta(a.resultado.salud.nivel)}) · Riesgo{' '}
                    <strong>{mostrarImporte(a.resultado.riesgo.puntaje)}</strong> ({etiqueta(a.resultado.riesgo.nivel)})
                  </span>
                  {a.hayAlertas && <span className="chip alerta">Con alertas</span>}
                </div>
              </li>
            ))}
          </ul>
          <nav className="paginas" aria-label="Paginación">
            <button type="button" className="secundario" disabled={pagina === 0} onClick={() => setPagina(pagina - 1)}>
              Anterior
            </button>
            <span>
              Página {p.pagina + 1} de {Math.max(1, p.totalPaginas)}
            </span>
            <button type="button" className="secundario" disabled={pagina + 1 >= p.totalPaginas} onClick={() => setPagina(pagina + 1)}>
              Siguiente
            </button>
          </nav>
        </>
      )}
    </section>
  )
}
