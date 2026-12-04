import { useEffect, useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import type { BorradorPerfil, EnfoqueFinanciero, ModuloPerfil, NivelExplicacion, PerfilConsulta, VistaPreferida } from '../api/tipos'
import { Aviso, Cargando, CajaError, aApiError, useCarga } from '../components/ui'
import { tieneCapacidad } from '../api/capacidades'
import { UsoDeSugerencias } from '../components/UsoDeSugerencias'
import { BarraDeAccion, TituloConInfo } from '../diseno/componentes'
import { BORRADOR_INICIAL, NOMBRE_MODULO, aBorrador, cambiarModulo, estadoModulo, type EstadoModulo } from '../util/perfil'

const ENFOQUES: Array<[EnfoqueFinanciero, string]> = [
  ['CONTROL_GASTOS', 'Controlar mis gastos'],
  ['DEUDAS', 'Salir de deudas'],
  ['RESERVA', 'Formar mi reserva para emergencias'],
  ['AHORRO', 'Ahorrar más'],
  ['COMPLETO', 'Ver todo'],
]
const VISTAS: Array<[VistaPreferida, string, string]> = [
  ['SENCILLA', 'Sencilla', 'Lo esencial, con menos números.'],
  ['DETALLADA', 'Detallada', 'Todos los números y el desglose.'],
]
const EXPLICACIONES: Array<[NivelExplicacion, string]> = [
  ['UNA_ACCION', 'Una sola acción a la vez'],
  ['VARIAS_OPCIONES', 'Varias opciones para elegir'],
  ['SOLO_ALERTAS', 'Solo avisarme de lo importante'],
]

const TEXTO_MODULO: Record<ModuloPerfil, string> = {
  moduloGastos: 'Registrar ingresos, gastos y pagos. Siempre está activo: es la base de la app.',
  moduloDeudas: 'Tus deudas, sus saldos y cuotas previstas.',
  moduloReserva: 'Marcar cuánto de tu dinero líquido es tu reserva para emergencias.',
  moduloInversiones: 'Registrar lo que tienes invertido.',
  moduloAnalisis: 'Evaluar un mes cerrado con recomendaciones generales. Necesita Deudas y Reserva activas.',
}

const ORDEN: ModuloPerfil[] = ['moduloGastos', 'moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis']

interface Existencia {
  deudas: boolean
  pagosDeuda: boolean
  reserva: boolean
  inversiones: boolean
}

/** Qué datos ya existen, para no esconder que están ahí aunque el módulo esté apagado. Solo cuenta; no cambia nada. */
async function cargarExistencia(): Promise<Existencia> {
  const [deudas, pagos, activos] = await Promise.all([svc.deudas(), svc.movimientos({ tipo: 'PAGO_DEUDA', tamano: 1 }), svc.activos()])
  return {
    deudas: deudas.length > 0,
    pagosDeuda: pagos.total > 0,
    reserva: activos.some((a) => a.esReservaEmergencia),
    inversiones: activos.some((a) => a.tipo === 'INVERSION'),
  }
}

function hayDatos(m: ModuloPerfil, x: Existencia): boolean {
  switch (m) {
    case 'moduloGastos':
      return true
    case 'moduloDeudas':
      return x.deudas || x.pagosDeuda
    case 'moduloReserva':
      return x.reserva
    case 'moduloInversiones':
      return x.inversiones
    case 'moduloAnalisis':
      return false
  }
}

const ETIQUETA_ESTADO: Record<EstadoModulo, string> = {
  ACTIVO: 'Activado',
  ACTIVO_SIN_DATOS: 'Activado · todavía no hay datos',
  DESACTIVADO: 'Desactivado',
  DESACTIVADO_CON_DATOS: 'Desactivado · tienes datos guardados',
}

/** Aviso concreto cuando un módulo está apagado pero sus datos existen: se dice qué hay, sin ocultarlo. */
function avisoDatosOcultos(m: ModuloPerfil, x: Existencia): string | null {
  if (m === 'moduloDeudas') {
    if (x.deudas && x.pagosDeuda) return 'Tienes deudas y pagos de deuda registrados. Siguen guardados y cuentan en tus cálculos aunque este módulo esté apagado.'
    if (x.deudas) return 'Tienes deudas registradas. Siguen guardadas y cuentan en tus cálculos aunque este módulo esté apagado.'
    if (x.pagosDeuda) return 'Tienes pagos de deuda registrados. Siguen guardados y cuentan en tus cálculos aunque este módulo esté apagado.'
  }
  if (m === 'moduloReserva' && x.reserva) return 'Tienes una reserva marcada. Sigue guardada y cuenta en tus cálculos aunque este módulo esté apagado.'
  if (m === 'moduloInversiones' && x.inversiones) return 'Tienes inversiones registradas. Siguen guardadas aunque este módulo esté apagado.'
  return null
}

/** Mi perfil: qué quieres usar y cómo quieres verlo. Solo cambia lo que se muestra; no cambia ninguna fórmula ni resultado. */
export function MiPerfil() {
  const consulta = useCarga(svc.perfil, [])
  const existencia = useCarga(cargarExistencia, [])
  if (consulta.cargando || existencia.cargando) return <Cargando />
  if (consulta.error || !consulta.datos) return <CajaError error={consulta.error} alReintentar={consulta.recargar} />
  // Si no se pudo contar lo que existe, se muestra el formulario igual: solo se pierde el aviso de datos guardados.
  return <Formulario inicial={consulta.datos} existencia={existencia.datos} errorExistencia={existencia.error} />
}

function Formulario({ inicial, existencia, errorExistencia }: { inicial: PerfilConsulta; existencia: Existencia | null; errorExistencia: ApiError | null }) {
  const [params] = useSearchParams()
  const [guardado, setGuardado] = useState<PerfilConsulta>(inicial)
  const base: BorradorPerfil = guardado.perfil ? aBorrador(guardado.perfil) : BORRADOR_INICIAL
  const deseaActivarAnalisis = params.get('activar') === 'analisis'

  const [borrador, setBorrador] = useState<BorradorPerfil>(() => (deseaActivarAnalisis ? cambiarModulo(base, 'moduloAnalisis', true).borrador : base))
  const [aviso, setAviso] = useState<string | null>(() =>
    deseaActivarAnalisis ? (cambiarModulo(base, 'moduloAnalisis', true).aviso ?? 'Para usar Análisis de mi situación, guarda tu perfil.') : null,
  )
  const [guardando, setGuardando] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  const [confirmacion, setConfirmacion] = useState<string | null>(null)

  const hayCambios = JSON.stringify(borrador) !== JSON.stringify(base) || !guardado.configurado
  useEffect(() => {
    setConfirmacion(null)
  }, [borrador])

  function alternar(m: ModuloPerfil, activo: boolean) {
    const r = cambiarModulo(borrador, m, activo)
    setBorrador(r.borrador)
    setAviso(r.aviso)
  }

  async function guardar(e: FormEvent) {
    e.preventDefault()
    setGuardando(true)
    setError(null)
    try {
      const r = await svc.guardarPerfil(borrador)
      setGuardado(r)
      setAviso(null)
      setConfirmacion('Perfil guardado.')
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setGuardando(false)
    }
  }

  // Rediseño (solo `prueba`): la explicación pasa a «ⓘ», los contadores suben sobre el botón y «Guardar perfil» queda fijo y solo si hay cambios.
  const nuevo = tieneCapacidad('disenoNuevo')
  const explicacion = (
    <Aviso>
      Tu perfil solo cambia <strong>qué ves y en qué orden</strong>. No cambia ninguna fórmula, ningún resultado ni las recomendaciones que genera la app.{' '}
      {guardado.configurado ? '' : 'Todavía no has guardado un perfil: la app funciona como siempre.'}
    </Aviso>
  )
  const botonGuardar = (
    <button type="submit" disabled={guardando || !hayCambios}>
      {guardando ? 'Guardando…' : 'Guardar perfil'}
    </button>
  )
  const volver = (
    <Link className="boton secundario" to="/mas">
      Volver
    </Link>
  )
  const guardadoBien = confirmacion && (
    <p className="caja ok" role="status">
      {confirmacion}
    </p>
  )
  return (
    <section className={nuevo ? 'perfil-nuevo' : undefined}>
      {nuevo ? (
        <>
          <p>{volver}</p>
          <TituloConInfo titulo="Mi perfil">{explicacion}</TituloConInfo>
        </>
      ) : (
        <>
          <h1>Mi perfil</h1>
          {explicacion}
        </>
      )}
      <CajaError error={error} />
      {errorExistencia && <Aviso tono="alerta">No se pudo comprobar qué datos tienes guardados; el perfil se puede editar igual.</Aviso>}

      <form onSubmit={(e) => void guardar(e)}>
        <div className="tarjeta">
          <h2>Qué quieres hacer primero</h2>
          <label className="campo">
            <span>Enfoque</span>
            <select value={borrador.enfoque} onChange={(e) => setBorrador({ ...borrador, enfoque: e.target.value as EnfoqueFinanciero })}>
              {ENFOQUES.map(([v, t]) => (
                <option key={v} value={v}>
                  {t}
                </option>
              ))}
            </select>
            <small>Decide qué se muestra primero. No cambia ningún cálculo.</small>
          </label>
        </div>

        <div className="tarjeta">
          <h2>Cómo quieres verlo</h2>
          <fieldset className="campo">
            <legend>Vista</legend>
            {VISTAS.map(([v, t, ayuda]) => (
              <label key={v} className="campo casilla">
                <input type="radio" name="vista" checked={borrador.vista === v} onChange={() => setBorrador({ ...borrador, vista: v })} />
                <span>
                  <strong>{t}</strong> · {ayuda}
                </span>
              </label>
            ))}
          </fieldset>
          <fieldset className="campo">
            <legend>Recomendaciones</legend>
            {EXPLICACIONES.map(([v, t]) => (
              <label key={v} className="campo casilla">
                <input type="radio" name="explicacion" checked={borrador.explicacion === v} onChange={() => setBorrador({ ...borrador, explicacion: v })} />
                <span>{t}</span>
              </label>
            ))}
            <small>Los avisos importantes se muestran siempre.</small>
          </fieldset>
        </div>

        <div className="tarjeta">
          <h2>Qué quieres usar</h2>
          <ul className="modulos">
            {ORDEN.map((m) => {
              const activo = borrador[m]
              const estado = existencia ? estadoModulo(activo, hayDatos(m, existencia)) : activo ? 'ACTIVO' : 'DESACTIVADO'
              const oculto = !activo && existencia ? avisoDatosOcultos(m, existencia) : null
              return (
                <li key={m} data-modulo={m} data-estado={estado}>
                  <label className="campo casilla">
                    <input
                      type="checkbox"
                      checked={activo}
                      disabled={m === 'moduloGastos'}
                      onChange={(e) => alternar(m, e.target.checked)}
                      aria-describedby={`ayuda-${m}`}
                    />
                    <span>
                      <strong>{NOMBRE_MODULO[m]}</strong>
                    </span>
                  </label>
                  <small id={`ayuda-${m}`}>{TEXTO_MODULO[m]}</small>
                  {m !== 'moduloAnalisis' && m !== 'moduloGastos' && <small className="estado-modulo">{ETIQUETA_ESTADO[estado]}</small>}
                  {oculto && <p className="caja alerta">{oculto}</p>}
                </li>
              )
            })}
          </ul>
          {aviso && (
            <p className="caja info" role="status">
              {aviso}
            </p>
          )}
        </div>

        {nuevo ? (
          <>
            {tieneCapacidad('sugerencia') && <UsoDeSugerencias visual />}
            {guardadoBien}
            {(hayCambios || guardando) && <BarraDeAccion>{botonGuardar}</BarraDeAccion>}
          </>
        ) : (
          <>
            <div className="acciones">
              {botonGuardar}
              {volver}
            </div>
            {guardadoBien}
          </>
        )}
      </form>
      {!nuevo && tieneCapacidad('sugerencia') && <UsoDeSugerencias />}
    </section>
  )
}
