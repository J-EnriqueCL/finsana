import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import type { Periodo, Posicion, ProcedenciaSaldos, SaldosSolicitud } from '../api/tipos'
import { Aviso, Cargando, CajaError, Campo, Dato, SelectorMes, aApiError, useCarga } from '../components/ui'
import { Etiqueta } from '../diseno/componentes'
import { useMesSeleccionado } from '../hooks'
import { etiqueta, mostrarFecha, mostrarImporte, mostrarInstante, mostrarMes, normalizarImporte, ultimoDiaDelMes } from '../util/formato'

export function Periodos() {
  const { mes, setMes, errorContexto } = useMesSeleccionado()
  if (errorContexto) return <CajaError error={errorContexto} />
  if (!mes) return <Cargando />
  return <Detalle mes={mes} setMes={setMes} />
}

function Detalle({ mes, setMes }: { mes: string; setMes: (m: string) => void }) {
  const periodo = useCarga(() => svc.periodo(mes), [mes])
  const [error, setError] = useState<ApiError | null>(null)
  const [trabajando, setTrabajando] = useState(false)
  const p = periodo.datos

  async function cambiarEstado(accion: 'cerrar' | 'reabrir') {
    const texto =
      accion === 'cerrar'
        ? `¿Cerrar ${mostrarMes(mes)}? Confirmas que la captura del mes está completa; no podrás modificar sus movimientos hasta reabrirlo.`
        : `¿Reabrir ${mostrarMes(mes)}? Sus saldos se conservan pero quedarán pendientes de reconfirmar, y los análisis ya calculados no cambian.`
    if (!window.confirm(texto)) return
    setError(null)
    setTrabajando(true)
    try {
      if (accion === 'cerrar') await svc.cerrarPeriodo(mes)
      else await svc.reabrirPeriodo(mes)
      periodo.recargar()
    } catch (e) {
      setError(aApiError(e))
    } finally {
      setTrabajando(false)
    }
  }

  return (
    <section>
      <div className="encabezado">
        <h1>Periodos</h1>
        <SelectorMes valor={mes} alCambiar={setMes} />
      </div>
      {periodo.cargando && <Cargando />}
      <CajaError error={periodo.error} alReintentar={periodo.recargar} />
      <CajaError error={error} />

      {p && (
        <>
          <div className="tarjeta tarjeta-mes" data-periodo={p.estado}>
            <h2>{mostrarMes(mes)}</h2>
            <p className="chips">
              <Etiqueta tono={p.estado === 'CERRADO' ? 'ok' : 'info'}>{etiqueta(p.estado)}</Etiqueta>
              {p.cerradoEn && <span className="chip">Cerrado el {mostrarInstante(p.cerradoEn)}</span>}
            </p>
            <p>
              {p.suficiencia.suficiente ? (
                <>Este periodo tiene lo necesario para un <strong>análisis definitivo</strong>. <Link to="/analisis">Ir a análisis</Link>.</>
              ) : (
                'Aún falta algo para un análisis definitivo (el periodo se puede consultar y cerrar igualmente):'
              )}
            </p>
            {!p.suficiencia.suficiente && (
              <ul>
                {p.suficiencia.motivos.map((m) => (
                  <li key={m.codigo}>{m.mensaje}</li>
                ))}
              </ul>
            )}
            <p className="acciones">
              {p.estado === 'ABIERTO' ? (
                <button type="button" disabled={trabajando} onClick={() => cambiarEstado('cerrar')}>
                  Cerrar mes
                </button>
              ) : (
                <button type="button" className="secundario" disabled={trabajando} onClick={() => cambiarEstado('reabrir')}>
                  Reabrir mes
                </button>
              )}
            </p>
            <p className="nota">Solo se pueden cerrar meses ya terminados. Un mes cerrado bloquea sus movimientos.</p>
          </div>

          {p.saldos && <SaldosDeclarados saldos={p.saldos} />}
          <FormularioSaldos key={p.mes} mes={p.mes} periodo={p} alGuardar={periodo.recargar} />
        </>
      )}
    </section>
  )
}

