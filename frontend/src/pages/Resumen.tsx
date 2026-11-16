import { lazy, Suspense, useState } from 'react'
import { Link } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { Movimiento, ResumenPeriodo } from '../api/tipos'
import { FormularioMovimiento } from '../components/FormularioMovimiento'
import { Hoja } from '../components/Hoja'
import { IconoAviso, IconoIngreso, IconoMasMovimiento, IconoSalida, IconoSiguiente } from '../components/Iconos'
import { Cargando, CajaError, Dato, MostrarIndicador, SelectorMes, useCarga } from '../components/ui'
import { useCatalogo, useMesSeleccionado } from '../hooks'
import { etiqueta, mostrarFecha, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'
import { AVISO_RESULTADO_NEGATIVO, EXPLICACION_RESULTADO, claseCifra, esHastaAhora, esNegativo } from '../util/inicio'

const GraficaCategorias = lazy(() => import('../components/GraficaCategorias'))

/**
 * Inicio: lo esencial del mes (resultado, ingresos y salidas, movimientos recientes) y una acción muy visible para registrar.
 * Los detalles (desglose, categorías, cierre y análisis) quedan en un bloque plegable. Todas las cifras las calcula la capa de datos
 * desde los movimientos; aquí solo se presentan.
 */
export function Resumen() {
  const { mes, setMes, fechaNegocio, errorContexto } = useMesSeleccionado()
  if (errorContexto) return <CajaError error={errorContexto} />
  if (!mes || !fechaNegocio) return <Cargando />
  return <Inicio mes={mes} alCambiarMes={setMes} fechaNegocio={fechaNegocio} />
}

function Inicio({ mes, alCambiarMes, fechaNegocio }: { mes: string; alCambiarMes: (m: string) => void; fechaNegocio: string }) {
  const resumen = useCarga(() => svc.resumenPeriodo(mes), [mes])
  const recientes = useCarga(() => svc.movimientos({ mes, pagina: 0, tamano: 5 }), [mes])
  const [registrando, setRegistrando] = useState(false)
  const catalogo = useCatalogo()

  const r = resumen.datos
  const sinMovimientos = r !== null && r.cantidadMovimientos === 0

  function alGuardar() {
    setRegistrando(false)
    resumen.recargar()
    recientes.recargar()
  }

  return (
    <section className="inicio">
      <div className="encabezado">
        <div>
          <p className="saludo">Inicio</p>
          <h1 className="titulo-mes">{mostrarMes(mes)}</h1>
        </div>
        <SelectorMes valor={mes} alCambiar={alCambiarMes} />
      </div>

      {resumen.cargando && !r && <Cargando />}
      <CajaError error={resumen.error} alReintentar={resumen.recargar} />

      {sinMovimientos && (
        <div className="vacio">
          <h2>Aún no registraste nada en {mostrarMes(mes)}</h2>
          <p>
            Anota tus ingresos, gastos y pagos de deuda y aquí verás cómo va el mes. Empieza con el primero: toma unos segundos.
          </p>
        </div>
      )}

      {r && !sinMovimientos && (
        <>
          <ResultadoDelMes resultado={r.excedente} hastaAhora={esHastaAhora(r.estado)} />
          <div className={`mini-tarjetas ${Math.max(mostrarImporte(r.ingresosNetos).length, mostrarImporte(r.egresosTotales).length) > 13 ? 'apiladas' : ''}`}>
            <div className="mini">
              <span className="mini-titulo">
                <IconoIngreso /> Ingresos
              </span>
              <span className={`mini-cifra ${claseCifra(mostrarImporte(r.ingresosNetos))}`}>{mostrarImporte(r.ingresosNetos)}</span>
            </div>
            <div className="mini">
              <span className="mini-titulo">
                <IconoSalida /> Salidas
              </span>
              <span className={`mini-cifra ${claseCifra(mostrarImporte(r.egresosTotales))}`}>{mostrarImporte(r.egresosTotales)}</span>
              <small>Gastos y pagos de deuda</small>
            </div>
          </div>
        </>
      )}

      {recientes.datos && recientes.datos.elementos.length > 0 && (
        <div className="bloque">
          <div className="bloque-cabecera">
            <h2>Movimientos recientes</h2>
            <Link to="/movimientos">Ver todos</Link>
          </div>
          <ul className="recientes">
            {recientes.datos.elementos.map((m) => (
              <FilaReciente key={m.id} m={m} />
            ))}
          </ul>
        </div>
      )}
      <CajaError error={recientes.error} alReintentar={recientes.recargar} />

      {r && !sinMovimientos && <DetalleDelMes mes={mes} r={r} />}

      {r && (
        <p className="acciones">
          <Link className="boton secundario" to={`/analizar?mes=${mes}`}>
            Analizar {mostrarMes(mes)}
          </Link>
        </p>
      )}

      <div className="boton-fijo">
        <button type="button" className="registrar" onClick={() => setRegistrando(true)}>
          <IconoMasMovimiento /> Registrar movimiento
        </button>
      </div>

      {registrando && (
        <Hoja titulo="Registrar movimiento" alCerrar={() => setRegistrando(false)}>
          {catalogo.datos ? (
            <FormularioMovimiento
              inicial={null}
              fechaNegocio={fechaNegocio}
              categorias={catalogo.datos.categorias}
              alCancelar={() => setRegistrando(false)}
              alGuardar={alGuardar}
            />
          ) : (
            <>
              <CajaError error={catalogo.error} alReintentar={catalogo.recargar} />
              {!catalogo.error && <Cargando />}
            </>
          )}
        </Hoja>
      )}
    </section>
  )
}

/** Tarjeta principal. No es dinero disponible ni un saldo: es lo que dejan los movimientos REGISTRADOS del mes. */
function ResultadoDelMes({ resultado, hastaAhora }: { resultado: string; hastaAhora: boolean }) {
  const negativo = esNegativo(resultado)
  const cifra = mostrarImporte(resultado)
  return (
    <div className={`hero ${negativo ? 'negativo' : ''}`}>
      <div className="hero-cabecera">
        <span className="hero-etiqueta">Resultado del mes</span>
        {hastaAhora && <span className="hero-chip">Hasta ahora</span>}
      </div>
      <p className={`hero-cifra ${claseCifra(cifra)}`}>{cifra}</p>
      {negativo && (
        <p className="hero-aviso">
          <IconoAviso /> {AVISO_RESULTADO_NEGATIVO}
        </p>
      )}
      <p className="hero-nota">{EXPLICACION_RESULTADO}</p>
    </div>
  )
}

function FilaReciente({ m }: { m: Movimiento }) {
  const ingreso = m.tipo === 'INGRESO'
  return (
    <li className="reciente">
      <span className={`reciente-icono ${ingreso ? 'ingreso' : 'salida'}`}>{ingreso ? <IconoIngreso /> : <IconoSalida />}</span>
      <span className="reciente-texto">
        <strong>{etiqueta(m.categoria ?? m.tipo)}</strong>
        <small>
          {mostrarFecha(m.fecha)} · {etiqueta(m.tipo)}
          {m.concepto ? ` · ${m.concepto}` : ''}
        </small>
      </span>
      <span className="reciente-importe">
        {ingreso ? '+' : '−'}
        {mostrarImporte(m.monto)}
      </span>
    </li>
  )
}

/** Desglose y cierre/análisis del mes, plegados: se piden y se dibujan solo si la persona los abre. */
function DetalleDelMes({ mes, r }: { mes: string; r: ResumenPeriodo }) {
  const [abierto, setAbierto] = useState(false)
  return (
    <details className="detalles" onToggle={(e) => setAbierto((e.currentTarget as HTMLDetailsElement).open)}>
      <summary>Ver detalle del mes</summary>
      {abierto && <ContenidoDetalle mes={mes} r={r} />}
    </details>
  )
}

function ContenidoDetalle({ mes, r }: { mes: string; r: ResumenPeriodo }) {
  const periodo = useCarga(() => svc.periodo(mes), [mes])
  const ultimo = useCarga(() => svc.analisisDelPeriodo(mes, 0, 1), [mes])
  const a = ultimo.datos?.elementos[0]

  return (
    <div className="detalle-cuerpo">
      {(
        <>
          <div className="rejilla">
            <Dato etiqueta="Gastos de consumo" valor={mostrarImporte(r.gastosConsumo)} />
            <Dato etiqueta="Pagos de deuda reales" valor={mostrarImporte(r.pagosDeudaReales)} />
            <Dato
              etiqueta="Tasa de excedente"
              valor={<MostrarIndicador valor={r.tasaExcedente.valor} motivo={r.tasaExcedente.motivo} mensaje={r.tasaExcedente.mensaje} sufijo=" %" />}
            />
          </div>
          <p className="nota">La tasa es el porcentaje de tus ingresos registrados que queda después de las salidas del mes.</p>
          {r.porCategoria.length > 0 && (
            <>
              <h3>Por categoría</h3>
              <Suspense fallback={<Cargando />}>
                <GraficaCategorias categorias={r.porCategoria} />
              </Suspense>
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
            </>
          )}
        </>
      )}

      <h3>Cierre y análisis</h3>
      {periodo.datos && (
        <p>
          El mes está <strong>{etiqueta(periodo.datos.estado).toLowerCase()}</strong>.{' '}
          {periodo.datos.suficiencia.suficiente
            ? 'Tiene lo necesario para un análisis definitivo.'
            : 'Para un análisis definitivo todavía falta:'}
        </p>
      )}
      {periodo.datos && !periodo.datos.suficiencia.suficiente && (
        <>
          <ul>
            {periodo.datos.suficiencia.motivos.map((m) => (
              <li key={m.codigo}>{m.mensaje}</li>
            ))}
          </ul>
          <p>
            <Link to="/periodos">
              Cerrar mes y declarar saldos <IconoSiguiente />
            </Link>
          </p>
        </>
      )}
      <CajaError error={periodo.error} />
      {a ? (
        <p>
          Último análisis: salud <strong>{mostrarImporte(a.resultado.salud.puntaje)}</strong> ({etiqueta(a.resultado.salud.nivel)}), riesgo{' '}
          <strong>{mostrarImporte(a.resultado.riesgo.puntaje)}</strong> ({etiqueta(a.resultado.riesgo.nivel)}), calculado el{' '}
          {mostrarInstante(a.creadoEn)}. <Link to={`/analisis/${a.id}`}>Ver análisis</Link>
        </p>
      ) : (
        !ultimo.cargando && <p>Este mes no tiene análisis todavía.</p>
      )}
    </div>
  )
}
