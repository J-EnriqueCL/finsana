import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ResultadoChat } from '../api/chat'
import type { MensajeChat } from '../util/chat'
import { TEXTOS } from '../util/chat'
import type { AvisoChat } from '../api/chat'
import { ENTRADA_INICIAL, ETIQUETA_MODO_GUIADO, TEXTOS_GUIADO, ofreceModoGuiado } from '../util/chatGuiado'
import { ChatVista, GuiadoVista } from './Chat'
import type { ChatVistaProps, GuiadoVistaProps } from './Chat'

const resultado = (extra: Partial<ResultadoChat> = {}): ResultadoChat => ({
  estado: 'LISTA',
  modo: 'MODELO',
  aviso: null,
  respuesta: { lineas: ['Si gastas $5,000.00 en enero de 2027 tu cobertura baja.'], supuestos: ['Se usan tus saldos declarados.'], descargo: 'Información educativa y general.' },
  consultasRestantes: 19,
  fallosRestantes: 5,
  ...extra,
})

const base: ChatVistaProps = { mensajes: [], pendiente: null, texto: '', errorDeTexto: null, alCambiarTexto: () => undefined, alEnviar: () => undefined }
const html = (props: Partial<ChatVistaProps> = {}) => renderToStaticMarkup(createElement(ChatVista, { ...base, ...props }))

describe('vista del chat financiero', () => {
  it('vacía: título, aviso de privacidad, entrada con su etiqueta, contador y botón', () => {
    const h = html()
    expect(h).toContain('data-chat')
    expect(h).toContain(TEXTOS.titulo)
    expect(h).toContain('no es asesoría financiera personalizada')
    expect(h).toContain(TEXTOS.privacidad)
    expect(h).toContain('<label for="chat-texto"')
    expect(h).toContain('id="chat-texto"')
    expect(h).toContain('0/500')
    expect(h).toContain('>Enviar<')
    expect(h).not.toContain('Te quedan')
    expect(h).not.toContain('role="alert"')
  })

  it('muestra la pregunta, la respuesta con sus supuestos y el descargo, y cuántas consultas quedan', () => {
    const mensajes: MensajeChat[] = [
      { id: 1, autor: 'PERSONA', texto: '¿Puedo gastar 5,000 en enero de 2027?' },
      { id: 2, autor: 'ASISTENTE', resultado: resultado() },
    ]
    const h = html({ mensajes })
    expect(h).toContain('¿Puedo gastar 5,000 en enero de 2027?')
    expect(h).toContain('Si gastas $5,000.00 en enero de 2027 tu cobertura baja.')
    expect(h).toContain('Se usan tus saldos declarados.')
    expect(h).toContain('Información educativa y general.')
    expect(h).toContain('Te quedan 19 consultas hoy.')
    expect(h).toContain('data-modo="MODELO"')
    expect(h).not.toContain('data-aviso')
  })

  it('una respuesta con aviso lleva su marca y su tono', () => {
    const cuota = html({ mensajes: [{ id: 1, autor: 'ASISTENTE', resultado: resultado({ modo: 'LOCAL', aviso: 'CUOTA_CONSULTAS', consultasRestantes: null }) }] })
    expect(cuota).toContain('data-aviso="CUOTA_CONSULTAS"')
    expect(cuota).toContain('chat-alerta')
    const rechazo = html({ mensajes: [{ id: 1, autor: 'ASISTENTE', resultado: resultado({ modo: 'LOCAL', aviso: 'MENSAJE_RECHAZADO', consultasRestantes: null }) }] })
    expect(rechazo).toContain('chat-info')
    expect(rechazo).not.toContain('Te quedan')
  })

  it('un aviso del sistema se muestra como estado', () => {
    const h = html({ mensajes: [{ id: 1, autor: 'AVISO', texto: TEXTOS.agotado }] })
    expect(h).toContain(TEXTOS.agotado)
    expect(h).toContain('role="status"')
  })

  it('mientras consulta: muestra la pregunta pendiente y «Consultando…», y bloquea la entrada y el botón', () => {
    const h = html({ pendiente: '¿Qué mes es dentro de 3 meses?' })
    expect(h).toContain('¿Qué mes es dentro de 3 meses?')
    expect(h).toContain(TEXTOS.consultando)
    expect(h).toMatch(/<textarea[^>]*disabled/)
    expect(h).toMatch(/<button[^>]*disabled/)
  })

  it('un error de texto se anuncia como alerta y marca la entrada como inválida', () => {
    const h = html({ errorDeTexto: TEXTOS.vacio })
    expect(h).toContain('role="alert"')
    expect(h).toContain(TEXTOS.vacio)
    expect(h).toContain('aria-invalid="true"')
  })

  it('el contador cuenta caracteres Unicode', () => {
    expect(html({ texto: '😀😀😀' })).toContain('3/500')
  })

  it('el texto de la persona y de las respuestas se escapa: nunca se inserta como HTML', () => {
    const malo = '<script>alert(1)</script><img src=x onerror=alert(1)>'
    const h = html({ mensajes: [{ id: 1, autor: 'PERSONA', texto: malo }, { id: 2, autor: 'ASISTENTE', resultado: resultado({ respuesta: { lineas: [malo], supuestos: [malo], descargo: malo } }) }], pendiente: malo, texto: malo })
    expect(h).not.toContain('<script>')
    expect(h).not.toContain('<img')
    expect(h).toContain('&lt;script&gt;')
  })
})

