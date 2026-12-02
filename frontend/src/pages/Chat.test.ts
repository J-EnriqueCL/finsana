import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ResultadoChat } from '../api/chat'
import type { MensajeChat } from '../util/chat'
import { TEXTOS } from '../util/chat'
import { ChatVista } from './Chat'
import type { ChatVistaProps } from './Chat'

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