function SaldosDeclarados({ saldos }: { saldos: NonNullable<Periodo['saldos']> }) {
  const s = saldos.posicion
  return (
    <div className="tarjeta">
      <h2>Saldos declarados</h2>
      <p className="chips">
        <span className="chip">Al {mostrarFecha(saldos.fechaSaldo)}</span>
        <span className="chip">{etiqueta(saldos.procedencia)}</span>
        <span className="chip">Capturados el {mostrarInstante(saldos.capturadoEn)}</span>
        {saldos.requiereReconfirmacion && <span className="chip alerta">Pendiente de reconfirmar</span>}
      </p>
      {saldos.requiereReconfirmacion && (
        <Aviso tono="alerta">Reabriste este mes: revisa los valores y guárdalos de nuevo para reconfirmarlos antes de analizar.</Aviso>
      )}
      <div className="rejilla">
        <Dato etiqueta="Activos totales" valor={mostrarImporte(s.activosTotales)} />
        <Dato etiqueta="Activos líquidos" valor={mostrarImporte(s.activosLiquidos)} />
        <Dato etiqueta="Inversiones" valor={mostrarImporte(s.inversiones)} />
        <Dato etiqueta="Reserva de emergencia" valor={mostrarImporte(s.reservaEmergencia)} />
        <Dato etiqueta="Saldo de deudas" valor={mostrarImporte(s.saldoDeudas)} />
        <Dato etiqueta="Otros pasivos" valor={mostrarImporte(s.pasivosRegistrados)} />
        <Dato etiqueta="Pasivos totales" valor={mostrarImporte(s.pasivosTotales)} />
        <Dato etiqueta="Patrimonio" valor={mostrarImporte(s.patrimonio)} destacado={Number(s.patrimonio) < 0 ? 'negativo' : undefined} />
        <Dato etiqueta="Cuotas previstas" valor={mostrarImporte(s.cuotasPrevistas)} />
        <Dato etiqueta="Gasto esencial estimado" valor={mostrarImporte(saldos.gastoEsencialEstimado)} />
      </div>
    </div>
  )
}

type CampoSaldo = Exclude<keyof Posicion, 'pasivosTotales' | 'patrimonio'>
const CAMPOS: Array<[CampoSaldo, string, string?]> = [
  ['activosTotales', 'Activos totales', 'Incluye líquidos, inversiones y demás; la reserva está dentro.'],
  ['activosLiquidos', 'Activos líquidos'],
  ['inversiones', 'Inversiones'],
  ['reservaEmergencia', 'Reserva de emergencia', 'Parte de los activos líquidos; no se suma otra vez.'],
  ['saldoDeudas', 'Saldo de deudas'],
  ['pasivosRegistrados', 'Otros pasivos'],
  ['cuotasPrevistas', 'Cuotas mensuales previstas', 'No son pagos reales.'],
]

function aTexto(p: Posicion | undefined): Record<CampoSaldo, string> {
  return {
    activosTotales: p?.activosTotales ?? '',
    activosLiquidos: p?.activosLiquidos ?? '',
    inversiones: p?.inversiones ?? '',
    reservaEmergencia: p?.reservaEmergencia ?? '',
    saldoDeudas: p?.saldoDeudas ?? '',
    pasivosRegistrados: p?.pasivosRegistrados ?? '',
    cuotasPrevistas: p?.cuotasPrevistas ?? '',
  }
}

/**
 * Declaración de saldos del periodo. Los saldos actuales solo se OFRECEN como ayuda (botón explícito) y nunca se guardan
 * solos. La procedencia es CONFIRMADO_USUARIO si guardas exactamente los valores ofrecidos (o los ya declarados) sin
 * cambiarlos, y DECLARADO_USUARIO si escribes o modificas alguno.
 */