// ---- bloque 4.5b: pestañas y modo guiado ----------------------------------------------------------------------------------------------------------------------------------

const OPCIONES = [{ codigo: 'SIMULAR_GASTO' as const, titulo: 'Simular un gasto' }, { codigo: 'RESOLVER_FECHA' as const, titulo: 'Resolver una fecha' }]
const guiadoBase: GuiadoVistaProps = {
  opciones: OPCIONES, errorDeMenu: null, entrada: ENTRADA_INICIAL, errores: {}, enviando: false, alCambiarEntrada: () => undefined, alEnviar: () => undefined,
}
const htmlGuiado = (extra: Partial<GuiadoVistaProps> = {}) => renderToStaticMarkup(createElement(GuiadoVista, { ...guiadoBase, ...extra }))
const conPestanas = (extra: Partial<ChatVistaProps> = {}) =>
  html({ alCambiarPestana: () => undefined, guiado: guiadoBase, ...extra })

describe('pestañas «Preguntar» y «Modo guiado»', () => {
  it('con la función de cambio hay dos pestañas, con la de «Preguntar» activa por omisión', () => {
    const h = conPestanas()
    expect(h).toContain('role="tablist"')
    expect(h).toMatch(/data-pestana="PREGUNTAR"[^>]*>Preguntar</)
    expect(h).toContain(`>${ETIQUETA_MODO_GUIADO}<`)
    expect(h).toMatch(/role="tab" aria-selected="true" data-pestana="PREGUNTAR"/)
    expect(h).toMatch(/role="tab" aria-selected="false" data-pestana="GUIADO"/)
    expect(h).toContain('id="chat-texto"') // en «Preguntar» se ve la entrada de texto
    expect(h).not.toContain('data-chat-guiado')
  })

  it('sin la función de cambio (vista antigua) no hay pestañas', () => {
    expect(html()).not.toContain('role="tablist"')
  })

  it('en «Modo guiado» se ve el formulario guiado y no la entrada de texto', () => {
    const h = conPestanas({ pestana: 'GUIADO' })
    expect(h).toContain('data-chat-guiado')
    expect(h).not.toContain('id="chat-texto"')
    expect(h).toMatch(/role="tab" aria-selected="true" data-pestana="GUIADO"/)
  })
})

