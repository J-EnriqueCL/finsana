import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import * as svc from '../api/servicios'
import { posponerPersonalizacion, tieneCapacidad } from '../api/capacidades'
import type { ApiError } from '../api/http'
import type { EnfoqueFinanciero, Perfil } from '../api/tipos'
import { Cargando, CajaError, aApiError, useCarga } from '../components/ui'
import { IconoAnalisis, IconoAtras, IconoAviso, IconoCerrar, IconoCheck, IconoCierre, IconoEditar, IconoIngreso, IconoInicio, IconoPerfil, IconoSalida } from '../components/Iconos'
import { BarraDeAccion } from '../diseno/componentes'
import { ETAPAS_DEL_CUESTIONARIO, etapaDe } from '../diseno/presentacion'
import {
  AYUDA_PREGUNTA,
  CONOCIMIENTOS,
  ENFOQUES,
  ESTILOS,
  RUTA_CUESTIONARIO,
  ETIQUETA_ORIGEN,
  MODULOS_ELEGIBLES,
  NOMBRE_CAMPO,
  SITUACIONES,
  TEXTO_OPCION,
  TITULO_PREGUNTA,
  VISTAS,
  buscarDelPaso,
  camposDelPaso,
  enfoquesParaResolver,
  entrarEnPaso,
  marcarOfertaMostrada,
  pasoDelCampo,
  pasoDesdeUrl,
  profundidadDe,
  progreso,
  siguientePaso,
  textoDeValor,
  type Paso,
} from '../util/cuestionario'
import {
  aplicarSugerencia,
  confirmar,
  crearBorrador,
  elegirCampo,
  prepararRevision,
  resolverConflicto,
  responderConocimiento,
  responderSituaciones,
  revisar,
  sugerenciasPendientes,
  type Borrador,
  type CampoPerfil,
  type CodigoConflicto,
  type Conocimiento,
  type IdOpcion,
  type Modo,
  type Situacion,
} from '../util/personalizacion'

/**
 * Cuestionario de personalización (B3, docs/personalizacion.md §7): bienvenida, seis preguntas, revisión y confirmación con UN solo `PUT /perfil`.
 * Todas las reglas (sugerencias, congelación, conflictos, «sin cambios») son las de `util/personalizacion.ts`; esta pantalla solo las presenta.
 * Solo se llega aquí con la capacidad (la ruta redirige a Inicio sin ella). El borrador vive únicamente en memoria: se pierde al cancelar, al recrear
 * la WebView y al cerrar la cuenta. Nada se escribe hasta confirmar la revisión.
 */
export function Cuestionario({ alGuardar }: { alGuardar?: () => void }) {
  const consulta = useCarga(svc.perfil, [])
  if (consulta.cargando) return <Cargando />
  if (consulta.error || !consulta.datos) return <CajaError error={consulta.error} alReintentar={consulta.recargar} />
  return <Recorrido vigente={consulta.datos.perfil} alGuardar={alGuardar} />
}

/**
 * El paso actual vive en la URL (`#/personalizar?paso=P2`): cada paso es una entrada del historial y «Atrás»/«Adelante» del SISTEMA recorren los pasos
 * igual que los botones de la pantalla. El borrador, en cambio, vive en el estado de este componente mientras esté montado. Desde la bienvenida no hay
 * paso anterior: «Atrás» conserva el comportamiento de la app (en la raíz, segundo plano; desde Más, regresa a Más).
 */
