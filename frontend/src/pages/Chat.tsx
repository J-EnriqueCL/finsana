import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { consultaGuiada, consultarTarea, iniciarConsulta, menuGuiado } from '../api/chat'
import type { OpcionDeMenu, ResultadoChat } from '../api/chat'
import { Aviso, Cargando } from '../components/ui'
import { LIMITE_MENSAJE, TEXTOS, conRespuesta, consultarChat, consultasRestantes, textoDeValidacion, tonoDeAviso, validarTexto } from '../util/chat'
import type { MensajeChat } from '../util/chat'
import {
  ENTRADA_INICIAL, ETIQUETA_MODO_GUIADO, MESES_DEL_ANIO, TEXTOS_GUIADO, consultarGuiado, descripcionDeSolicitud, ofreceModoGuiado, validarEntradaGuiada,
} from '../util/chatGuiado'
import type { EntradaGuiada, ErroresGuiado } from '../util/chatGuiado'
import './chat.css'

/**
 * Chat financiero (Etapa 4, SOLO variante `prueba`, capacidad `asistente`): la persona escribe una pregunta, el teléfono oculta sus importes, consulta al
 * servicio y responde con plantillas fijas (el modelo nunca ve una cifra de la persona). Responde solo sobre simular un gasto y resolver fechas. Tiene dos
 * modos: «Preguntar» (con el servicio) y «Modo guiado» (un formulario que funciona sin conexión, sin límite y sin enviar nada fuera del teléfono). Los textos
 * son PROVISIONALES. Nada se guarda en el navegador: la conversación vive en la memoria de esta pantalla y nada se escribe en la consola.
 */

export type Pestana = 'PREGUNTAR' | 'GUIADO'

/** Una respuesta del asistente: las líneas, los supuestos (solo en simulaciones) y el descargo, que siempre va. */
function Respuesta({ r }: { r: ResultadoChat }) {
  const tono = tonoDeAviso(r.aviso)
  return (
    <div className={`chat-respuesta chat-${tono}`} data-aviso={r.aviso ?? undefined} data-modo={r.modo}>
      {r.respuesta.lineas.map((l, i) => (
        <p key={i}>{l}</p>
      ))}
      {r.respuesta.supuestos.length > 0 && (
        <ul className="chat-supuestos">
          {r.respuesta.supuestos.map((s, i) => (
            <li key={i}>{s}</li>
          ))}
        </ul>
      )}
      <p className="chat-descargo">{r.respuesta.descargo}</p>
    </div>
  )
}

export interface GuiadoVistaProps {
  /** Las opciones del menú, o `null` mientras se cargan. */
  opciones: readonly OpcionDeMenu[] | null
  errorDeMenu: string | null
  entrada: EntradaGuiada
  errores: ErroresGuiado
  enviando: boolean
  alCambiarEntrada: (entrada: EntradaGuiada) => void
  alEnviar: () => void
}