describe('las respuestas que dicen «usa el modo guiado» ofrecen un botón que lleva a él', () => {
  const respuestaCon = (aviso: AvisoChat | null): ChatVistaProps['mensajes'] => [
    { id: 1, autor: 'PERSONA', texto: 'x' },
    { id: 2, autor: 'ASISTENTE', resultado: resultado({ modo: 'LOCAL', aviso, consultasRestantes: null }) },
  ]
  const todos: AvisoChat[] = ['MENSAJE_RECHAZADO', 'CUOTA_CONSULTAS', 'CUOTA_FALLOS', 'SIN_RED', 'SESION', 'SERVICIO_NO_DISPONIBLE', 'RESPUESTA_INVALIDA']

  it('cada aviso que lo menciona muestra «Usar el modo guiado»; los demás no', () => {
    for (const aviso of todos) {
      const h = conPestanas({ mensajes: respuestaCon(aviso) })
      expect(h.includes('data-ir-modo-guiado'), aviso).toBe(ofreceModoGuiado(aviso))
    }
    expect(conPestanas({ mensajes: respuestaCon(null) })).not.toContain('data-ir-modo-guiado')
    expect(conPestanas({ mensajes: respuestaCon('SESION') })).toContain('Usar el modo guiado')
  })

  it('el botón solo aparece tras la última respuesta, en «Preguntar» y si la vista puede cambiar de pestaña', () => {
    const antes = [...respuestaCon('SIN_RED'), { id: 3, autor: 'PERSONA' as const, texto: 'otra' }]
    expect(conPestanas({ mensajes: antes })).not.toContain('data-ir-modo-guiado')
    expect(conPestanas({ mensajes: respuestaCon('SIN_RED'), pestana: 'GUIADO' })).not.toContain('data-ir-modo-guiado')
    expect(html({ mensajes: respuestaCon('SIN_RED') })).not.toContain('data-ir-modo-guiado')
  })
})

describe('formulario del modo guiado', () => {
  it('muestra el menú que da el teléfono, la fecha y el botón; el importe solo al simular', () => {
    const h = htmlGuiado()
    expect(h).toContain('Simular un gasto')
    expect(h).toContain('Resolver una fecha')
    expect(h).toContain(TEXTOS_GUIADO.intro)
    expect(h).toContain('id="guiado-importe"')
    expect(h).toContain('id="guiado-meses"')
    expect(h).toContain('>Consultar<')
    expect(h).not.toContain('role="alert"')
    const resolver = htmlGuiado({ entrada: { ...ENTRADA_INICIAL, opcion: 'RESOLVER_FECHA' } })
    expect(resolver).not.toContain('id="guiado-importe"')
  })

  it('con «un mes concreto» pide mes y año en vez de los meses', () => {
    const h = htmlGuiado({ entrada: { ...ENTRADA_INICIAL, modoFecha: 'CALENDARIO' } })
    expect(h).toContain('id="guiado-mes"')
    expect(h).toContain('id="guiado-anio"')
    expect(h).not.toContain('id="guiado-meses"')
    for (const mes of ['enero', 'diciembre']) expect(h).toContain(`>${mes}<`)
  })

  it('los errores son alertas con texto fijo y marcan los campos inválidos', () => {
    const h = htmlGuiado({ errores: { importe: TEXTOS_GUIADO.importeCero, fecha: TEXTOS_GUIADO.mesesInvalido } })
    expect(h.match(/role="alert"/g)?.length).toBe(2)
    expect(h).toContain(TEXTOS_GUIADO.importeCero)
    expect(h).toContain(TEXTOS_GUIADO.mesesInvalido)
    expect(h).toContain('aria-invalid="true"')
  })

  it('mientras consulta se bloquean los campos y el botón; mientras carga el menú no se puede consultar', () => {
    const enviando = htmlGuiado({ enviando: true })
    expect(enviando).toMatch(/<input[^>]*id="guiado-importe"[^>]*disabled|<input[^>]*disabled[^>]*id="guiado-importe"/)
    expect(enviando).toMatch(/<button[^>]*disabled/)
    const cargando = htmlGuiado({ opciones: null })
    expect(cargando).toMatch(/<button[^>]*disabled/)
    expect(cargando).not.toContain('Simular un gasto')
  })

  it('un error al cargar el menú se anuncia', () => {
    const h = htmlGuiado({ opciones: null, errorDeMenu: TEXTOS_GUIADO.errorDeMenu })
    expect(h).toContain('role="alert"')
    expect(h).toContain(TEXTOS_GUIADO.errorDeMenu)
  })

  it('lo escrito se escapa: nunca se inserta como HTML', () => {
    const malo = '<script>alert(1)</script>'
    const h = htmlGuiado({ entrada: { ...ENTRADA_INICIAL, importe: malo, meses: malo } })
    expect(h).not.toContain('<script>')
    expect(h).toContain('&lt;script&gt;')
  })
})