export function Recorrido({ vigente, alGuardar }: { vigente: Perfil | null; alGuardar?: () => void }) {
  // Rediseño (solo `prueba`): pantalla completa y, la primera vez, sin forma de saltarlo (V8).
  const nuevo = tieneCapacidad('disenoNuevo')
  const navegar = useNavigate()
  const ubicacion = useLocation()
  const { paso, desdeRevision } = pasoDesdeUrl(ubicacion.search)
  const profundidad = profundidadDe(ubicacion.state)
  const [borrador, setBorrador] = useState<Borrador>(() => crearBorrador(vigente))
  // Un componente recién montado no tiene borrador: si la URL ya apunta a un paso (entrada de historial de un recorrido que ya no existe), vuelve a la bienvenida.
  const [obsoleto, setObsoleto] = useState(paso !== 'BIENVENIDA')
  const [saliendo, setSaliendo] = useState(false)
  const [enCurso, setEnCurso] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  const ocupado = useRef(false) // un solo envío a la vez, aunque se pulse dos veces
  const modo: Modo = borrador.modo
  const destino = modo === 'REPETICION' ? '/mas' : '/'

  useEffect(() => {
    if (!obsoleto) return
    navegar(RUTA_CUESTIONARIO, { replace: true })
    setObsoleto(false)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // Mostrar un paso es mostrar sus campos (los aún no vistos toman la sugerencia vigente; los ya vistos no cambian: idempotente). Vale igual al llegar
  // con «Adelante» del sistema a un paso ya visitado.
  useEffect(() => {
    if (obsoleto) return
    setBorrador((b) => {
      const nuevo = paso === 'REVISION' ? prepararRevision(b) : paso === 'BIENVENIDA' ? b : entrarEnPaso(b, paso)
      return nuevo === b ? b : nuevo
    })
  }, [paso, obsoleto])

  // Salir limpia el historial del recorrido: se retrocede hasta la bienvenida y ahí se reemplaza la entrada por el destino, de modo que «Atrás»
  // desde Inicio no vuelve a un paso cuyo borrador ya no existe.
  useEffect(() => {
    if (saliendo && profundidad === 0 && paso === 'BIENVENIDA') navegar(destino, { replace: true })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [saliendo, profundidad, paso])

  const poner = (b: Borrador) => setBorrador(b)

  /** Avanza (o salta, desde la revisión) a un paso: empuja una entrada al historial. */
  const irA = (p: Paso, aRevision = false) =>
    navegar({ pathname: RUTA_CUESTIONARIO, search: buscarDelPaso(p, aRevision) }, { state: { n: profundidad + 1 } })
  /** «Atrás» de la pantalla: el mismo mecanismo que el del sistema. */
  const atras = () => navegar(-1)

  function salir() {
    marcarOfertaMostrada() // en este documento no se vuelve a abrir solo
    if (profundidad === 0) {
      navegar(destino, { replace: true })
    } else {
      setSaliendo(true)
      navegar(-profundidad)
    }
  }

  /** Cancelar, en cualquier pantalla: se descarta el borrador y NO se escribe nada. */
  function cancelar() {
    if (ocupado.current) return
    salir()
  }

  /** «Configurar después» (solo primer uso): no escribe en la base; solo marca la apertura como pospuesta (ruta de B2). */
  async function posponer() {
    if (ocupado.current) return
    ocupado.current = true
    setEnCurso(true)
    setError(null)
    try {
      await posponerPersonalizacion()
      salir()
    } catch (e) {
      setError(aApiError(e))
    } finally {
      ocupado.current = false
      setEnCurso(false)
    }
  }

  /** Confirmar: un único `PUT /perfil` con el perfil completo. Si falla, se permanece en la revisión con el borrador intacto. */
  async function confirmarRevision() {
    if (ocupado.current) return
    const r = confirmar(borrador)
    if (r.tipo === 'BLOQUEADO') return
    if (r.tipo === 'SIN_CAMBIOS') {
      salir() // la configuración propuesta es idéntica a la vigente: no se escribe nada
      return
    }
    ocupado.current = true
    setEnCurso(true)
    setError(null)
    try {
      await svc.guardarPerfil(r.perfil)
      alGuardar?.()
      salir()
    } catch (e) {
      setError(aApiError(e))
    } finally {
      ocupado.current = false
      setEnCurso(false)
    }
  }

  if (obsoleto || saliendo) return null

  return (
    <section className={nuevo ? 'cuestionario nuevo' : 'cuestionario'} data-paso={paso} data-modo={modo}>
      <CajaError error={error} />
      {paso === 'BIENVENIDA' && (
        <Bienvenida nuevo={nuevo} modo={modo} enCurso={enCurso} alEmpezar={() => irA('P1')} alPosponer={() => void posponer()} alCancelar={cancelar} />
      )}
      {paso !== 'BIENVENIDA' && paso !== 'REVISION' && (
        <Pregunta
          nuevo={nuevo}
          paso={paso}
          borrador={borrador}
          desdeRevision={desdeRevision}
          alCambiar={poner}
          alAdelante={() => (desdeRevision ? atras() : irA(siguientePaso(paso)))}
          alAtras={atras}
          alCancelar={cancelar}
        />
      )}
      {paso === 'REVISION' && (
        <Revision
          nuevo={nuevo}
          borrador={borrador}
          enCurso={enCurso}
          alCambiar={poner}
          alEditar={(campo) => irA(pasoDelCampo(campo), true)}
          alCorregirPregunta={() => irA('P3', true)}
          alAtras={atras}
          alConfirmar={() => void confirmarRevision()}
          alCancelar={cancelar}
        />
      )}
    </section>
  )
}

// ------------------------------------------------------------------------------------------------ marco del diseño nuevo

/** Arriba solo hay «Atrás» y, al repetir el cuestionario, «✕» (cancelar). La primera vez no hay forma de saltarlo (V8). */
function Arriba({ alAtras, textoAtras = 'Atrás', alCancelar, enCurso = false }: { alAtras?: () => void; textoAtras?: string; alCancelar?: () => void; enCurso?: boolean }) {
  return (
    <div className="cuestionario-arriba">
      {alAtras && (
        <button type="button" className="boton-icono" onClick={alAtras} disabled={enCurso}>
          <IconoAtras />
          <span className="solo-lectores">{textoAtras}</span>
        </button>
      )}
      {alCancelar && (
        <button type="button" className="boton-icono al-final" onClick={alCancelar} disabled={enCurso}>
          <IconoCerrar />
          <span className="solo-lectores">Cancelar</span>
        </button>
      )}
    </div>
  )
}

// ------------------------------------------------------------------------------------------------ bienvenida

export function Bienvenida({
  nuevo = false,
  modo,
  enCurso,
  alEmpezar,
  alPosponer,
  alCancelar,
}: {
  nuevo?: boolean
  modo: Modo
  enCurso: boolean
  alEmpezar: () => void
  alPosponer: () => void
  alCancelar: () => void
}) {
  const repeticion = modo === 'REPETICION'
  if (nuevo) {
    return (
      <div className="paso-cuestionario bienvenida-nueva">
        <Arriba alCancelar={repeticion ? alCancelar : undefined} />
        <h1>{repeticion ? 'Personalizar mi app' : 'Vamos a ajustar FinSana a tu manera'}</h1>
        <p className="bienvenida-lema">
          {repeticion ? 'Partimos de tu configuración actual. Puedes cambiar lo que quieras y, al final, revisarlo antes de guardar.' : '6 preguntas · 1 minuto'}
        </p>
        <ul className="garantias">
          <li>
            <IconoCierre />
            <span>Tus datos se quedan en este teléfono.</span>
          </li>
          <li>
            <IconoCheck />
            <span>Lo que apagues no se borra, y puedes cambiarlo cuando quieras en Más.</span>
          </li>
          {repeticion && (
            <li>
              <IconoCheck />
              <span>Si no respondes las preguntas sobre tu conocimiento y tus situaciones, tu configuración actual no cambia.</span>
            </li>
          )}
        </ul>
        <BarraDeAccion>
          <button type="button" onClick={alEmpezar} disabled={enCurso}>
            Empezar
          </button>
        </BarraDeAccion>
      </div>
    )
  }
  return (
    <div className="tarjeta bienvenida">
      <h1>{repeticion ? 'Personalizar mi app' : 'Vamos a ajustar FinSana a tu manera'}</h1>
      <p className="bienvenida-lema">
        {repeticion
          ? 'Partimos de tu configuración actual. Puedes cambiar lo que quieras y, al final, revisarlo antes de guardar.'
          : 'Son 6 preguntas cortas para decidir qué funciones ver y cómo mostrarlas. Tú revisas todo antes de guardar.'}
      </p>
      <ul className="garantias">
        <li>
          <IconoCheck />
          <span>Tus datos se quedan en este teléfono.</span>
        </li>
        <li>
          <IconoCheck />
          <span>Lo que apagues no se borra, y puedes cambiarlo cuando quieras en Más.</span>
        </li>
        {repeticion && (
          <li>
            <IconoCheck />
            <span>Si no respondes las preguntas sobre tu conocimiento y tus situaciones, tu configuración actual no cambia.</span>
          </li>
        )}
      </ul>
      <div className="acciones">
        <button type="button" onClick={alEmpezar} disabled={enCurso}>
          Empezar
        </button>
        {repeticion ? (
          <button type="button" className="secundario" onClick={alCancelar} disabled={enCurso}>
            Cancelar
          </button>
        ) : (
          <button type="button" className="secundario" onClick={alPosponer} disabled={enCurso}>
            {enCurso ? 'Un momento…' : 'Configurar después'}
          </button>
        )}
      </div>
      {!repeticion && <p className="nota">Si lo dejas para después, no se pierde nada: puedes hacerlo cuando quieras desde Más → Personalizar mi app.</p>}
    </div>
  )
}

// ------------------------------------------------------------------------------------------------ preguntas

/** Las tres etapas del cuestionario (Sobre ti, Qué quieres ver, Cómo quieres verlo): agrupan las seis preguntas. La etapa va con texto, no solo con color. */
export function Etapas({ paso }: { paso: string }) {
  const actual = etapaDe(paso)
  if (actual < 0) return null
  return (
    <ol className="etapas" aria-label="Etapas del cuestionario">
      {ETAPAS_DEL_CUESTIONARIO.map((e, i) => (
        <li key={e.nombre} className={i === actual ? 'actual' : i < actual ? 'vista' : undefined} aria-current={i === actual ? 'step' : undefined}>
          {i < actual ? <IconoCheck /> : <span className="etapa-numero">{i + 1}</span>}
          <span>{e.nombre}</span>
          {i < actual && <span className="solo-lectores"> (lista)</span>}
        </li>
      ))}
    </ol>
  )
}

function Origen({ campo, borrador }: { campo: CampoPerfil; borrador: Borrador }) {
  const c = borrador.campos[campo]
  if (c.origen === null) return null
  return (
    <small className="origen" data-origen={c.origen}>
      {ETIQUETA_ORIGEN[c.origen]}
    </small>
  )
}

function Pendientes({ paso, borrador, alCambiar }: { paso: Paso; borrador: Borrador; alCambiar: (b: Borrador) => void }) {
  const campos = camposDelPaso(paso)
  const lista = sugerenciasPendientes(borrador).filter((s) => campos.includes(s.campo))
  if (lista.length === 0) return null
  return (
    <>
      {lista.map((s) => (
        <div key={s.campo} className="caja info" data-sugerencia={s.campo}>
          <p>
            Tu respuesta ahora sugeriría <strong>{textoDeValor(s.campo, s.valorSugerido)}</strong> en «{NOMBRE_CAMPO[s.campo]}» ({s.motivo}); mantienes{' '}
            <strong>{textoDeValor(s.campo, s.valorActual)}</strong>.
          </p>
          <button type="button" className="secundario" onClick={() => alCambiar(aplicarSugerencia(borrador, s.campo))}>
            Aplicar
          </button>
        </div>
      ))}
    </>
  )
}

export function Pregunta({
  nuevo = false,
  paso,
  borrador,
  desdeRevision,
  alCambiar,
  alAdelante,
  alAtras,
  alCancelar,
}: {
  nuevo?: boolean
  paso: Exclude<Paso, 'BIENVENIDA' | 'REVISION'>
  borrador: Borrador
  desdeRevision: boolean
  alCambiar: (b: Borrador) => void
  alAdelante: () => void
  alAtras: () => void
  alCancelar: () => void
}) {
  const p = progreso(paso)
  const textoAdelante = desdeRevision ? 'Listo' : paso === 'P6' ? 'Revisar' : 'Siguiente'
  return (
    <div className={nuevo ? 'paso-cuestionario' : 'tarjeta'} data-pregunta={paso}>
      {nuevo ? <Arriba alAtras={alAtras} textoAtras={desdeRevision ? 'Volver a la revisión' : 'Atrás'} alCancelar={borrador.modo === 'REPETICION' ? alCancelar : undefined} /> : <Etapas paso={paso} />}
      {p && (
        <div className="progreso" role="progressbar" aria-valuemin={1} aria-valuemax={p.total} aria-valuenow={p.actual} aria-label="Progreso del cuestionario">
          <span className="progreso-texto">
            Pregunta {p.actual} de {p.total}
          </span>
          <span className="progreso-barra">
            <span style={{ width: `${(p.actual / p.total) * 100}%` }} />
          </span>
        </div>
      )}
      {nuevo && <p className="etapa-palabra">{ETAPAS_DEL_CUESTIONARIO[etapaDe(paso)]?.nombre}</p>}
      <fieldset className="campo">
        <legend>
          <h1>{TITULO_PREGUNTA[paso]}</h1>
        </legend>
        <small>{AYUDA_PREGUNTA[paso]}</small>
        <Opciones paso={paso} borrador={borrador} alCambiar={alCambiar} />
      </fieldset>
      <Pendientes paso={paso} borrador={borrador} alCambiar={alCambiar} />
      {nuevo ? (
        <BarraDeAccion>
          <button type="button" onClick={alAdelante}>
            {textoAdelante}
          </button>
        </BarraDeAccion>
      ) : (
        <div className="acciones">
          <button type="button" className="secundario" onClick={alAtras}>
            {desdeRevision ? 'Volver a la revisión' : 'Atrás'}
          </button>
          <button type="button" onClick={alAdelante}>
            {textoAdelante}
          </button>
          <button type="button" className="enlace" onClick={alCancelar}>
            Cancelar
          </button>
        </div>
      )}
    </div>
  )
}

function Opciones({ paso, borrador, alCambiar }: { paso: Exclude<Paso, 'BIENVENIDA' | 'REVISION'>; borrador: Borrador; alCambiar: (b: Borrador) => void }) {
  switch (paso) {
    case 'P1':
      return (
        <>
          {CONOCIMIENTOS.map(([v, texto]) => (
            <label key={v} className="campo casilla">
              <input type="radio" name="conocimiento" checked={borrador.conocimiento === v} onChange={() => alCambiar(responderConocimiento(borrador, v as Conocimiento))} />
              <span>{texto}</span>
            </label>
          ))}
          {borrador.conocimiento !== null && (
            <button type="button" className="enlace" onClick={() => alCambiar(responderConocimiento(borrador, null))}>
              Dejar sin responder
            </button>
          )}
        </>
      )
    case 'P2': {
      const valor = borrador.campos.enfoque.valor
      return (
        <>
          {ENFOQUES.map(([v, texto]) => (
            <label key={v} className="campo casilla">
              <input type="radio" name="enfoque" checked={valor === v} onChange={() => alCambiar(elegirCampo(borrador, 'enfoque', v as EnfoqueFinanciero))} />
              <span>{texto}</span>
            </label>
          ))}
          {valor === null ? <small>Si no eliges, se usará «Ver todo».</small> : <Origen campo="enfoque" borrador={borrador} />}
        </>
      )
    }
    case 'P3': {
      const marcadas = borrador.situaciones ?? []
      return (
        <>
          {SITUACIONES.map(([v, texto]) => (
            <label key={v} className="campo casilla">
              <input
                type="checkbox"
                name="situacion"
                checked={marcadas.includes(v)}
                onChange={(e) => alCambiar(responderSituaciones(borrador, e.target.checked ? [...marcadas, v] : marcadas.filter((x: Situacion) => x !== v)))}
              />
              <span>{texto}</span>
            </label>
          ))}
        </>
      )
    }
    case 'P4':
      return (
        <>
          <label className="campo casilla">
            <input type="checkbox" checked disabled readOnly />
            <span>
              <strong>Gastos y movimientos</strong> · siempre activo
            </span>
          </label>
          {MODULOS_ELEGIBLES.map(([campo, nombre, ayuda]) => (
            <div key={campo} data-modulo={campo}>
              <label className="campo casilla">
                <input type="checkbox" name={campo} checked={borrador.campos[campo].valor === true} onChange={(e) => alCambiar(elegirCampo(borrador, campo, e.target.checked))} />
                <span>
                  <strong>{nombre}</strong>
                </span>
              </label>
              <small>{ayuda}</small> <Origen campo={campo} borrador={borrador} />
              {borrador.campos[campo].origen === 'SUGERIDO' && <small className="motivo">{borrador.campos[campo].motivo}</small>}
            </div>
          ))}
        </>
      )
    case 'P5':
      return (
        <>
          {VISTAS.map(([v, texto, ayuda]) => (
            <label key={v} className="campo casilla">
              <input type="radio" name="vista" checked={borrador.campos.vista.valor === v} onChange={() => alCambiar(elegirCampo(borrador, 'vista', v))} />
              <span>
                <strong>{texto}</strong> · {ayuda}
              </span>
            </label>
          ))}
          {borrador.campos.vista.valor === null ? <small>Si no eliges, se usará «Sencilla».</small> : <Origen campo="vista" borrador={borrador} />}
          {borrador.campos.vista.origen === 'SUGERIDO' && <small className="motivo">{borrador.campos.vista.motivo}</small>}
        </>
      )
    case 'P6':
      return (
        <>
          {ESTILOS.map(([v, texto, ayuda]) => (
            <label key={v} className="campo casilla">
              <input type="radio" name="explicacion" checked={borrador.campos.explicacion.valor === v} onChange={() => alCambiar(elegirCampo(borrador, 'explicacion', v))} />
              <span>
                <strong>{texto}</strong> · {ayuda}
              </span>
            </label>
          ))}
          {borrador.campos.explicacion.valor === null ? <small>Si no eliges, se usará «Varias opciones».</small> : <Origen campo="explicacion" borrador={borrador} />}
          {borrador.campos.explicacion.origen === 'SUGERIDO' && <small className="motivo">{borrador.campos.explicacion.motivo}</small>}
        </>
      )
  }
}

// ------------------------------------------------------------------------------------------------ revisión

const ICONO_DE_CAMPO: Record<CampoPerfil, () => ReactNode> = {
  enfoque: IconoPerfil,
  moduloDeudas: IconoSalida,
  moduloReserva: IconoCierre,
  moduloInversiones: IconoIngreso,
  moduloAnalisis: IconoAnalisis,
  vista: IconoInicio,
  explicacion: IconoAviso,
}

export function Revision({
  nuevo = false,
  borrador,
  enCurso,
  alCambiar,
  alEditar,
  alCorregirPregunta,
  alAtras,
  alConfirmar,
  alCancelar,
}: {
  nuevo?: boolean
  borrador: Borrador
  enCurso: boolean
  alCambiar: (b: Borrador) => void
  alEditar: (campo: CampoPerfil) => void
  alCorregirPregunta: () => void
  alAtras: () => void
  alConfirmar: () => void
  alCancelar: () => void
}) {
  const r = revisar(borrador)
  const [enfoqueElegido, setEnfoqueElegido] = useState<EnfoqueFinanciero>('CONTROL_GASTOS')

  function resolver(codigo: CodigoConflicto, opcion: IdOpcion) {
    try {
      if (opcion === 'CORREGIR_PREGUNTA') return alCorregirPregunta()
      alCambiar(resolverConflicto(borrador, codigo, opcion === 'CAMBIAR_ENFOQUE' ? { opcion, enfoque: enfoqueElegido } : { opcion }))
    } catch {
      // una opción que ya no corresponde (el borrador cambió): la revisión se vuelve a calcular y no se aplica nada
    }
  }

  return (
    <div className={nuevo ? 'paso-cuestionario' : 'tarjeta'} data-pregunta="REVISION">
      {nuevo && <Arriba alAtras={alAtras} alCancelar={borrador.modo === 'REPETICION' ? alCancelar : undefined} enCurso={enCurso} />}
      <h1>Revisión de tu configuración</h1>
      <p className="nota">Esto es lo que te proponemos. Nada se guarda hasta que confirmes.</p>
      {nuevo && r.lineas.some((l) => l.origen === 'NEUTRO') && (
        <p className="nota" data-sin-elegir>
          Lo que no elegiste quedó con un valor neutro.
        </p>
      )}

      <ul className={nuevo ? 'revision compacta' : 'revision'}>
        {r.lineas.map((l) => {
          const Icono = ICONO_DE_CAMPO[l.campo]
          return nuevo ? (
            <li key={l.campo} data-campo={l.campo} data-origen={l.origen}>
              <span className="revision-icono">
                <Icono />
              </span>
              <div>
                <span className="revision-nombre">{NOMBRE_CAMPO[l.campo]}</span>
                <strong>{textoDeValor(l.campo, l.valor)}</strong>
                {l.origen !== 'NEUTRO' && (
                  <small className="origen" data-origen={l.origen}>
                    {ETIQUETA_ORIGEN[l.origen]}
                  </small>
                )}
                {l.origen === 'SUGERIDO' && <small className="motivo">{l.motivo}</small>}
              </div>
              <button type="button" className="boton-icono" aria-label={`Cambiar ${NOMBRE_CAMPO[l.campo]}`} onClick={() => alEditar(l.campo)} disabled={enCurso}>
                <IconoEditar />
              </button>
            </li>
          ) : (
            <li key={l.campo} data-campo={l.campo} data-origen={l.origen}>
              <div>
                <strong>{NOMBRE_CAMPO[l.campo]}:</strong> {textoDeValor(l.campo, l.valor)}{' '}
                <small className="origen" data-origen={l.origen}>
                  {ETIQUETA_ORIGEN[l.origen]}
                </small>
                <br />
                <small>{l.motivo}</small>
              </div>
              <button type="button" className="enlace" onClick={() => alEditar(l.campo)} disabled={enCurso}>
                Cambiar
              </button>
            </li>
          )
        })}
        <li data-campo="moduloGastos">
          {nuevo && (
            <span className="revision-icono">
              <IconoCheck />
            </span>
          )}
          <div>
            <strong>Gastos y movimientos:</strong> Activado <small className="origen">Siempre</small>
          </div>
        </li>
      </ul>

      {r.conflictos.map((c) => (
        <div key={c.codigo} className="caja alerta" data-conflicto={c.codigo} role="alert">
          <p>
            <strong>⚠ {c.mensaje}</strong>
          </p>
          {c.opciones.includes('CAMBIAR_ENFOQUE') && (
            <label className="campo">
              <span>Enfoque nuevo</span>
              <select value={enfoqueElegido} onChange={(e) => setEnfoqueElegido(e.target.value as EnfoqueFinanciero)}>
                {enfoquesParaResolver(c.codigo).map(([v, t]) => (
                  <option key={v} value={v}>
                    {t}
                  </option>
                ))}
              </select>
            </label>
          )}
          <div className="acciones">
            {c.opciones.map((o) => (
              <button key={o} type="button" className="secundario" data-opcion={o} onClick={() => resolver(c.codigo, o)} disabled={enCurso}>
                {TEXTO_OPCION[o]}
              </button>
            ))}
          </div>
        </div>
      ))}

      {r.sugerenciasPendientes.map((s) => (
        <div key={s.campo} className="caja info" data-sugerencia={s.campo}>
          <p>
            Tu respuesta ahora sugeriría <strong>{textoDeValor(s.campo, s.valorSugerido)}</strong> en «{NOMBRE_CAMPO[s.campo]}» ({s.motivo}); mantienes{' '}
            <strong>{textoDeValor(s.campo, s.valorActual)}</strong>.
          </p>
          <button type="button" className="secundario" onClick={() => alCambiar(aplicarSugerencia(borrador, s.campo))} disabled={enCurso}>
            Aplicar
          </button>
        </div>
      ))}

      {r.sinCambios && (
        <p className="caja info" role="status">
          Tu configuración sigue igual: no hay nada que guardar.
        </p>
      )}
      <p className="nota">Ocultar una función no borra tus datos, y puedes reactivarla en Más → Mi perfil.</p>

      {nuevo ? (
        <BarraDeAccion>
          <button type="button" onClick={alConfirmar} disabled={!r.puedeConfirmar || enCurso}>
            {enCurso ? 'Guardando…' : r.sinCambios ? 'Salir sin cambios' : 'Confirmar'}
          </button>
        </BarraDeAccion>
      ) : (
        <div className="acciones">
          <button type="button" className="secundario" onClick={alAtras} disabled={enCurso}>
            Atrás
          </button>
          <button type="button" onClick={alConfirmar} disabled={!r.puedeConfirmar || enCurso}>
            {enCurso ? 'Guardando…' : r.sinCambios ? 'Salir sin cambios' : 'Confirmar'}
          </button>
          <button type="button" className="enlace" onClick={alCancelar} disabled={enCurso}>
            Cancelar
          </button>
        </div>
      )}
    </div>
  )
}
