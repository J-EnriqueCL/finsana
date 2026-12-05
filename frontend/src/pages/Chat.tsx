import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { consultaGuiada, consultarTarea, iniciarConsulta, menuGuiado } from '../api/chat'
import type { OpcionDeMenu, ResultadoChat } from '../api/chat'
import { Cargando } from '../components/ui'
import { Hoja } from '../components/Hoja'
import { IconoAsistente, IconoAtras, IconoCierre, IconoEnviar } from '../components/Iconos'
import { Chip, ControlSegmentado, TarjetaDeEleccion } from '../diseno/componentes'
import { useVolver } from '../util/useVolver'
import { LIMITE_MENSAJE, TEXTOS, conRespuesta, consultarChat, consultasRestantes, textoDeValidacion, tonoDeAviso, validarTexto } from '../util/chat'
import type { MensajeChat } from '../util/chat'
import {
  ENTRADA_INICIAL, ETIQUETA_MODO_GUIADO, MESES_DEL_ANIO, TEXTOS_GUIADO, conSugerencia, consultarGuiado, descripcionDeSolicitud, entradaParaElCosto, ofreceModoGuiado,
  validarEntradaGuiada,
} from '../util/chatGuiado'
import type { EntradaGuiada, ErroresGuiado } from '../util/chatGuiado'
import './chat.css'

/**
 * Chat financiero (Etapa 4, SOLO variante `prueba`, capacidad `asistente`): la persona escribe una pregunta, el teléfono oculta sus importes, consulta al
 * servicio y responde con plantillas fijas (el modelo nunca ve una cifra de la persona). Responde solo sobre si un gasto cabría en un mes, simular un gasto
 * y resolver fechas. La conversación va al centro y la entrada abajo; el «Modo guiado» es una hoja con un formulario que funciona sin conexión, sin límite y sin enviar nada fuera
 * del teléfono. Las sugerencias solo abren ese formulario ya rellenado. Los textos son PROVISIONALES. Nada se guarda en el navegador: la conversación vive en
 * la memoria de esta pantalla y nada se escribe en la consola.
 */

/** Lo que una sugerencia deja ya rellenado en el modo guiado. Nada se envía hasta que la persona pulsa «Consultar». */
export const SUGERENCIAS: ReadonlyArray<readonly [string, Partial<EntradaGuiada>]> = [
  ['¿Cabe un gasto el mes que entra?', { opcion: 'VIABILIDAD_GASTO', importe: '', modoFecha: 'MESES', meses: '1' }],
  ['Simular un gasto', { opcion: 'SIMULAR_GASTO', importe: '', modoFecha: 'MESES', meses: '1' }],
  ['¿Qué mes será en 3 meses?', { opcion: 'RESOLVER_FECHA', modoFecha: 'MESES', meses: '3' }],
]
export const SIGUIENTES: ReadonlyArray<readonly [string, Partial<EntradaGuiada>]> = [
  ['Otro importe', { opcion: 'SIMULAR_GASTO', importe: '' }],
  ['Otro mes', { meses: '', mes: '', anio: '' }],
]

/**
 * Una respuesta del asistente: la primera línea destacada, el resto, los supuestos plegados y el descargo, que siempre va a la vista. El texto no cambia.
 * Si falta el costo, el botón para indicarlo va dentro de la respuesta, justo antes de la pregunta que lo pide: con la respuesta mostrada desde arriba
 * queda cerca del titular y no al final.
 */