/** El formulario del modo guiado, sin estado ni red (se prueba renderizado en el servidor). */
export function GuiadoVista({ opciones, errorDeMenu, entrada, errores, enviando, alCambiarEntrada, alEnviar }: GuiadoVistaProps) {
  const cambiar = (parte: Partial<EntradaGuiada>) => alCambiarEntrada({ ...entrada, ...parte })
  const alSometer = (e: FormEvent) => {
    e.preventDefault()
    alEnviar()
  }
  return (
    <form className="chat-guiado" data-chat-guiado onSubmit={alSometer} noValidate>
      <p className="nota">{TEXTOS_GUIADO.intro}</p>
      {errorDeMenu !== null && (
        <p className="chat-error" role="alert">
          {errorDeMenu}
        </p>
      )}
      {opciones === null && errorDeMenu === null && <Cargando />}
      {opciones !== null && (
        <fieldset className="chat-campos">
          <legend className="chat-etiqueta">¿Qué quieres hacer?</legend>
          {opciones.map((o) => (
            <label key={o.codigo} className="chat-opcion">
              <input type="radio" name="chat-opcion" value={o.codigo} checked={entrada.opcion === o.codigo} disabled={enviando} onChange={() => cambiar({ opcion: o.codigo })} />{' '}
              {o.titulo}
            </label>
          ))}
        </fieldset>
      )}
      {entrada.opcion === 'SIMULAR_GASTO' && (
        <div className="chat-campos">
          <label htmlFor="guiado-importe" className="chat-etiqueta">
            Importe
          </label>
          <input
            id="guiado-importe"
            className="chat-entrada"
            inputMode="decimal"
            autoComplete="off"
            value={entrada.importe}
            onChange={(e) => cambiar({ importe: e.target.value })}
            aria-invalid={errores.importe !== undefined}
            aria-describedby={errores.importe !== undefined ? 'guiado-importe-error' : undefined}
            disabled={enviando}
          />
          {errores.importe !== undefined && (
            <p id="guiado-importe-error" className="chat-error" role="alert">
              {errores.importe}
            </p>
          )}
        </div>
      )}
      <fieldset className="chat-campos">
        <legend className="chat-etiqueta">¿Para cuándo?</legend>
        <label className="chat-opcion">
          <input type="radio" name="chat-fecha" value="MESES" checked={entrada.modoFecha === 'MESES'} disabled={enviando} onChange={() => cambiar({ modoFecha: 'MESES' })} /> Dentro de unos meses
        </label>
        <label className="chat-opcion">
          <input type="radio" name="chat-fecha" value="CALENDARIO" checked={entrada.modoFecha === 'CALENDARIO'} disabled={enviando} onChange={() => cambiar({ modoFecha: 'CALENDARIO' })} /> Un mes concreto
        </label>
        {entrada.modoFecha === 'MESES' ? (
          <>
            <label htmlFor="guiado-meses" className="chat-etiqueta">
              Meses desde hoy (0 es este mes)
            </label>
            <input
              id="guiado-meses"
              className="chat-entrada"
              inputMode="numeric"
              autoComplete="off"
              value={entrada.meses}
              onChange={(e) => cambiar({ meses: e.target.value })}
              aria-invalid={errores.fecha !== undefined}
              disabled={enviando}
            />
          </>
        ) : (
          <>
            <label htmlFor="guiado-mes" className="chat-etiqueta">
              Mes
            </label>
            <select id="guiado-mes" className="chat-entrada" value={entrada.mes} onChange={(e) => cambiar({ mes: e.target.value })} aria-invalid={errores.fecha !== undefined} disabled={enviando}>
              <option value="">Elige un mes</option>
              {MESES_DEL_ANIO.map((nombre, i) => (
                <option key={nombre} value={String(i + 1)}>
                  {nombre}
                </option>
              ))}
            </select>
            <label htmlFor="guiado-anio" className="chat-etiqueta">
              Año
            </label>
            <input
              id="guiado-anio"
              className="chat-entrada"
              inputMode="numeric"
              autoComplete="off"
              value={entrada.anio}
              onChange={(e) => cambiar({ anio: e.target.value })}
              aria-invalid={errores.fecha !== undefined}
              disabled={enviando}
            />
          </>
        )}
        {errores.fecha !== undefined && (
          <p className="chat-error" role="alert">
            {errores.fecha}
          </p>
        )}
      </fieldset>
      <button type="submit" className="boton" disabled={enviando || opciones === null}>
        Consultar
      </button>
    </form>
  )
}

export interface ChatVistaProps {
  mensajes: readonly MensajeChat[]
  /** La pregunta que se está consultando (se muestra mientras se espera), o `null`. */
  pendiente: string | null
  texto: string
  /** Un error de validación del texto, o `null`. */
  errorDeTexto: string | null
  alCambiarTexto: (texto: string) => void
  alEnviar: () => void
  /** Con `alCambiarPestana` la pantalla muestra las dos pestañas; sin ella (pruebas antiguas) solo «Preguntar». */
  pestana?: Pestana
  alCambiarPestana?: (pestana: Pestana) => void
  guiado?: GuiadoVistaProps
}

