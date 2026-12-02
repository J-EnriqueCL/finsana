import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { consultarTarea, iniciarConsulta } from '../api/chat'
import type { ResultadoChat } from '../api/chat'
import { Aviso, Cargando } from '../components/ui'
import { LIMITE_MENSAJE, TEXTOS, conRespuesta, consultarChat, consultasRestantes, textoDeValidacion, tonoDeAviso, validarTexto } from '../util/chat'
import type { MensajeChat } from '../util/chat'
import './chat.css'

/**
 * Chat financiero (Etapa 4, SOLO variante `prueba`, capacidad `asistente`): la persona escribe una pregunta, el teléfono oculta sus importes, consulta al
 * servicio y responde con plantillas fijas (el modelo nunca ve una cifra de la persona). Responde solo sobre simular un gasto y resolver fechas. Los textos
 * son PROVISIONALES. Nada se guarda en el navegador: la conversación vive en la memoria de esta pantalla.
 */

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

export interface ChatVistaProps {
  mensajes: readonly MensajeChat[]
  /** La pregunta que se está consultando (se muestra mientras se espera), o `null`. */
  pendiente: string | null
  texto: string
  /** Un error de validación del texto, o `null`. */
  errorDeTexto: string | null
  alCambiarTexto: (texto: string) => void
  alEnviar: () => void
}

/** La vista del chat, sin estado ni red (se prueba renderizada en el servidor). */
export function ChatVista({ mensajes, pendiente, texto, errorDeTexto, alCambiarTexto, alEnviar }: ChatVistaProps) {
  const restantes = consultasRestantes(mensajes)
  const enviando = pendiente !== null
  const caracteres = Array.from(texto).length
  const alSometer = (e: FormEvent) => {
    e.preventDefault()
    alEnviar()
  }
  return (
    <section className="chat" data-chat>
      <h1>{TEXTOS.titulo}</h1>
      <p className="nota">{TEXTOS.intro}</p>
      <Aviso tono="info">{TEXTOS.privacidad}</Aviso>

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
      {restantes !== null && <p className="nota chat-restantes">Te quedan {restantes} consultas hoy.</p>}
    </section>
  )
}

/** El contenedor: el estado de la conversación (en memoria) y la consulta al teléfono. */
export function Chat() {
  const [mensajes, setMensajes] = useState<MensajeChat[]>([])
  const [texto, setTexto] = useState('')
  const [pendiente, setPendiente] = useState<string | null>(null)
  const [errorDeTexto, setErrorDeTexto] = useState<string | null>(null)
  const activo = useRef(true)
  const siguienteId = useRef(1)

  useEffect(() => {
    activo.current = true
    return () => {
      activo.current = false // al salir de la pantalla se deja de esperar; no se actualiza un estado que ya no existe
    }
  }, [])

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
    />
  )
}