function Respuesta({ r, alIndicarCosto }: { r: ResultadoChat; alIndicarCosto?: () => void }) {
  const tono = tonoDeAviso(r.aviso)
  const pregunta = r.respuesta.lineas.findIndex((l) => l.startsWith('¿'))
  const antesDelBoton = pregunta < 0 ? r.respuesta.lineas.length : pregunta
  const parrafo = (l: string, i: number) => (
    <p key={i} className={i === 0 ? 'chat-principal' : undefined}>
      {l}
    </p>
  )
  return (
    <div className={`chat-respuesta chat-${tono}`} data-aviso={r.aviso ?? undefined} data-modo={r.modo}>
      {r.respuesta.lineas.slice(0, antesDelBoton).map(parrafo)}
      {alIndicarCosto !== undefined && (
        <p className="chat-costo">
          <button type="button" className="boton" data-indicar-costo onClick={alIndicarCosto}>
            {TEXTOS_GUIADO.indicarCosto}
          </button>
        </p>
      )}
      {r.respuesta.lineas.slice(antesDelBoton).map((l, i) => parrafo(l, antesDelBoton + i))}
      {r.respuesta.supuestos.length > 0 && (
        <details className="chat-plegado">
          <summary>Supuestos ({r.respuesta.supuestos.length})</summary>
          <ul className="chat-supuestos">
            {r.respuesta.supuestos.map((s, i) => (
              <li key={i}>{s}</li>
            ))}
          </ul>
        </details>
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
      <h2>{ETIQUETA_MODO_GUIADO}</h2>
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
            <TarjetaDeEleccion key={o.codigo} titulo={o.titulo} elegida={entrada.opcion === o.codigo} deshabilitada={enviando} alElegir={() => cambiar({ opcion: o.codigo })} />
          ))}
        </fieldset>
      )}
      {entrada.opcion !== 'RESOLVER_FECHA' && (
        <div className="chat-campos">
          <label htmlFor="guiado-importe" className="chat-etiqueta">
            {entrada.opcion === 'VIABILIDAD_GASTO' ? TEXTOS_GUIADO.costoOpcional : 'Importe'}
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
          {entrada.opcion === 'VIABILIDAD_GASTO' && <p className="nota">{TEXTOS_GUIADO.costoAyuda}</p>}
          {errores.importe !== undefined && (
            <p id="guiado-importe-error" className="chat-error" role="alert">
              {errores.importe}
            </p>
          )}
        </div>
      )}
      <fieldset className="chat-campos">
        <legend className="chat-etiqueta">¿Para cuándo?</legend>
        <ControlSegmentado
          etiqueta="¿Para cuándo?"
          opciones={[
            ['MESES', 'Dentro de unos meses'],
            ['CALENDARIO', 'Un mes concreto'],
          ]}
          valor={entrada.modoFecha}
          alElegir={(modoFecha) => cambiar({ modoFecha })}
        />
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
      <button type="submit" className="boton chat-consultar" disabled={enviando || opciones === null}>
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
  alVolver?: () => void
  /** Abre el modo guiado, opcionalmente ya rellenado. */
  alAbrirGuiado?: (parte?: Partial<EntradaGuiada>) => void
  alCerrarGuiado?: () => void
  /** La hoja del modo guiado está abierta si llega `guiado`. */
  guiado?: GuiadoVistaProps
}

/** La vista del chat, sin estado ni red (se prueba renderizada en el servidor). */
export function ChatVista({ mensajes, pendiente, texto, errorDeTexto, alCambiarTexto, alEnviar, alVolver, alAbrirGuiado = () => undefined, alCerrarGuiado = () => undefined, guiado }: ChatVistaProps) {
  const restantes = consultasRestantes(mensajes)
  const enviando = pendiente !== null
  const caracteres = Array.from(texto).length
  const alSometer = (e: FormEvent) => {
    e.preventDefault()
    alEnviar()
  }
  const ultimo = mensajes.length > 0 ? mensajes[mensajes.length - 1] : null
  const remiteAlModoGuiado = !enviando && ultimo !== null && ultimo.autor === 'ASISTENTE' && ofreceModoGuiado(ultimo.resultado.aviso)
  const vacio = mensajes.length === 0 && !enviando
  const siguientes = !enviando && !remiteAlModoGuiado && ultimo !== null && ultimo.autor === 'ASISTENTE'
  const costoPendiente = !enviando && ultimo !== null && ultimo.autor === 'ASISTENTE' ? ultimo.resultado.pideCosto : undefined
  const chips = (lista: typeof SUGERENCIAS) => (
    <div className="chat-sugerencias">
      {lista.map(([rotulo, parte]) => (
        <Chip key={rotulo} alTocar={() => alAbrirGuiado(parte)}>
          {rotulo}
        </Chip>
      ))}
    </div>
  )
  return (
    <section className="chat" data-chat>
      <div className="chat-cabecera">
        {alVolver && (
          <button type="button" className="boton-icono" onClick={alVolver}>
            <IconoAtras />
            <span className="solo-lectores">Volver</span>
          </button>
        )}
        <h1>{TEXTOS.titulo}</h1>
      </div>
      <p className="chat-privacidad">
        <IconoCierre />
        <span>{TEXTOS.privacidad}</span>
      </p>

      {vacio && (
        <div className="chat-bienvenida">
          <span className="chat-marca">
            <IconoAsistente />
          </span>
          <h2>¿Qué quieres probar?</h2>
          {/* Las sugerencias van antes de la explicación: con letra grande quedaban bajo la caja de texto. */}
          {chips(SUGERENCIAS)}
          <p>{TEXTOS.intro}</p>
        </div>
      )}

      <ol className="chat-lista" aria-label="Conversación" aria-live="polite">
        {mensajes.map((m) => (
          <li key={m.id} className={`chat-mensaje chat-${m.autor.toLowerCase()}`}>
            {m.autor === 'PERSONA' && <p className="chat-persona-texto">{m.texto}</p>}
            {m.autor === 'ASISTENTE' && (
              <Respuesta r={m.resultado} alIndicarCosto={m === ultimo && costoPendiente !== undefined ? () => alAbrirGuiado(entradaParaElCosto(costoPendiente)) : undefined} />
            )}
            {m.autor === 'AVISO' && <p className="chat-aviso-texto" role="status">{m.texto}</p>}
          </li>
        ))}
        {pendiente !== null && (
          <li className="chat-mensaje chat-persona">
            <p className="chat-persona-texto">{pendiente}</p>
          </li>
        )}
      </ol>
      {enviando && (
        <p className="chat-escribiendo" role="status">
          <span aria-hidden="true" />
          <span aria-hidden="true" />
          <span aria-hidden="true" />
          <em className="solo-lectores">{TEXTOS.consultando}</em>
        </p>
      )}
      {remiteAlModoGuiado && (
        <p className="chat-remite">
          <button type="button" className="boton secundario" data-ir-modo-guiado onClick={() => alAbrirGuiado()}>
            Usar el {ETIQUETA_MODO_GUIADO.toLowerCase()}
          </button>
        </p>
      )}
      {siguientes && costoPendiente === undefined && chips(SIGUIENTES)}

      <div className="chat-abajo">
        {errorDeTexto !== null && (
          <p className="chat-error" role="alert">
            {errorDeTexto}
          </p>
        )}
        <form className="chat-formulario" onSubmit={alSometer} noValidate>
          <label htmlFor="chat-texto" className="solo-lectores">
            Tu pregunta
          </label>
          <textarea
            id="chat-texto"
            className="chat-entrada"
            rows={1}
            placeholder="Escribe tu pregunta"
            value={texto}
            onChange={(e) => alCambiarTexto(e.target.value)}
            aria-invalid={errorDeTexto !== null}
            aria-describedby="chat-contador"
            disabled={enviando}
          />
          <button type="submit" className="chat-enviar" disabled={enviando}>
            <IconoEnviar />
            <span className="solo-lectores">Enviar</span>
          </button>
        </form>
        <div className="chat-pie">
          <button type="button" className="enlace" data-abrir-guiado onClick={() => alAbrirGuiado()}>
            {ETIQUETA_MODO_GUIADO}
          </button>
          {restantes !== null && <span className="chat-restantes">Te quedan {restantes} consultas hoy.</span>}
          <span id="chat-contador" className="chat-contador">
            {caracteres}/{LIMITE_MENSAJE}
          </span>
        </div>
        {/* Con el chat vacío ya lo dice la explicación. */}
        {!vacio && <p className="chat-educativo">Educativo y general: no es asesoría financiera personalizada.</p>}
      </div>

      {guiado !== undefined && (
        <Hoja titulo={ETIQUETA_MODO_GUIADO} alCerrar={alCerrarGuiado}>
          <GuiadoVista {...guiado} />
          <button type="button" className="boton secundario chat-cerrar" onClick={alCerrarGuiado}>
            Cerrar
          </button>
        </Hoja>
      )}
    </section>
  )
}