/** La vista del chat, sin estado ni red (se prueba renderizada en el servidor). */
export function ChatVista({ mensajes, pendiente, texto, errorDeTexto, alCambiarTexto, alEnviar, pestana = 'PREGUNTAR', alCambiarPestana, guiado }: ChatVistaProps) {
  const restantes = consultasRestantes(mensajes)
  const enviando = pendiente !== null
  const caracteres = Array.from(texto).length
  const alSometer = (e: FormEvent) => {
    e.preventDefault()
    alEnviar()
  }
  const ultimo = mensajes.length > 0 ? mensajes[mensajes.length - 1] : null
  const remiteAlModoGuiado = alCambiarPestana !== undefined && pestana === 'PREGUNTAR' && ultimo !== null && ultimo.autor === 'ASISTENTE' && ofreceModoGuiado(ultimo.resultado.aviso)
  return (
    <section className="chat" data-chat>
      <h1>{TEXTOS.titulo}</h1>
      <p className="nota">{TEXTOS.intro}</p>
      <Aviso tono="info">{TEXTOS.privacidad}</Aviso>

      {alCambiarPestana !== undefined && (
        <div className="chat-pestanas" role="tablist" aria-label="Modo del chat">
          <button type="button" role="tab" aria-selected={pestana === 'PREGUNTAR'} data-pestana="PREGUNTAR" className={`chat-pestana${pestana === 'PREGUNTAR' ? ' activa' : ''}`} onClick={() => alCambiarPestana('PREGUNTAR')}>
            Preguntar
          </button>
          <button type="button" role="tab" aria-selected={pestana === 'GUIADO'} data-pestana="GUIADO" className={`chat-pestana${pestana === 'GUIADO' ? ' activa' : ''}`} onClick={() => alCambiarPestana('GUIADO')}>
            {ETIQUETA_MODO_GUIADO}
          </button>
        </div>
      )}

      <ol className="chat-lista" aria-label="Conversación" aria-live="polite">
        {mensajes.map((m) => (
          <li key={m.id} className={`chat-mensaje chat-${m.autor.toLowerCase()}`}>
            {m.autor === 'PERSONA' && <p className="chat-persona-texto">{m.texto}</p>}
            {m.autor === 'ASISTENTE' && <Respuesta r={m.resultado} />}
            {m.autor === 'AVISO' && <p className="chat-aviso-texto" role="status">{m.texto}</p>}
          </li>
        ))}
        {pendiente !== null && (
          <li className="chat-mensaje chat-persona">
            <p className="chat-persona-texto">{pendiente}</p>
          </li>
        )}
      </ol>
      {enviando && <Cargando texto={TEXTOS.consultando} />}
      {remiteAlModoGuiado && (
        <p className="chat-remite">
          <button type="button" className="boton secundario" data-ir-modo-guiado onClick={() => alCambiarPestana('GUIADO')}>
            Usar el {ETIQUETA_MODO_GUIADO.toLowerCase()}
          </button>
        </p>
      )}

      {pestana === 'GUIADO' && guiado !== undefined ? (
        <GuiadoVista {...guiado} />
      ) : (
        <form className="chat-formulario" onSubmit={alSometer} noValidate>
          <label htmlFor="chat-texto" className="chat-etiqueta">
            Tu pregunta
          </label>
          <textarea
            id="chat-texto"
            className="chat-entrada"
            rows={3}
            value={texto}
            onChange={(e) => alCambiarTexto(e.target.value)}
            aria-invalid={errorDeTexto !== null}
            aria-describedby="chat-contador"
            disabled={enviando}
          />
          <div className="chat-pie">
            <span id="chat-contador" className="chat-contador">
              {caracteres}/{LIMITE_MENSAJE}
            </span>
            <button type="submit" className="boton" disabled={enviando}>
              Enviar
            </button>
          </div>
          {errorDeTexto !== null && (
            <p className="chat-error" role="alert">
              {errorDeTexto}
            </p>
          )}
        </form>
      )}
      {restantes !== null && <p className="nota chat-restantes">Te quedan {restantes} consultas hoy.</p>}
    </section>
  )
}

