import { useState, type FormEvent } from 'react'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import type { Movimiento, MovimientoSolicitud, TipoMovimiento } from '../api/tipos'
import { Cargando, CajaError, Campo, Dato, SelectorMes, aApiError, useCarga } from '../components/ui'
import { useCatalogo, useMesSeleccionado } from '../hooks'
import { etiqueta, mostrarFecha, mostrarImporte, normalizarImporte } from '../util/formato'

const TIPOS: TipoMovimiento[] = ['INGRESO', 'GASTO', 'PAGO_DEUDA']

export function Movimientos() {
  const { mes, setMes, fechaNegocio, errorContexto } = useMesSeleccionado()
  if (errorContexto) return <CajaError error={errorContexto} />
  if (!mes || !fechaNegocio) return <Cargando />
  return <Lista mes={mes} setMes={setMes} fechaNegocio={fechaNegocio} />
}

function Lista({ mes, setMes, fechaNegocio }: { mes: string; setMes: (m: string) => void; fechaNegocio: string }) {
  const [tipo, setTipo] = useState<TipoMovimiento | ''>('')
  const [categoria, setCategoria] = useState('')
  const [pagina, setPagina] = useState(0)
  const [formulario, setFormulario] = useState<{ abierto: boolean; movimiento: Movimiento | null }>({ abierto: false, movimiento: null })
  const [errorBorrado, setErrorBorrado] = useState<ApiError | null>(null)

  const catalogo = useCatalogo()
  const lista = useCarga(() => svc.movimientos({ mes, tipo, categoria: categoria || undefined, pagina }), [mes, tipo, categoria, pagina])

  const categoriasFiltro = (catalogo.datos?.categorias ?? []).filter((c) => !tipo || c.tipo === tipo)

  async function borrar(m: Movimiento) {
    if (!window.confirm(`¿Eliminar este movimiento de ${mostrarImporte(m.monto)} del ${mostrarFecha(m.fecha)}?`)) return
    setErrorBorrado(null)
    try {
      await svc.eliminarMovimiento(m.id)
      lista.recargar()
    } catch (e) {
      setErrorBorrado(aApiError(e))
    }
  }

  const p = lista.datos

  return (
    <section>
      <div className="encabezado">
        <h1>Movimientos</h1>
        <SelectorMes
          valor={mes}
          alCambiar={(m) => {
            setMes(m)
            setPagina(0)
          }}
        />
      </div>

      <div className="filtros">
        <label className="campo en-linea">
          <span>Tipo</span>
          <select
            value={tipo}
            onChange={(e) => {
              setTipo(e.target.value as TipoMovimiento | '')
              setCategoria('')
              setPagina(0)
            }}
          >
            <option value="">Todos</option>
            {TIPOS.map((t) => (
              <option key={t} value={t}>
                {etiqueta(t)}
              </option>
            ))}
          </select>
        </label>
        <label className="campo en-linea">
          <span>Categoría</span>
          <select
            value={categoria}
            onChange={(e) => {
              setCategoria(e.target.value)
              setPagina(0)
            }}
          >
            <option value="">Todas</option>
            {categoriasFiltro.map((c) => (
              <option key={c.codigo} value={c.codigo}>
                {etiqueta(c.codigo)}
              </option>
            ))}
          </select>
        </label>
        <button type="button" onClick={() => setFormulario({ abierto: true, movimiento: null })}>
          Nuevo movimiento
        </button>
      </div>

      {formulario.abierto && catalogo.datos && (
        <FormularioMovimiento
          inicial={formulario.movimiento}
          fechaNegocio={fechaNegocio}
          categorias={catalogo.datos.categorias}
          alCancelar={() => setFormulario({ abierto: false, movimiento: null })}
          alGuardar={() => {
            setFormulario({ abierto: false, movimiento: null })
            lista.recargar()
          }}
        />
      )}
      <CajaError error={catalogo.error} />
      <CajaError error={errorBorrado} />

      {lista.cargando && <Cargando />}
      <CajaError error={lista.error} alReintentar={lista.recargar} />

      {p && (
        <>
          <div className="rejilla">
            <Dato etiqueta="Ingresos (filtro completo)" valor={mostrarImporte(p.resumenFiltrado.ingresosNetos)} />
            <Dato etiqueta="Gastos de consumo (filtro completo)" valor={mostrarImporte(p.resumenFiltrado.gastosConsumo)} />
            <Dato etiqueta="Pagos de deuda (filtro completo)" valor={mostrarImporte(p.resumenFiltrado.pagosDeudaReales)} />
            <Dato etiqueta="Movimientos que cumplen el filtro" valor={p.resumenFiltrado.cantidad} />
          </div>
          <p className="nota">Los totales cubren todo el conjunto filtrado, no solo la página visible.</p>

          {p.elementos.length === 0 ? (
            <p className="estado">No hay movimientos con este filtro.</p>
          ) : (
            <ul className="lista">
              {p.elementos.map((m) => (
                <li key={m.id} className="fila">
                  <div className="fila-principal">
                    <strong>{etiqueta(m.categoria ?? m.tipo)}</strong>
                    <span className={`importe ${m.tipo === 'INGRESO' ? 'positivo' : 'negativo'}`}>
                      {m.tipo === 'INGRESO' ? '+' : '−'}
                      {mostrarImporte(m.monto)}
                    </span>
                  </div>
                  <div className="fila-secundaria">
                    <span>
                      {mostrarFecha(m.fecha)} · {etiqueta(m.tipo)}
                      {m.concepto ? ` · ${m.concepto}` : ''}
                    </span>
                    <span className="acciones">
                      <button type="button" className="enlace" onClick={() => setFormulario({ abierto: true, movimiento: m })}>
                        Editar
                      </button>
                      <button type="button" className="enlace peligro" onClick={() => borrar(m)}>
                        Eliminar
                      </button>
                    </span>
                  </div>
                </li>
              ))}
            </ul>
          )}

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

function FormularioMovimiento(props: {
  inicial: Movimiento | null
  fechaNegocio: string
  categorias: Array<{ codigo: string; tipo: TipoMovimiento }>
  alCancelar: () => void
  alGuardar: () => void
}) {
  const { inicial, fechaNegocio, categorias } = props
  const [tipo, setTipo] = useState<TipoMovimiento>(inicial?.tipo ?? 'GASTO')
  const [monto, setMonto] = useState(inicial?.monto ?? '')
  const [fecha, setFecha] = useState(inicial?.fecha ?? fechaNegocio)
  const [categoria, setCategoria] = useState(inicial?.categoria ?? '')
  const [deudaId, setDeudaId] = useState(inicial?.deudaId ? String(inicial.deudaId) : '')
  const [concepto, setConcepto] = useState(inicial?.concepto ?? '')
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)

  const deudas = useCarga(() => svc.deudas(), [])
  const categoriasDelTipo = categorias.filter((c) => c.tipo === tipo)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAviso(null)
    const importe = normalizarImporte(monto)
    if (!importe || Number(importe) <= 0) return setAviso('Escribe un monto mayor que cero, con hasta 2 decimales.')
    const solicitud: MovimientoSolicitud = { tipo, monto: importe, fecha }
    if (tipo === 'PAGO_DEUDA') {
      if (!deudaId) return setAviso('Elige la deuda a la que corresponde el pago.')
      solicitud.deudaId = Number(deudaId)
    } else {
      if (!categoria) return setAviso('Elige una categoría.')
      solicitud.categoria = categoria
    }
    if (concepto.trim()) solicitud.concepto = concepto.trim()

    setEnviando(true)
    try {
      if (inicial) await svc.reemplazarMovimiento(inicial.id, solicitud)
      else await svc.crearMovimiento(solicitud)
      props.alGuardar()
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <form className="tarjeta" onSubmit={enviar}>
      <h2>{inicial ? 'Editar movimiento' : 'Nuevo movimiento'}</h2>
      <div className="rejilla-form">
        <Campo etiqueta="Tipo">
          <select
            value={tipo}
            onChange={(e) => {
              setTipo(e.target.value as TipoMovimiento)
              setCategoria('')
            }}
          >
            {TIPOS.map((t) => (
              <option key={t} value={t}>
                {etiqueta(t)}
              </option>
            ))}
          </select>
        </Campo>
        <Campo etiqueta="Monto" ayuda="Hasta 2 decimales.">
          <input value={monto} onChange={(e) => setMonto(e.target.value)} inputMode="decimal" required placeholder="0.00" />
        </Campo>
        <Campo etiqueta="Fecha" ayuda="No puede ser futura.">
          <input type="date" value={fecha} max={fechaNegocio} onChange={(e) => setFecha(e.target.value)} required />
        </Campo>
        {tipo === 'PAGO_DEUDA' ? (
          <Campo etiqueta="Deuda" ayuda="El pago no reduce por sí solo el saldo: actualízalo en Patrimonio.">
            <select value={deudaId} onChange={(e) => setDeudaId(e.target.value)} required>
              <option value="">Elige…</option>
              {(deudas.datos ?? []).map((d) => (
                <option key={d.id} value={d.id}>
                  {d.nombre}
                  {d.activa ? '' : ' (inactiva)'}
                </option>
              ))}
            </select>
          </Campo>
        ) : (
          <Campo etiqueta="Categoría">
            <select value={categoria} onChange={(e) => setCategoria(e.target.value)} required>
              <option value="">Elige…</option>
              {categoriasDelTipo.map((c) => (
                <option key={c.codigo} value={c.codigo}>
                  {etiqueta(c.codigo)}
                </option>
              ))}
            </select>
          </Campo>
        )}
        <Campo etiqueta="Concepto (opcional)">
          <input value={concepto} onChange={(e) => setConcepto(e.target.value)} maxLength={200} />
        </Campo>
      </div>
      {tipo === 'PAGO_DEUDA' && deudas.datos?.length === 0 && (
        <p className="caja info">Aún no tienes deudas registradas. Créalas primero en Patrimonio.</p>
      )}
      {aviso && <p className="caja alerta">{aviso}</p>}
      <CajaError error={error} />
      {error?.codigo === 'PERIODO_CERRADO' && <p className="caja info">Ese mes está cerrado. Reábrelo en Periodos para modificar sus movimientos.</p>}
      <p className="acciones">
        <button type="submit" disabled={enviando}>
          {enviando ? 'Guardando…' : 'Guardar'}
        </button>
        <button type="button" className="secundario" onClick={props.alCancelar}>
          Cancelar
        </button>
      </p>
    </form>
  )
}