function FormularioSaldos({ mes, periodo, alGuardar }: { mes: string; periodo: Periodo; alGuardar: () => void }) {
  const previos = periodo.saldos
  const [valores, setValores] = useState<Record<CampoSaldo, string>>(aTexto(previos?.posicion))
  const [base, setBase] = useState<Record<CampoSaldo, string> | null>(previos ? aTexto(previos.posicion) : null)
  const [fecha, setFecha] = useState(previos?.fechaSaldo ?? ultimoDiaDelMes(mes))
  const [estimado, setEstimado] = useState(previos?.gastoEsencialEstimado ?? '')
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)
  const [ok, setOk] = useState(false)
  const [enviando, setEnviando] = useState(false)

  const sinCambios = base !== null && CAMPOS.every(([k]) => valores[k] === base[k])
  const procedencia: ProcedenciaSaldos = sinCambios ? 'CONFIRMADO_USUARIO' : 'DECLARADO_USUARIO'

  async function usarActuales() {
    setError(null)
    try {
      const s = await svc.saldosSugeridos(mes)
      const t = aTexto(s.posicion)
      setValores(t)
      setBase(t)
      setAviso(`Se cargaron tus saldos ACTUALES (de hoy, ${mostrarFecha(s.fechaConsulta)}) como punto de partida. Revísalos: deben ser los del cierre del mes.`)
    } catch (e) {
      setError(aApiError(e))
    }
  }

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAviso(null)
    setOk(false)
    const solicitud: Partial<SaldosSolicitud> = { fechaSaldo: fecha, procedencia }
    for (const [k, nombre] of CAMPOS) {
      const v = normalizarImporte(valores[k])
      if (v === null) return setAviso(`«${nombre}» debe ser un importe válido (0 o más, hasta 2 decimales).`)
      solicitud[k] = v
    }
    if (estimado.trim()) {
      const v = normalizarImporte(estimado)
      if (v === null) return setAviso('El gasto esencial estimado debe ser un importe válido.')
      solicitud.gastoEsencialEstimado = v
    }
    setEnviando(true)
    try {
      await svc.declararSaldos(mes, solicitud as SaldosSolicitud)
      setOk(true)
      setBase({ ...valores }) // lo guardado pasa a ser la base: guardar de nuevo sin cambios es una reconfirmación
      alGuardar()
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <form className="tarjeta" onSubmit={enviar}>
      <h2>{previos ? 'Reconfirmar o corregir saldos' : 'Declarar saldos del periodo'}</h2>
      <p className="nota">
        Para un análisis definitivo, la fecha debe ser el <strong>último día del mes</strong> y el periodo debe estar cerrado. Los saldos de hoy
        no se guardan como históricos a menos que los declares aquí.
      </p>
      <p>
        <button type="button" className="secundario" onClick={usarActuales}>
          Usar mis saldos actuales como punto de partida
        </button>
      </p>
      <div className="rejilla-form">
        <Campo etiqueta="Fecha de los saldos">
          <input type="date" value={fecha} onChange={(e) => setFecha(e.target.value)} required />
        </Campo>
        {CAMPOS.map(([k, nombre, ayuda]) => (
          <Campo key={k} etiqueta={nombre} ayuda={ayuda}>
            <input value={valores[k]} onChange={(e) => setValores({ ...valores, [k]: e.target.value })} inputMode="decimal" required placeholder="0.00" />
          </Campo>
        ))}
        <Campo etiqueta="Gasto esencial mensual estimado (opcional)" ayuda="Se usa como referencia solo si los 3 meses anteriores no están todos cerrados.">
          <input value={estimado} onChange={(e) => setEstimado(e.target.value)} inputMode="decimal" placeholder="0.00" />
        </Campo>
      </div>
      <p className="nota">
        Procedencia al guardar: <strong>{etiqueta(procedencia)}</strong>.
      </p>
      {aviso && <p className="caja alerta">{aviso}</p>}
      <CajaError error={error} />
      {ok && <p className="caja ok">Saldos guardados.</p>}
      <p className="acciones">
        <button type="submit" disabled={enviando}>
          {enviando ? 'Guardando…' : 'Guardar saldos'}
        </button>
      </p>
    </form>
  )
}