/** El contenedor: el estado de la conversación (en memoria) y las consultas al teléfono. */
export function Chat() {
  const [mensajes, setMensajes] = useState<MensajeChat[]>([])
  const [texto, setTexto] = useState('')
  const [pendiente, setPendiente] = useState<string | null>(null)
  const [errorDeTexto, setErrorDeTexto] = useState<string | null>(null)
  const [pestana, setPestana] = useState<Pestana>('PREGUNTAR')
  const [opciones, setOpciones] = useState<OpcionDeMenu[] | null>(null)
  const [errorDeMenu, setErrorDeMenu] = useState<string | null>(null)
  const [entrada, setEntrada] = useState<EntradaGuiada>(ENTRADA_INICIAL)
  const [errores, setErrores] = useState<ErroresGuiado>({})
  const activo = useRef(true)
  const siguienteId = useRef(1)

  useEffect(() => {
    activo.current = true
    return () => {
      activo.current = false // al salir de la pantalla se deja de esperar; no se actualiza un estado que ya no existe
    }
  }, [])

  // El menú del modo guiado se pide la primera vez que se abre esa pestaña (es local: no usa la red).
  useEffect(() => {
    if (pestana !== 'GUIADO' || opciones !== null) return
    setErrorDeMenu(null)
    menuGuiado().then(
      (m) => {
        if (activo.current) setOpciones(m.opciones)
      },
      () => {
        if (activo.current) setErrorDeMenu(TEXTOS_GUIADO.errorDeMenu)
      },
    )
  }, [pestana, opciones])

  const enviar = async () => {
    if (pendiente !== null) return
    const v = validarTexto(texto)
    if (!v.ok) {
      setErrorDeTexto(textoDeValidacion(v.motivo))
      return
    }
    setErrorDeTexto(null)
    setPendiente(v.texto)
    setTexto('')
    const resultado = await consultarChat(v.texto, {
      iniciar: iniciarConsulta,
      consultar: consultarTarea,
      ahora: () => Date.now(),
      dormir: (ms) => new Promise((r) => setTimeout(r, ms)),
      cancelado: () => !activo.current,
    })
    if (!activo.current) return
    const id = siguienteId.current
    siguienteId.current += 2
    setMensajes((previos) => conRespuesta(previos, v.texto, resultado, id))
    if (resultado.tipo === 'OCUPADO') setTexto(v.texto) // no se perdió lo escrito: se puede reenviar
    setPendiente(null)
  }

  const enviarGuiado = async () => {
    if (pendiente !== null) return
    const v = validarEntradaGuiada(entrada)
    if (!v.ok) {
      setErrores(v.errores)
      return
    }
    setErrores({})
    setPendiente(descripcionDeSolicitud(v.solicitud))
    const r = await consultarGuiado(entrada, consultaGuiada)
    if (!activo.current) return
    const id = siguienteId.current
    siguienteId.current += 2
    if (r.tipo === 'RESPUESTA') setMensajes((previos) => conRespuesta(previos, r.descripcion, { tipo: 'RESPUESTA', resultado: r.resultado }, id))
    else if (r.tipo === 'ERROR') setMensajes((previos) => conRespuesta(previos, r.descripcion, { tipo: 'ERROR', codigo: r.codigo }, id))
    else setErrores(r.errores)
    setPendiente(null)
  }

  return (
    <ChatVista
      mensajes={mensajes}
      pendiente={pendiente}
      texto={texto}
      errorDeTexto={errorDeTexto}
      alCambiarTexto={(t) => {
        setTexto(t)
        if (errorDeTexto !== null) setErrorDeTexto(null)
      }}
      alEnviar={() => void enviar()}
      pestana={pestana}
      alCambiarPestana={setPestana}
      guiado={{
        opciones,
        errorDeMenu,
        entrada,
        errores,
        enviando: pendiente !== null,
        alCambiarEntrada: (e) => {
          setEntrada(e)
          setErrores({})
        },
        alEnviar: () => void enviarGuiado(),
      }}
    />
  )
}
