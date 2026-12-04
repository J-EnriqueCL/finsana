import { lazy, Suspense, useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { Movimiento, Periodo, ResumenPeriodo } from '../api/tipos'
import type { ApiError } from '../api/http'
import { FormularioMovimiento } from '../components/FormularioMovimiento'
import { Hoja } from '../components/Hoja'
import { IconoAnalisis, IconoAsistente, IconoAviso, IconoCuentas, IconoIngreso, IconoMasMovimiento, IconoSalida, IconoSiguiente } from '../components/Iconos'
import { tieneCapacidad } from '../api/capacidades'
import { chatDisponible } from '../util/chatActivo'
import { Cargando, CajaError, Dato, MostrarIndicador, SelectorMes, useCarga } from '../components/ui'
import { useCatalogo, useMesSeleccionado, usePerfilPersonalizado } from '../hooks'
import { conPunto, etiqueta, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'
import { AVISO_RESULTADO_NEGATIVO, EXPLICACION_RESULTADO, claseCifra, esHastaAhora, esNegativo } from '../util/inicio'
import { atajoDeEnfoque } from '../util/modulos'
import { RecordatorioExportacion } from '../components/RecordatorioExportacion'
import { AvisosDeAcceso } from '../components/AvisosDeAcceso'
import { EstadoDeSalud, TendenciaReciente } from '../components/BloquesDeInicio'
import { mesesDeLaTendencia, puntosDeTendencia } from '../diseno/presentacion'
import { accesoAnalisis } from '../util/perfil'
import type { CategoriaTotal, Perfil, VistaPreferida } from '../api/tipos'
import { AccesoRapido, SaberMas, Tarjeta } from '../diseno/componentes'
import { pastelDeSalidas } from '../diseno/pastel'
import { siguientePaso } from '../util/siguientePaso'
import { QueSignifica } from '../components/Explicacion'
import { IconoDeMovimiento } from '../components/IconoDeMovimiento'
import { detalleDeMovimiento, tituloDeMovimiento } from '../util/movimientoFila'

const DonaDePorciones = lazy(() => import('../components/DonaDePorciones'))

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
  const { conCapacidad, perfil, cargando: cargandoPerfil } = usePerfilPersonalizado() // solo con la capacidad (B4a); sin ella, null y todo como siempre

  const r = resumen.datos
  const sinMovimientos = r !== null && r.cantidadMovimientos === 0
  const conMovimientos = r !== null && !sinMovimientos
  // Tendencia: el resumen de cada uno de los últimos meses, tal como lo entrega la capa de datos (solo lecturas; no se suma ni se promedia nada).
  const tendencia = useCarga(async () => {
    if (!conMovimientos) return null
    const meses = mesesDeLaTendencia(mes)
    const resumenes = await Promise.all(meses.map((m) => svc.resumenPeriodo(m).catch(() => null)))
    return puntosDeTendencia(meses, resumenes)
  }, [mes, conMovimientos])
  // Estado de salud: el último análisis GUARDADO del mes (solo lectura; nunca genera uno). Con el módulo apagado en el perfil no se consulta.
  const verSalud = conMovimientos && !cargandoPerfil && !(perfil !== null && !perfil.moduloAnalisis)
  const ultimoAnalisis = useCarga(async () => (verSalud ? ((await svc.analisisDelPeriodo(mes, 0, 1)).elementos[0] ?? null) : null), [mes, verSalud])

  // Siguiente paso: según el estado REAL del periodo (cierre y suficiencia) y el último análisis guardado. Solo lecturas que la app ya hacía.
  const periodo = useCarga(() => (conMovimientos ? svc.periodo(mes) : Promise.resolve(null)), [mes, conMovimientos])
  const analisisListo = !verSalud || !ultimoAnalisis.cargando
  const paso = useMemo(
    () =>
      r && periodo.datos && analisisListo
        ? siguientePaso({
            mes,
            fechaNegocio,
            movimientos: r.cantidadMovimientos,
            estado: r.estado,
            periodo: periodo.datos,
            analisisGuardadoId: ultimoAnalisis.datos?.id ?? null,
            analisisDisponible: accesoAnalisis(perfil).disponible,
          })
        : null,
    [r, periodo.datos, analisisListo, mes, fechaNegocio, ultimoAnalisis.datos, perfil],
  )
  // ¿A dónde fue tu dinero?: las salidas del mes repartidas. Si las porciones no cuadran con las salidas totales no se dibuja.
  const pastel = useMemo(() => (r ? pastelDeSalidas(r.porCategoria, r.pagosDeudaReales, r.egresosTotales) : null), [r])
  // Mensaje contextual tras guardar un movimiento: se quita solo.
  const [guardado, setGuardado] = useState(false)
  useEffect(() => {
    if (!guardado) return
    const t = setTimeout(() => setGuardado(false), 6000)
    return () => clearTimeout(t)
  }, [guardado])
  useEffect(() => setGuardado(false), [mes])

  // Rediseño (solo `prueba`): sin título duplicado, accesos rápidos en lugar del botón flotante y textos a un toque.
  const nuevo = tieneCapacidad('disenoNuevo')

  function alGuardar() {
    setRegistrando(false)
    setGuardado(true)
    resumen.recargar()
    recientes.recargar()
    tendencia.recargar() // el movimiento puede ser de un mes anterior: la tendencia se vuelve a leer
  }

  return (
    <section className="inicio">
      <div className="encabezado">
        <div className={nuevo ? 'solo-lectores' : undefined}>
          <p className="saludo">Inicio</p>
          <h1 className="titulo-mes">{mostrarMes(mes)}</h1>
        </div>
        <SelectorMes valor={mes} alCambiar={alCambiarMes} />
      </div>

      <AvisosDeAcceso />
      <RecordatorioExportacion />
      {resumen.cargando && !r && <Cargando />}
      <CajaError error={resumen.error} alReintentar={resumen.recargar} />

      {sinMovimientos && (
        <div className="vacio">
          <h2>Aún no registraste nada en {mostrarMes(mes)}</h2>
          <p>{nuevo ? 'Registra tu primer movimiento y aquí verás tu mes.' : 'Anota tus ingresos, gastos y pagos de deuda y aquí verás cómo va el mes. Empieza con el primero: toma unos segundos.'}</p>
        </div>
      )}

      {r && !sinMovimientos && (
        <>
          <ResultadoDelMes resultado={r.excedente} hastaAhora={esHastaAhora(r.estado)} plegar={nuevo} />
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

      {nuevo && r && (
        <AccesosDeInicio
          mes={mes}
          conChat={chatDisponible()}
          conAnalizar={!sinMovimientos && !cargandoPerfil && accesoAnalisis(perfil).disponible}
          alRegistrar={() => setRegistrando(true)}
        />
      )}

      {guardado && (
        <p className="caja ok" role="status" data-guardado>
          Listo, guardamos tu movimiento y el resumen ya lo incluye.
        </p>
      )}
      {paso && (
        <section className="tarjeta-base siguiente-paso" data-paso={paso.id} aria-labelledby="siguiente-paso-titulo">
          <p className="cifra-clave-rotulo">Siguiente paso</p>
          <h2 id="siguiente-paso-titulo">{paso.titulo}</h2>
          {nuevo ? (
            <SaberMas>
              <p>{paso.texto}</p>
            </SaberMas>
          ) : (
            <p>{paso.texto}</p>
          )}
          {paso.accion && (
            <Link className="boton" to={paso.accion.ruta}>
              {paso.accion.texto}
            </Link>
          )}
        </section>
      )}
      {pastel && (
        <Tarjeta titulo="¿A dónde fue tu dinero este mes?" clase="dona-tarjeta">
          <p className="nota">
            Tus salidas del mes{esHastaAhora(r?.estado ?? '') ? ' (hasta ahora)' : ''}: gastos por categoría y pagos de deuda. Los ingresos no aparecen aquí.
          </p>
          <Suspense fallback={<Cargando />}>
            <DonaDePorciones pastel={pastel} />
          </Suspense>
        </Tarjeta>
      )}

      {conMovimientos && <EstadoDeSalud mes={mes} analisis={ultimoAnalisis.datos} />}
      {conMovimientos && <TendenciaReciente puntos={tendencia.datos} />}

      {conCapacidad && <AtajoEnfoque perfil={perfil} />}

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

      {r && !sinMovimientos && <DetalleDelMes mes={mes} r={r} perfil={perfil} periodo={periodo.datos} errorPeriodo={periodo.error} />}

      {r && !(nuevo && accesoAnalisis(perfil).disponible) && <AccesoAnalizar mes={mes} perfil={perfil} />}

      {!nuevo && (
        <div className="boton-fijo">
          <button type="button" className="registrar" onClick={() => setRegistrando(true)}>
            <IconoMasMovimiento /> Registrar movimiento
          </button>
        </div>
      )}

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

/**
 * El atajo del `enfoque` (solo con la capacidad y con perfil configurado): una tarjeta de acceso adicional hacia lo elegido. No cambia ningún
 * contenido ni cálculo. Con el módulo al que apunta apagado, lleva a reactivarlo.
 */
export function AtajoEnfoque({ perfil }: { perfil: Perfil | null }) {
  const atajo = atajoDeEnfoque(perfil)
  if (!atajo) return null
  return (
    <div className="bloque atajo-enfoque" data-atajo={perfil?.enfoque}>
      <Link className="opcion" to={atajo.ruta}>
        <span className="opcion-texto">
          <strong>{atajo.titulo}</strong>
          <small>{atajo.texto}</small>
        </span>
        <IconoSiguiente />
      </Link>
    </div>
  )
}

/**
 * «Analizar {mes}». Sin perfil (sin capacidad, o perfil sin configurar) es el botón de siempre. Con perfil, depende de `accesoAnalisis`: si no está
 * disponible se explica por qué y se ofrece activar lo que falta, igual que en Más; los análisis guardados siguen a un toque.
 */
export function AccesoAnalizar({ mes, perfil }: { mes: string; perfil: Perfil | null }) {
  const acceso = accesoAnalisis(perfil)
  if (acceso.disponible) {
    return (
      <p className="acciones">
        <Link className="boton secundario" to={`/analizar?mes=${mes}`}>
          Analizar {mostrarMes(mes)}
        </Link>
      </p>
    )
  }
  return (
    <div className="caja info" data-no-disponible="analizar">
      <p>
        <strong>Análisis de mi situación · No disponible.</strong> {acceso.explicacion}
      </p>
      <p className="acciones">
        <Link className="boton secundario" to="/mi-perfil?activar=analisis">
          Activar lo que falta
        </Link>
        <Link className="boton secundario" to="/analisis">
          Ver análisis guardados
        </Link>
      </p>
    </div>
  )
}

/** Accesos rápidos del rediseño (§7.2): respetan el chat disponible y el módulo de análisis; «Analizar» no aparece si no hay nada que analizar. */
export function AccesosDeInicio({ mes, conChat, conAnalizar, alRegistrar }: { mes: string; conChat: boolean; conAnalizar: boolean; alRegistrar: () => void }) {
  return (
    <div className="rejilla-accesos">
      <AccesoRapido icono={<IconoMasMovimiento />} texto="Registrar movimiento" alTocar={alRegistrar} />
      {conChat && <AccesoRapido icono={<IconoAsistente />} texto="Asistente" a="/chat" tono="asistente" />}
      <AccesoRapido icono={<IconoCuentas />} texto="Mis cuentas" a="/patrimonio" />
      {conAnalizar && <AccesoRapido icono={<IconoAnalisis />} texto={`Analizar ${mostrarMes(mes)}`} a={`/analizar?mes=${mes}`} />}
    </div>
  )
}

/** Tarjeta principal. No es dinero disponible ni un saldo: es lo que dejan los movimientos REGISTRADOS del mes. */
function ResultadoDelMes({ resultado, hastaAhora, plegar = false }: { resultado: string; hastaAhora: boolean; plegar?: boolean }) {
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
      {plegar ? (
        <SaberMas resumen="¿Cómo se calcula?">
          <p className="hero-nota">{EXPLICACION_RESULTADO}</p>
        </SaberMas>
      ) : (
        <p className="hero-nota">{EXPLICACION_RESULTADO}</p>
      )}
    </div>
  )
}

function FilaReciente({ m }: { m: Movimiento }) {
  const ingreso = m.tipo === 'INGRESO'
  return (
    <li className="reciente">
      <IconoDeMovimiento m={m} clase="reciente-icono" />
      <span className="reciente-texto">
        <strong>{tituloDeMovimiento(m)}</strong>
        <small>{detalleDeMovimiento(m).join(' · ')}</small>
      </span>
      <span className="reciente-importe">
        {ingreso ? '+' : '−'}
        {mostrarImporte(m.monto)}
      </span>
    </li>
  )
}

/** Desglose y cierre/análisis del mes, plegados: se piden y se dibujan solo si la persona los abre. */
function DetalleDelMes({ mes, r, perfil, periodo, errorPeriodo }: { mes: string; r: ResumenPeriodo; perfil: Perfil | null; periodo: Periodo | null; errorPeriodo: ApiError | null }) {
  const [abierto, setAbierto] = useState(false)
  return (
    <details className="detalles" onToggle={(e) => setAbierto((e.currentTarget as HTMLDetailsElement).open)}>
      <summary>Ver detalle del mes</summary>
      {abierto && <ContenidoDetalle mes={mes} r={r} perfil={perfil} periodo={periodo} errorPeriodo={errorPeriodo} />}
    </details>
  )
}

/**
 * La tabla por categoría. Sin vista (sin capacidad o sin perfil) es la tabla de siempre. Con vista (B4b): tras «Ver tabla» en «Sencilla» y abierta en
 * «Detallada». Son cifras reales: no se quita ninguna.
 */
export function TablaPorCategoria({ categorias, vista }: { categorias: CategoriaTotal[]; vista: VistaPreferida | null }) {
  const tabla = (
    <table className="tabla">
      <thead>
        <tr>
          <th>Categoría</th>
          <th>Tipo</th>
          <th className="num">Total</th>
        </tr>
      </thead>
      <tbody>
        {categorias.map((c) => (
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
  )
  if (vista === null) return tabla
  return (
    <details className="tabla-plegable" open={vista === 'DETALLADA'} data-tabla="categorias">
      <summary>Ver tabla</summary>
      {tabla}
    </details>
  )
}

function ContenidoDetalle({ mes, r, perfil, periodo, errorPeriodo }: { mes: string; r: ResumenPeriodo; perfil: Perfil | null; periodo: Periodo | null; errorPeriodo: ApiError | null }) {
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
          <QueSignifica clave="tasaExcedente" resumen="¿Qué es la tasa de excedente?" />
          {r.porCategoria.length > 0 && (
            <>
              <h3>Por categoría</h3>
              <TablaPorCategoria categorias={r.porCategoria} vista={perfil?.vista ?? null} />
            </>
          )}
        </>
      )}

      <h3>Cierre y análisis</h3>
      {periodo && (
        <p>
          El mes está <strong>{etiqueta(periodo.estado).toLowerCase()}</strong>.{' '}
          {periodo.suficiencia.suficiente
            ? 'Tiene lo necesario para un análisis definitivo.'
            : 'Para un análisis definitivo todavía falta:'}
        </p>
      )}
      {periodo && !periodo.suficiencia.suficiente && (
        <>
          <ul>
            {periodo.suficiencia.motivos.map((m) => (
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
      <CajaError error={errorPeriodo} />
      {perfil !== null && !perfil.moduloAnalisis ? (
        <p data-analisis-apagado>
          Análisis de mi situación está desactivado en tu perfil. <Link to="/analisis">Ver análisis guardados</Link> · <Link to="/mi-perfil">Mi perfil</Link>
        </p>
      ) : a ? (
        <p>
          Último análisis: salud <strong>{mostrarImporte(a.resultado.salud.puntaje)}</strong> ({etiqueta(a.resultado.salud.nivel)}), riesgo{' '}
          <strong>{mostrarImporte(a.resultado.riesgo.puntaje)}</strong> ({etiqueta(a.resultado.riesgo.nivel)}), calculado el{' '}
          {conPunto(mostrarInstante(a.creadoEn))} <Link to={`/analisis/${a.id}`}>Ver análisis</Link>
        </p>
      ) : (
        !ultimo.cargando && <p>Este mes no tiene análisis todavía.</p>
      )}
    </div>
  )
}
