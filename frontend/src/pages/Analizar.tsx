import { useCallback, useEffect, useState, type ReactNode } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import * as svc from '../api/servicios'
import { ApiError } from '../api/http'
import type { Analisis, Movimiento, RequisitosAnalisis } from '../api/tipos'
import { MotivosPendientes } from '../components/MotivosPendientes'
import { Aviso, Cargando, CajaError, Campo, SelectorMes, aApiError } from '../components/ui'
import { AvisoDeDerecho } from '../components/AvisoDeDerecho'
import { IconoCheck } from '../components/Iconos'
import { Etiqueta } from '../diseno/componentes'
import { conclusionDelAnalisis } from '../diseno/conclusion'
import { useCatalogo, useMesSeleccionado } from '../hooks'
import {
  borradorInicial, cambiosFrente, conValores, estadoEstimado, hayQueGuardar, solicitudDe, sugerenciaDeSeleccion, totalBienes, usaPromedio,
  valoresDe, valoresDePosicion, type Borrador, type CampoOpc,
} from '../util/asistente'
import { esCero, esPositivo, sumar } from '../util/importes'
import { conPunto, etiqueta, listaDeMeses, mesAnterior, mostrarFecha, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'
import { fraseFallo, fueRechazada, type DestinoAccion, type Operacion } from '../util/mensajes'

/** Borradores del asistente, solo en la memoria de la aplicación: sobreviven a la navegación normal, no a cerrar la app. */
const borradores = new Map<string, Borrador>()

const PASOS = ['Movimientos', 'Datos al cierre', 'Gastos básicos', 'Revisar y analizar']

/** Una ayuda corta y plegada: está a un toque, pero no le gana espacio a lo que se está pidiendo. */
export function AyudaBreve({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <details className="ayuda-breve">
      <summary>{titulo}</summary>
      <p>{children}</p>
    </details>
  )
}

/**
 * El avance del asistente: «Paso N de 4», una barra, y los cuatro pasos como botones (se puede ir a cualquiera). Los pasos anteriores al actual se marcan
 * como vistos con un icono y con texto, no solo con color. Es solo presentación: no decide qué paso toca ni qué falta.
 */
export function ProgresoDelAsistente({ paso, irA }: { paso: number; irA: (n: number) => void }) {
  const nombre = PASOS[paso - 1]
  return (
    <>
      <div className="progreso">
        <p className="progreso-texto" aria-live="polite">
          Paso {paso} de {PASOS.length} · {nombre}
        </p>
        <div
          className="progreso-barra"
          role="progressbar"
          aria-label="Avance del asistente"
          aria-valuemin={1}
          aria-valuemax={PASOS.length}
          aria-valuenow={paso}
          aria-valuetext={`Paso ${paso} de ${PASOS.length}: ${nombre}`}
        >
          <span style={{ width: `${(paso / PASOS.length) * 100}%` }} />
        </div>
      </div>
      <nav className="pasos" aria-label="Pasos para analizar">
        {PASOS.map((n, i) => {
          const visto = paso > i + 1
          return (
            <button
              key={n}
              type="button"
              className={`paso ${paso === i + 1 ? 'actual' : ''} ${visto ? 'visto' : ''}`}
              aria-current={paso === i + 1 ? 'step' : undefined}
              onClick={() => irA(i + 1)}
            >
              <span className="paso-numero">{visto ? <IconoCheck /> : i + 1}</span>
              <span className="paso-nombre">{n}</span>
              {visto && <span className="solo-lectores"> (visto)</span>}
            </button>
          )
        })}
      </nav>
    </>
  )
}

type FaseOp = 'EN_CURSO' | 'ERROR' | 'HECHO'
interface EstadoOp {
  fase: FaseOp
  error?: ApiError
}
type Ops = Partial<Record<Operacion, EstadoOp>>

/**
 * «Analizar un mes»: comprueba lo que de verdad falta, aprovecha lo ya registrado y pide solo lo que falta. Guardar, cerrar y analizar
 * son tres acciones separadas y explícitas: ninguna se hace sola ni se repite sola, y cada una dice si se completó.
 */
export function Analizar() {
  const { mes: mesActual, fechaNegocio, errorContexto } = useMesSeleccionado()
  const [params, setParams] = useSearchParams()
  if (errorContexto) return <CajaError error={errorContexto} />
  if (!mesActual || !fechaNegocio) return <Cargando />
  const pedido = params.get('mes')
  const mes = pedido && /^\d{4}-(0[1-9]|1[0-2])$/.test(pedido) ? pedido : mesAnterior(mesActual)
  return <Asistente key={mes} mes={mes} mesActual={mesActual} fechaNegocio={fechaNegocio} cambiarMes={(m) => setParams({ mes: m })} />
}

function Asistente({ mes, mesActual, fechaNegocio, cambiarMes }: { mes: string; mesActual: string; fechaNegocio: string; cambiarMes: (m: string) => void }) {
  const navegar = useNavigate()
  const req = useRequisitos(mes)
  const catalogo = useCatalogo()
  const [paso, setPaso] = useState<number | null>(null)
  const [borrador, setBorradorEstado] = useState<Borrador | null>(borradores.get(mes) ?? null)
  const [ops, setOps] = useState<Ops>({})
  const [resultado, setResultado] = useState<Analisis | null>(null)
  const [analisisExistente, setAnalisisExistente] = useState<number | null>(null)
  const r = req.datos

  const setBorrador = useCallback(
    (b: Borrador) => {
      borradores.set(mes, b)
      setBorradorEstado(b)
    },
    [mes],
  )

  useEffect(() => {
    if (r && borrador === null) setBorrador(borradorInicial(r))
  }, [r, borrador, setBorrador])
  useEffect(() => {
    if (r && paso === null) setPaso(r.estado === 'CERRADO' ? 4 : 1)
  }, [r, paso])

  const encabezado = (
    <div className="encabezado">
      <div>
        <p className="saludo">Analizar</p>
        <h1 className="titulo-mes">{mostrarMes(mes)}</h1>
      </div>
      <SelectorMes valor={mes} alCambiar={cambiarMes} />
    </div>
  )

  if (req.error && !r) {
    return (
      <section>
        {encabezado}
        <CajaError error={req.error} alReintentar={req.recargar} />
      </section>
    )
  }
  if (!r || borrador === null || paso === null) {
    return (
      <section>
        {encabezado}
        <Cargando />
      </section>
    )
  }

  if (!r.mesTerminado) {
    return (
      <section>
        {encabezado}
        <Aviso>
          {mostrarMes(mes)} todavía no termina. Podrás analizarlo cuando termine el mes: así sabremos que ya registraste todo.{' '}
          <Link to="/movimientos">Registrar movimientos</Link>
        </Aviso>
      </section>
    )
  }

  const irA = (n: number) => setPaso(Math.min(4, Math.max(1, n)))
  const compartido = { r, mes, borrador, setBorrador }

  return (
    <section className="asistente">
      {encabezado}
      <AvisoDeDerecho />
      <ProgresoDelAsistente paso={paso} irA={irA} />

      {paso === 1 && <PasoMovimientos r={r} mes={mes} siguiente={() => irA(2)} />}
      {paso === 2 && (
        <PasoDatos {...compartido} mesActual={mesActual} atras={() => irA(1)} siguiente={() => irA(3)} />
      )}
      {paso === 3 &&
        (usaPromedio(r) ? (
          <PasoPromedio r={r} mes={mes} atras={() => irA(2)} siguiente={() => irA(4)} />
        ) : (
          <PasoGastos {...compartido} categorias={catalogo.datos?.categorias ?? []} atras={() => irA(2)} siguiente={() => irA(4)} />
        ))}
      {paso === 4 && (
        <PasoRevisar
          {...compartido}
          fechaNegocio={fechaNegocio}
          ops={ops}
          setOps={setOps}
          resultado={resultado}
          setResultado={setResultado}
          analisisExistente={analisisExistente}
          setAnalisisExistente={setAnalisisExistente}
          recargar={req.recargar}
          irA={irA}
          alAccion={(d) => accionDestino(d, irA, navegar)}
          atras={() => irA(3)}
        />
      )}
    </section>
  )
}

/** Carga los requisitos del mes (solo lectura) con recarga explícita. */
function useRequisitos(mes: string) {
  const [estado, setEstado] = useState<{ datos: RequisitosAnalisis | null; error: ApiError | null }>({ datos: null, error: null })
  const [version, setVersion] = useState(0)
  useEffect(() => {
    let vigente = true
    svc
      .requisitosAnalisis(mes)
      .then((datos) => vigente && setEstado({ datos, error: null }))
      .catch((e) => vigente && setEstado((s) => ({ datos: s.datos, error: aApiError(e) })))
    return () => {
      vigente = false
    }
  }, [mes, version])
  return { ...estado, recargar: () => setVersion((v) => v + 1) }
}

function accionDestino(d: DestinoAccion, irA: (n: number) => void, navegar: (ruta: string) => void) {
  if (d === 'SALDOS') irA(2)
  else if (d === 'GASTOS') irA(3)
  else if (d === 'CERRAR') irA(4)
  else if (d === 'MOVIMIENTOS') navegar('/movimientos')
  else navegar('/periodos')
}

// ------------------------------------------------------------------------------------------------------------- paso 1

function PasoMovimientos({ r, mes, siguiente }: { r: RequisitosAnalisis; mes: string; siguiente: () => void }) {
  const m = r.movimientos
  return (
    <div className="tarjeta">
      <h2>¿Ya registraste todo lo de {mostrarMes(mes)}?</h2>
      <AyudaBreve titulo="¿Por qué lo preguntamos?">El análisis solo mira lo que registraste. Si falta algo, el resultado puede verse mejor o peor que tu situación real.</AyudaBreve>
      {m.cantidad === 0 ? (
        <Aviso tono="alerta">
          {mostrarMes(mes)} no tiene movimientos registrados. Sin dinero que entra no se puede calcular el análisis. Si sí tuviste ingresos y gastos, regístralos
          primero.
        </Aviso>
      ) : (
        <p>
          Encontramos <strong>{m.cantidad}</strong> {m.cantidad === 1 ? 'movimiento' : 'movimientos'}: entró <strong>{mostrarImporte(m.ingresosNetos)}</strong> y salió{' '}
          <strong>{mostrarImporte(m.egresosTotales)}</strong> (gastos y pagos de deuda).
        </p>
      )}
      <p className="nota">Que haya movimientos no significa que estén todos. Revisa que no falte nada del mes antes de seguir.</p>
      {r.estado === 'CERRADO' && (
        <Aviso>
          {mostrarMes(mes)} está cerrado: para agregar o corregir movimientos hay que reabrirlo en <Link to="/periodos">Cerrar mes y saldos</Link>. Corregir los
          datos al cierre (siguiente paso) no necesita reabrirlo.
        </Aviso>
      )}
      <p className="acciones">
        <Link className="boton secundario" to="/movimientos">
          Ver o registrar movimientos
        </Link>
        <button type="button" onClick={siguiente}>
          Siguiente
        </button>
      </p>
    </div>
  )
}

// ------------------------------------------------------------------------------------------------------------- paso 2

interface PropsPaso {
  r: RequisitosAnalisis
  mes: string
  borrador: Borrador
  setBorrador: (b: Borrador) => void
}

function CampoMonto({ etiqueta: texto, ayuda, valor, alCambiar }: { etiqueta: string; ayuda?: string; valor: string; alCambiar: (v: string) => void }) {
  return (
    <Campo etiqueta={texto} ayuda={ayuda}>
      <input value={valor} onChange={(e) => alCambiar(e.target.value)} inputMode="decimal" placeholder="0.00" />
    </Campo>
  )
}

function CampoOpcional({
  etiqueta: texto, ayuda, textoNo, campo, alCambiar,
}: { etiqueta: string; ayuda?: string; textoNo: string; campo: CampoOpc; alCambiar: (c: CampoOpc) => void }) {
  return (
    <div className="campo-opcional">
      <Campo etiqueta={texto} ayuda={ayuda}>
        <input
          value={campo.no ? '' : campo.valor}
          disabled={campo.no}
          onChange={(e) => alCambiar({ valor: e.target.value, no: false })}
          inputMode="decimal"
          placeholder={campo.no ? '0 (declaraste que no tienes)' : '0.00'}
        />
      </Campo>
      <label className="campo casilla">
        <input type="checkbox" checked={campo.no} onChange={(e) => alCambiar({ valor: '', no: e.target.checked })} />
        <span>{textoNo}</span>
      </label>
    </div>
  )
}

function PasoDatos({
  r, mes, borrador: b, setBorrador, mesActual, atras, siguiente,
}: PropsPaso & { mesActual: string; atras: () => void; siguiente: () => void }) {
  const [confirmandoHoy, setConfirmandoHoy] = useState(false)
  const [errorHoy, setErrorHoy] = useState<ApiError | null>(null)
  const { valores, problemas } = valoresDe(b)
  const total = valores ? totalBienes(valores) : null
  const cambios = cambiosFrente(b, r)

  async function usarHoy() {
    setErrorHoy(null)
    setConfirmandoHoy(false)
    try {
      const s = await svc.saldosSugeridos(mes)
      const v = valoresDePosicion(s.posicion)
      if (!v) throw new ApiError(0, 'DESCONOCIDO', 'Los valores registrados hoy no cuadran entre sí; escríbelos a mano.')
      setBorrador(conValores(b, v, 'HOY', s.fechaConsulta))
    } catch (e) {
      setErrorHoy(aApiError(e))
    }
  }

  return (
    <div className="tarjeta">
      <h2>Datos al cierre de {mostrarFecha(r.fechaSaldoEsperada)}</h2>
      <p>Cuéntanos cómo estabas el último día de {mostrarMes(mes)}. Si algo no lo tienes, márcalo: así sabemos que no es un olvido.</p>
      <AyudaBreve titulo="¿Para qué piden estos datos?">Para comparar lo que tenías con lo que debías el último día del mes. Si no tienes algo, márcalo en lugar de dejarlo en blanco.</AyudaBreve>

      {r.saldos && !r.saldos.requiereReconfirmacion && (
        <Aviso tono="ok">
          Ya declaraste estos datos el {conPunto(mostrarInstante(r.saldos.capturadoEn))} Si cambias algo, se reemplazarán cuando elijas guardar en el último paso.
        </Aviso>
      )}
      {r.saldos?.requiereReconfirmacion && (
        <Aviso tono="alerta">Reabriste este mes: revisa los datos y confírmalos de nuevo (se guardan en el último paso).</Aviso>
      )}
      {b.origen === 'HOY' && (
        <Aviso tono="alerta">
          Estos valores son de <strong>hoy ({b.fechaOfrecidos ? mostrarFecha(b.fechaOfrecidos) : 'hoy'})</strong>, no del cierre de {mostrarMes(mes)}. Corrige lo que haya cambiado.
        </Aviso>
      )}

      <p>
        <button type="button" className="secundario" onClick={() => setConfirmandoHoy(true)}>
          Usar lo que tengo registrado hoy
        </button>
      </p>
      {confirmandoHoy && (
        <div className="caja alerta" role="alertdialog" aria-label="Confirmar valores de hoy">
          <p>
            Esto carga lo que tienes registrado <strong>hoy</strong> en «Mis cuentas»
            {mes !== mesActual ? `, no lo que tenías al cierre de ${mostrarMes(mes)}` : ''}. Úsalo solo como punto de partida y corrige lo que haya cambiado.
          </p>
          <p className="acciones">
            <button type="button" onClick={() => void usarHoy()}>
              Usar de todos modos
            </button>
            <button type="button" className="secundario" onClick={() => setConfirmandoHoy(false)}>
              Cancelar
            </button>
          </p>
        </div>
      )}
      <CajaError error={errorHoy} />

      <fieldset className="grupo-campos">
      <legend>Lo que tenías</legend>
      <CampoMonto
        etiqueta="¿Cuánto dinero tenías disponible?"
        ayuda="Efectivo y cuentas a las que puedes llegar rápido."
        valor={b.liquido}
        alCambiar={(v) => setBorrador({ ...b, liquido: v })}
      />
      <CampoOpcional
        etiqueta="De ese dinero, ¿cuánto separaste para emergencias?"
        ayuda="Es una parte del dinero de arriba: no se suma otra vez."
        textoNo="No separé dinero para emergencias"
        campo={b.reserva}
        alCambiar={(c) => setBorrador({ ...b, reserva: c })}
      />
      <CampoOpcional
        etiqueta="¿Cuánto tenías en inversiones?"
        textoNo="No tengo inversiones"
        campo={b.inversiones}
        alCambiar={(c) => setBorrador({ ...b, inversiones: c })}
      />
      <CampoOpcional
        etiqueta="¿Cuánto valían tus otros bienes?"
        ayuda="Casa, auto u otras cosas de valor. No repitas aquí el dinero ni las inversiones."
        textoNo="No tengo otros bienes"
        campo={b.otros}
        alCambiar={(c) => setBorrador({ ...b, otros: c })}
      />
      </fieldset>
      <fieldset className="grupo-campos">
      <legend>Lo que debías</legend>
      <CampoOpcional
        etiqueta="¿Cuánto debías en total?"
        ayuda="Tarjetas, préstamos, hipoteca…"
        textoNo="No debía nada de esto"
        campo={b.deudas}
        alCambiar={(c) => setBorrador({ ...b, deudas: c })}
      />
      <CampoOpcional
        etiqueta="¿Debías algo más?"
        ayuda="Por ejemplo, un préstamo de un familiar."
        textoNo="No debía otras cosas"
        campo={b.pasivos}
        alCambiar={(c) => setBorrador({ ...b, pasivos: c })}
      />
      <CampoOpcional
        etiqueta="¿Cuánto pagas al mes por tus deudas?"
        ayuda="La suma de las cuotas mensuales previstas. No son los pagos reales del mes."
        textoNo="No pago deudas cada mes"
        campo={b.cuotas}
        alCambiar={(c) => setBorrador({ ...b, cuotas: c })}
      />
      </fieldset>

      {valores && total !== null && (
        <p className="composicion" aria-live="polite">
          Tus bienes suman <strong>{mostrarImporte(total)}</strong> ({mostrarImporte(valores.liquidos)} de dinero + {mostrarImporte(valores.inversiones)} de inversiones +{' '}
          {mostrarImporte(valores.otros)} de otros bienes; la reserva ya está dentro del dinero). Tus deudas suman{' '}
          <strong>{mostrarImporte(sumar(valores.deudas, valores.pasivos))}</strong>.
        </p>
      )}
      {problemas.length > 0 && (
        <div className="caja info">
          <p>Para seguir falta:</p>
          <ul>
            {problemas.map((p) => (
              <li key={p}>{p}</li>
            ))}
          </ul>
        </div>
      )}
      {cambios.length > 0 && (
        <p className="nota">
          Cambiaste {cambios.length} {cambios.length === 1 ? 'dato' : 'datos'} frente a lo ya guardado; verás el detalle antes de guardar.
        </p>
      )}
      <p className="acciones">
        <button type="button" className="secundario" onClick={atras}>
          Atrás
        </button>
        <button type="button" disabled={problemas.length > 0} onClick={siguiente}>
          Siguiente
        </button>
      </p>
    </div>
  )
}

// ------------------------------------------------------------------------------------------------------------- paso 3

async function cargarGastosBasicos(mes: string, esenciales: Set<string>): Promise<Movimiento[]> {
  const salida: Movimiento[] = []
  for (let pagina = 0; ; pagina++) {
    const p = await svc.movimientos({ mes, tipo: 'GASTO', pagina, tamano: 100 })
    salida.push(...p.elementos.filter((m) => m.categoria !== null && esenciales.has(m.categoria)))
    if (pagina + 1 >= p.totalPaginas) return salida
  }
}

function PasoGastos({
  r, mes, borrador: b, setBorrador, categorias, atras, siguiente,
}: PropsPaso & { categorias: Array<{ codigo: string; esencial: boolean }>; atras: () => void; siguiente: () => void }) {
  const [lista, setLista] = useState<Movimiento[] | null>(null)
  const [errorLista, setErrorLista] = useState<ApiError | null>(null)
  const [verLista, setVerLista] = useState(false)
  const [escribiendo, setEscribiendo] = useState(b.estimadoDecidido && b.estimado !== '')
  const revision = new Map(r.gastosBasicosDelMes.porCategoria.map((c) => [c.categoria, c.revision]))

  useEffect(() => {
    if (categorias.length === 0) return
    let vigente = true
    cargarGastosBasicos(mes, new Set(categorias.filter((c) => c.esencial).map((c) => c.codigo)))
      .then((l) => vigente && setLista(l))
      .catch((e) => vigente && setErrorLista(aApiError(e)))
    return () => {
      vigente = false
    }
  }, [mes, categorias])

  const hayGastos = r.gastosBasicosDelMes.porCategoria.length > 0
  const sugerencia = lista ? sugerenciaDeSeleccion(lista, b.excluidos) : r.gastosBasicosDelMes.total
  const { valores } = valoresDe(b)
  const estado = estadoEstimado(b, valores?.cuotas ?? null)
  const estimadoNumero = b.estimado
  const meses = r.historial.meses.map((m) => `${listaDeMeses([m.mes])}: ${m.estado === 'CERRADO' ? 'cerrado' : m.estado === 'ABIERTO' ? 'abierto' : 'sin registrar'}`)

  function alternar(id: number) {
    setBorrador({ ...b, excluidos: b.excluidos.includes(id) ? b.excluidos.filter((x) => x !== id) : [...b.excluidos, id], estimadoDecidido: false })
  }

  return (
    <div className="tarjeta">
      <h2>Tus gastos básicos</h2>
      <AyudaBreve titulo="¿Por qué piden los gastos básicos?">Sirven para estimar cuántos meses podría cubrir tu reserva de emergencia.</AyudaBreve>
      <p>
        Para saber cuántos meses te dura tu reserva, el modelo necesita cuánto necesitas al mes para lo básico. No usamos un promedio porque los tres meses
        anteriores no están todos cerrados ({meses.join(', ')}).
      </p>
      {r.saldos?.gastoEsencialEstimado != null && (
        <p className="nota">Tienes guardada una estimación de {mostrarImporte(r.saldos.gastoEsencialEstimado)} al mes. Puedes mantenerla o cambiarla.</p>
      )}

      {hayGastos ? (
        <>
          <p className="pregunta">
            Con tus movimientos de {mostrarMes(mes)} identificamos <strong>{mostrarImporte(sugerencia)}</strong> de gastos básicos. ¿Representa lo que normalmente necesitas
            al mes?
          </p>
          <p className="nota">
            Solo cuentan gastos de vivienda, alimentación, transporte, servicios, salud y educación; no los ingresos ni los pagos de deuda. Un recibo que se paga cada
            dos meses o un gasto fuera de lo normal puede hacer que esta cifra no represente tu mes habitual: en ese caso ajústala.
          </p>
          <p className="acciones">
            <button
              type="button"
              onClick={() => {
                setBorrador({ ...b, estimado: sugerencia, estimadoDecidido: true, ceroConfirmado: false, soloDeudaAceptado: false })
                setEscribiendo(false)
              }}
            >
              Sí, usar {mostrarImporte(sugerencia)}
            </button>
            <button type="button" className="secundario" onClick={() => setEscribiendo(true)}>
              Escribir otra cifra
            </button>
            <button type="button" className="secundario" onClick={() => setVerLista((v) => !v)} aria-expanded={verLista}>
              {verLista ? 'Ocultar lo que incluye' : 'Ver qué incluye'}
            </button>
          </p>
          {verLista && (
            <div className="lista-basicos">
              <p className="nota">
                Quita los movimientos que no representen tu gasto habitual. Esto solo ajusta esta cifra: tus movimientos y sus categorías no cambian.
              </p>
              <CajaError error={errorLista} />
              {!lista && !errorLista && <Cargando />}
              {lista && (
                <ul className="lista">
                  {lista.map((m) => (
                    <li key={m.id} className="fila">
                      <label className="campo casilla">
                        <input type="checkbox" checked={!b.excluidos.includes(m.id)} onChange={() => alternar(m.id)} />
                        <span>
                          {mostrarFecha(m.fecha)} · {etiqueta(m.categoria)}
                          {m.concepto ? ` · ${m.concepto}` : ''} · <strong>{mostrarImporte(m.monto)}</strong>
                          {revision.get(m.categoria ?? '') === 'POR_REVISAR' && <em className="por-revisar"> (Por revisar: ¿es parte de lo básico?)</em>}
                        </span>
                      </label>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </>
      ) : (
        <Aviso>
          No hay gastos básicos registrados en {mostrarMes(mes)}. Eso no significa que no los tengas: escribe cuánto necesitas al mes para lo básico (luz, agua,
          vivienda, comida, transporte…).
        </Aviso>
      )}

      {(escribiendo || !hayGastos) && (
        <CampoMonto
          etiqueta="Gasto básico mensual habitual"
          ayuda="Es una estimación tuya: no se agrega ningún gasto ni se modifica ningún movimiento."
          valor={estimadoNumero}
          alCambiar={(v) => setBorrador({ ...b, estimado: v, estimadoDecidido: v.trim() !== '', ceroConfirmado: false, soloDeudaAceptado: false })}
        />
      )}

      {b.estimadoDecidido && esCero(b.estimado) && (
        <div className="caja alerta">
          <label className="campo casilla">
            <input type="checkbox" checked={b.ceroConfirmado} onChange={(e) => setBorrador({ ...b, ceroConfirmado: e.target.checked })} />
            <span>Confirmo que no tengo gastos básicos mensuales</span>
          </label>
          {valores && esPositivo(valores.cuotas) && b.ceroConfirmado && (
            <label className="campo casilla">
              <input type="checkbox" checked={b.soloDeudaAceptado} onChange={(e) => setBorrador({ ...b, soloDeudaAceptado: e.target.checked })} />
              <span>Entiendo que mi referencia de gasto quedará formada solo por mis pagos mensuales de deuda</span>
            </label>
          )}
        </div>
      )}
      {estado.avisos.map((a) => (
        <Aviso key={a} tono="alerta">
          {a}
        </Aviso>
      ))}
      {estado.falta && b.estimadoDecidido && <p className="nota">{estado.falta}</p>}

      <p className="acciones">
        <button type="button" className="secundario" onClick={atras}>
          Atrás
        </button>
        <button type="button" disabled={!estado.puedeContinuar} onClick={siguiente}>
          Siguiente
        </button>
      </p>
    </div>
  )
}

/** Paso 3 cuando el modelo usa el promedio de tres meses cerrados: se explica de dónde sale; NO se pide un estimado que se ignoraría. */
function PasoPromedio({ r, mes, atras, siguiente }: { r: RequisitosAnalisis; mes: string; atras: () => void; siguiente: () => void }) {
  const meses = listaDeMeses(r.historial.meses.map((m) => m.mes))
  return (
    <div className="tarjeta">
      <h2>Tus gastos básicos</h2>
      <p>
        Para {mostrarMes(mes)} el modelo usa el promedio de {meses}, porque los tres meses están cerrados:{' '}
        <strong>{mostrarImporte(r.historial.promedioEsencial)}</strong> al mes.
      </p>
      <p>
        Incluye los gastos de vivienda, alimentación, transporte, servicios, salud y educación de esos meses. No incluye ingresos ni pagos de deuda, que se cuentan aparte.
      </p>
      <p className="nota">
        Es un cálculo con los movimientos de esos meses: no es una cifra que tú hayas confirmado y no usa la revisión de {mostrarMes(mes)}. No necesitas escribir un
        estimado: mientras esos tres meses sigan cerrados, el modelo ignoraría cualquiera que escribas.
      </p>
      {r.saldos?.gastoEsencialEstimado != null && (
        <p className="nota">Tienes guardado un estimado de {mostrarImporte(r.saldos.gastoEsencialEstimado)}; se conserva, pero ahora no se usa.</p>
      )}
      <p className="acciones">
        <button type="button" className="secundario" onClick={atras}>
          Atrás
        </button>
        <button type="button" onClick={siguiente}>
          Siguiente
        </button>
      </p>
    </div>
  )
}

// ------------------------------------------------------------------------------------------------------------- paso 4

interface PropsRevisar extends PropsPaso {
  fechaNegocio: string
  ops: Ops
  setOps: (f: (o: Ops) => Ops) => void
  resultado: Analisis | null
  setResultado: (a: Analisis | null) => void
  analisisExistente: number | null
  setAnalisisExistente: (id: number | null) => void
  recargar: () => void
  irA: (n: number) => void
  alAccion: (d: DestinoAccion) => void
  atras: () => void
}

function PasoRevisar(p: PropsRevisar) {
  const { r, mes, borrador: b, setBorrador, ops, setOps, resultado, setResultado, analisisExistente, setAnalisisExistente, recargar, irA, alAccion, atras } = p
  const [confirmandoCierre, setConfirmandoCierre] = useState(false)
  const solicitud = solicitudDe(b, r)
  const pendiente = hayQueGuardar(b, r)
  const cambios = cambiosFrente(b, r)
  const { valores } = valoresDe(b)
  const promedio = usaPromedio(r)

  const marcar = (op: Operacion, fase: FaseOp, error?: ApiError) => setOps((o) => ({ ...o, [op]: { fase, error } }))

  async function guardar() {
    if (!solicitud) return
    marcar('guardar', 'EN_CURSO')
    try {
      await svc.declararSaldos(mes, solicitud)
      marcar('guardar', 'HECHO')
      setBorrador({ ...b, base: valores ?? b.base, origen: 'GUARDADO' })
      recargar()
    } catch (e) {
      const err = aApiError(e)
      marcar('guardar', 'ERROR', err)
      if (!fueRechazada(err)) recargar() // resultado desconocido: se vuelve a leer el estado real
    }
  }

  async function cerrar() {
    setConfirmandoCierre(false)
    marcar('cerrar', 'EN_CURSO')
    try {
      await svc.cerrarPeriodo(mes)
      marcar('cerrar', 'HECHO')
      recargar()
    } catch (e) {
      const err = aApiError(e)
      marcar('cerrar', 'ERROR', err)
      recargar() // cerrar es una operación en dos tiempos (cerrar y leer): siempre se revisa el estado real
    }
  }

  async function analizar() {
    marcar('analizar', 'EN_CURSO')
    let antes = -1
    try {
      antes = (await svc.analisisDelPeriodo(mes, 0, 1)).total
    } catch {
      /* si no se puede leer, no se podrá comprobar un posible duplicado: se avisa abajo */
    }
    try {
      const a = await svc.calcularAnalisis(mes)
      setResultado(a)
      marcar('analizar', 'HECHO')
    } catch (e) {
      const err = aApiError(e)
      if (!fueRechazada(err)) {
        // Sin respuesta clara: se comprueba si el análisis llegó a generarse antes de permitir otro intento (no se duplica).
        try {
          const lista = await svc.analisisDelPeriodo(mes, 0, 1)
          if (antes >= 0 && lista.total > antes && lista.elementos[0]) {
            setAnalisisExistente(lista.elementos[0].id)
            marcar('analizar', 'HECHO')
            recargar()
            return
          }
        } catch {
          /* queda como error sin confirmar */
        }
      }
      marcar('analizar', 'ERROR', err)
      recargar()
    }
  }

  const fuenteTexto = promedio
    ? `Promedio de ${listaDeMeses(r.historial.meses.map((m) => m.mes))} (los tres meses están cerrados): ${mostrarImporte(r.historial.promedioEsencial)} al mes. Se calculó con tus movimientos de esos meses (vivienda, alimentación, transporte, servicios, salud y educación); no es una cifra que tú hayas confirmado ni usa la revisión de ${mostrarMes(mes)}.`
    : `Tu estimación: ${b.estimadoDecidido ? mostrarImporte(b.estimado) : '—'} al mes${pendiente ? ' (sin guardar)' : ''}. La cifra es estimada.`

  const ref = r.referencia

  return (
    <div className="tarjeta">
      <h2>Revisar y analizar</h2>
      <dl className="resumen-datos">
        <dt>Movimientos</dt>
        <dd>
          {r.movimientos.cantidad} · entró {mostrarImporte(r.movimientos.ingresosNetos)}, salió {mostrarImporte(r.movimientos.egresosTotales)}
        </dd>
        <dt>Datos al cierre de {mostrarFecha(r.fechaSaldoEsperada)}</dt>
        <dd>
          {valores
            ? `Dinero ${mostrarImporte(valores.liquidos)} (reserva ${mostrarImporte(valores.reserva)} dentro), inversiones ${mostrarImporte(valores.inversiones)}, otros bienes ${mostrarImporte(valores.otros)}; debías ${mostrarImporte(valores.deudas)} y pagas ${mostrarImporte(valores.cuotas)} al mes por deudas.`
            : 'Incompletos: vuelve al paso 2.'}
          {b.origen === 'HOY' && <strong> Valores cargados de hoy, no del cierre.</strong>}
        </dd>
        <dt>Gasto básico mensual</dt>
        <dd>{fuenteTexto}</dd>
        {!pendiente && ref.disponible && (
          <>
            <dt>Referencia para tu reserva</dt>
            <dd>
              {mostrarImporte(ref.gastoReferenciaMensual)} al mes = gastos básicos {mostrarImporte(ref.gastoEsencialMensual)} + pagos de deuda {mostrarImporte(ref.cuotasPrevistas)}.
              {ref.gastoEsencialMensual !== null && esCero(ref.gastoEsencialMensual) && ref.cuotasPrevistas !== null && esPositivo(ref.cuotasPrevistas) && ' La referencia está formada únicamente por tus pagos de deuda.'}
            </dd>
          </>
        )}
      </dl>

      {pendiente && cambios.length > 0 && (
        <div className="caja alerta">
          <p>Estos datos ya estaban guardados y se reemplazarán al guardar:</p>
          <ul>
            {cambios.map((c) => (
              <li key={c.campo}>
                {c.campo}: {c.antes === null ? 'sin dato' : mostrarImporte(c.antes)} → {mostrarImporte(c.despues)}
              </li>
            ))}
          </ul>
        </div>
      )}

      <ol className="operaciones">
        <li>
          <strong>1. Guardar los datos</strong>
          <EstadoOperacion op="guardar" estado={ops.guardar} hecho={!pendiente} textoHecho={r.saldos ? `Guardado el ${conPunto(mostrarInstante(r.saldos.capturadoEn))}` : 'Guardado.'} />
          {pendiente && (
            <p className="acciones">
              <button type="button" disabled={!solicitud || ops.guardar?.fase === 'EN_CURSO'} onClick={() => void guardar()}>
                {r.saldos ? 'Guardar cambios' : 'Guardar datos'}
              </button>
              {!solicitud && (
                <button type="button" className="secundario" onClick={() => irA(2)}>
                  Completar los pasos anteriores
                </button>
              )}
            </p>
          )}
        </li>
        <li>
          <strong>2. Cerrar {mostrarMes(mes)}</strong>
          {r.estado === 'CERRADO' ? (
            <p className="hecho">Cerrado{r.cerradoEn ? ` el ${conPunto(mostrarInstante(r.cerradoEn))}` : '.'} Corregir los datos al cierre no necesita reabrirlo; corregir movimientos sí.</p>
          ) : (
            <>
              <EstadoOperacion op="cerrar" estado={ops.cerrar} hecho={false} textoHecho="" />
              <p className="nota">Cerrar significa que ya terminaste de registrar este mes. Es un paso aparte del análisis.</p>
              <p className="acciones">
                <button type="button" disabled={pendiente || !r.listoParaCerrar || ops.cerrar?.fase === 'EN_CURSO'} onClick={() => setConfirmandoCierre(true)}>
                  Cerrar {mostrarMes(mes)}…
                </button>
              </p>
              {confirmandoCierre && (
                <div className="caja alerta" role="alertdialog" aria-label="Confirmar el cierre del mes">
                  <p>
                    Al cerrar {mostrarMes(mes)}, sus movimientos quedarán <strong>bloqueados hasta que reabras el mes</strong>. Esto solo cierra el mes: el análisis se genera en
                    el paso siguiente.
                  </p>
                  <p className="acciones">
                    <button type="button" onClick={() => void cerrar()}>
                      Sí, cerrar {mostrarMes(mes)}
                    </button>
                    <button type="button" className="secundario" onClick={() => setConfirmandoCierre(false)}>
                      Cancelar
                    </button>
                  </p>
                </div>
              )}
            </>
          )}
        </li>
        <li>
          <strong>3. Generar el análisis</strong>
          <EstadoOperacion op="analizar" estado={ops.analizar} hecho={false} textoHecho="" />
          {analisisExistente !== null && (
            <Aviso tono="ok">
              El análisis sí se generó, aunque no recibimos la respuesta. <Link to={`/analisis/${analisisExistente}`}>Ver el análisis</Link>.
            </Aviso>
          )}
          {!resultado && analisisExistente === null && (
            <p className="acciones">
              <button type="button" disabled={pendiente || r.estado !== 'CERRADO' || !r.puedeAnalizar || ops.analizar?.fase === 'EN_CURSO'} onClick={() => void analizar()}>
                {ops.analizar?.fase === 'EN_CURSO' ? 'Generando…' : 'Generar análisis'}
              </button>
            </p>
          )}
        </li>
      </ol>

      {pendiente ? (
        <p className="nota">Guarda los datos para comprobar, con lo guardado, qué falta antes de cerrar y analizar.</p>
      ) : (
        <MotivosPendientes
          codigos={r.motivos.map((m) => m.codigo)}
          ignorar={r.estado === 'ABIERTO' ? ['PERIODO_NO_CERRADO'] : []}
          contexto={{ mes, fuente: ref.fuente, mesesHistorial: listaDeMeses(r.historial.meses.map((m) => m.mes)) }}
          alAccion={alAccion}
        />
      )}
      {!pendiente && r.estado === 'ABIERTO' && r.listoParaCerrar && <Aviso tono="ok">Todo está listo para cerrar {mostrarMes(mes)} y analizarlo.</Aviso>}

      {resultado && <ResultadoCompacto a={resultado} mes={mes} />}

      <p className="acciones">
        <button type="button" className="secundario" onClick={atras}>
          Atrás
        </button>
      </p>
    </div>
  )
}

function EstadoOperacion({ op, estado, hecho, textoHecho }: { op: Operacion; estado: EstadoOp | undefined; hecho: boolean; textoHecho: string }) {
  return (
    <div aria-live="polite">
      {estado?.fase === 'EN_CURSO' && <p className="nota">En curso…</p>}
      {estado?.fase === 'ERROR' && estado.error && (
        <div className="caja error" role="alert">
          <p>{fraseFallo(estado.error, op)}</p>
          <details className="tecnicos">
            <summary>Detalles técnicos</summary>
            <p>
              <code>{estado.error.codigo}</code> {estado.error.estado ? `(${estado.error.estado})` : ''} {estado.error.message}
            </p>
          </details>
        </div>
      )}
      {hecho && textoHecho && <p className="hecho">{textoHecho}</p>}
    </div>
  )
}

/** La conclusión llana del análisis recién generado: una etiqueta con los niveles del motor y una frase. No calcula nada. */
function ConclusionCorta({ a, mes }: { a: Analisis; mes: string }) {
  const c = conclusionDelAnalisis(a, mes)
  return (
    <p className="conclusion-corta" data-conclusion={c.tono}>
      <Etiqueta tono={c.tono}>{c.titulo}</Etiqueta> <span>{c.texto}</span>
    </p>
  )
}

/** Resultado en lenguaje sencillo; el detalle completo (fórmulas, reglas activadas) está en la pantalla del análisis. */
function ResultadoCompacto({ a, mes }: { a: Analisis; mes: string }): ReactNode {
  const ind = a.indicadores
  return (
    <div className="resultado">
      <h3>Resultado de {mostrarMes(mes)}</h3>
      <ConclusionCorta a={a} mes={mes} />
      <p>
        Salud financiera: <strong>{etiqueta(a.resultado.salud.nivel)}</strong> ({mostrarImporte(a.resultado.salud.puntaje)} de 100). Riesgo:{' '}
        <strong>{etiqueta(a.resultado.riesgo.nivel)}</strong> ({mostrarImporte(a.resultado.riesgo.puntaje)} de 100).
      </p>
      <ul>
        <li>De cada 100 que entraron quedó el {mostrarImporte(ind.tasaExcedente.valorOriginal)} después de las salidas.</li>
        <li>Tus cuotas de deuda pesan el {mostrarImporte(ind.cargaDeuda.valorOriginal)} % de tus ingresos.</li>
        <li>Tu reserva cubre {mostrarImporte(ind.coberturaEmergencia.valorOriginal)} meses de gastos básicos y pagos de deuda.</li>
      </ul>
      {a.recomendaciones.length > 0 && (
        <>
          <h4>Qué puedes revisar</h4>
          <ul>
            {a.recomendaciones.map((rec) => (
              <li key={rec.codigo}>
                <strong>{etiqueta(rec.tipo)}:</strong> {rec.titulo}
              </li>
            ))}
          </ul>
        </>
      )}
      <p className="nota">Es una evaluación educativa de lo que registraste. El riesgo no es una probabilidad y no predice el futuro.</p>
      <p className="acciones">
        <Link className="boton" to={`/analisis/${a.id}`}>
          Ver el detalle completo
        </Link>
      </p>
    </div>
  )
}

