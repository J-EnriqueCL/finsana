import { Fragment, useState } from 'react'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import type { Movimiento, TipoMovimiento } from '../api/tipos'
import { Cargando, CajaError, Dato, SelectorMes, aApiError, useCarga } from '../components/ui'
import { FormularioMovimiento } from '../components/FormularioMovimiento'
import { useCatalogo, useMesSeleccionado, usePerfilPersonalizado } from '../hooks'
import { etiqueta, mostrarFecha, mostrarImporte, mostrarMes } from '../util/formato'
import { fechaDeAyer } from '../diseno/presentacion'
import { IconoIngreso, IconoSalida } from '../components/Iconos'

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
  const { perfil } = usePerfilPersonalizado() // solo con la capacidad (B4a); sin ella, null
  const lista = useCarga(() => svc.movimientos({ mes, tipo, categoria: categoria || undefined, pagina }), [mes, tipo, categoria, pagina])

  const hayFiltro = tipo !== '' || categoria !== ''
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

      {hayFiltro && (
        <p className="filtros-activos" data-filtros="activos">
          <span>
            Mostrando:{' '}
            <strong>
              {[tipo ? etiqueta(tipo) : null, categoria ? etiqueta(categoria) : null].filter(Boolean).join(' · ')}
            </strong>
          </span>
          <button
            type="button"
            className="enlace"
            onClick={() => {
              setTipo('')
              setCategoria('')
              setPagina(0)
            }}
          >
            Quitar filtros
          </button>
        </p>
      )}

      {formulario.abierto && catalogo.datos && (
        <FormularioMovimiento
          inicial={formulario.movimiento}
          perfil={perfil}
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
            hayFiltro ? (
              <p className="estado">No hay movimientos con este filtro.</p>
            ) : (
              <div className="vacio" data-vacio="movimientos">
                <h2>Aún no hay movimientos en {mostrarMes(mes)}</h2>
                <p>Anota tus ingresos, gastos y pagos de deuda para ver aquí el detalle de cada día. Empieza con «Nuevo movimiento».</p>
              </div>
            )
          ) : (
            <ul className="lista lista-dias">
              {p.elementos.map((m, i) => (
                <Fragment key={m.id}>
                  {(i === 0 || p.elementos[i - 1].fecha !== m.fecha) && (
                    <li className="dia-cabecera" role="presentation">
                      <span>{etiquetaDelDia(m.fecha, fechaNegocio)}</span>
                    </li>
                  )}
                  <li className="fila fila-movimiento">
                    <div className="fila-principal">
                      <strong className="fila-titulo">
                        <span className={`fila-icono ${m.tipo === 'INGRESO' ? 'ingreso' : 'salida'}`}>{m.tipo === 'INGRESO' ? <IconoIngreso /> : <IconoSalida />}</span>
                        {etiqueta(m.categoria ?? m.tipo)}
                      </strong>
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
                </Fragment>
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

/** «Hoy», «Ayer» o la fecha, como encabezado de cada día de la lista. */
function etiquetaDelDia(fecha: string, fechaNegocio: string): string {
  if (fecha === fechaNegocio) return `Hoy · ${mostrarFecha(fecha)}`
  if (fecha === fechaDeAyer(fechaNegocio)) return `Ayer · ${mostrarFecha(fecha)}`
  return mostrarFecha(fecha)
}