/** El contenedor: el estado de la conversación (en memoria) y las consultas al teléfono. */
export function Chat() {
  const [mensajes, setMensajes] = useState<MensajeChat[]>([])
  const [texto, setTexto] = useState('')
  const [pendiente, setPendiente] = useState<string | null>(null)
  const [errorDeTexto, setErrorDeTexto] = useState<string | null>(null)
  const [guiadoAbierto, setGuiadoAbierto] = useState(false)
  const volver = useVolver()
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

  // Mientras se consulta se ve la pregunta, al final. Al llegar la respuesta se muestra desde su primera línea (el veredicto), bajo la barra superior: con
  // letra grande una respuesta larga obligaba a subir. Si es corta, el navegador no puede pasar del final y se ve igual que antes.
  useEffect(() => {
    if (mensajes.length === 0 && pendiente === null) return
    const ultima = pendiente === null ? document.querySelector('.chat-lista > li:last-child') : null
    if (ultima === null) {
      window.scrollTo(0, document.documentElement.scrollHeight)
      return
    }
    const barra = document.querySelector<HTMLElement>('.barra')?.offsetHeight ?? 0
    window.scrollTo(0, ultima.getBoundingClientRect().top + window.scrollY - barra - 8)
  }, [mensajes, pendiente])

  // El menú del modo guiado se pide la primera vez que se abre (es local: no usa la red).
  useEffect(() => {
    if (!guiadoAbierto || opciones !== null) return
    setErrorDeMenu(null)
    menuGuiado().then(
      (m) => {
        if (activo.current) setOpciones(m.opciones)
      },
      () => {
        if (activo.current) setErrorDeMenu(TEXTOS_GUIADO.errorDeMenu)
      },
    )
  }, [guiadoAbierto, opciones])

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
    setGuiadoAbierto(false)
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
      alVolver={volver}
      alAbrirGuiado={(parte) => {
        if (parte) setEntrada((e) => conSugerencia(e, parte))
        setErrores({})
        setGuiadoAbierto(true)
      }}
      alCerrarGuiado={() => setGuiadoAbierto(false)}
      guiado={
        guiadoAbierto
          ? {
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
            }
          : undefined
      }
    />
  )
}
