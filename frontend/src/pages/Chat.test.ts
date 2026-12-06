import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { ResultadoChat } from '../api/chat'
import type { MensajeChat } from '../util/chat'
import { TEXTOS } from '../util/chat'
import type { AvisoChat } from '../api/chat'
import { ENTRADA_INICIAL, ETIQUETA_MODO_GUIADO, TEXTOS_GUIADO, ofreceModoGuiado } from '../util/chatGuiado'
import { ChatVista, GuiadoVista, SIGUIENTES, SUGERENCIAS } from './Chat'
import css from './chat.css?raw'
import { validarEntradaGuiada } from '../util/chatGuiado'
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
    expect(h).toContain('<span class="solo-lectores">Enviar</span>')
    expect(h).toContain('Simular un gasto')
    expect(h).toContain('¿Qué mes será en 3 meses?')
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
const conGuiado = (extra: Partial<ChatVistaProps> = {}) => html({ guiado: guiadoBase, ...extra })

describe('conversación al centro y modo guiado en una hoja', () => {
  it('sin abrirlo no hay formulario guiado; hay un acceso a él junto a la entrada', () => {
    const h = html()
    expect(h).not.toContain('data-chat-guiado')
    expect(h).toContain('data-abrir-guiado')
    expect(h).toContain(`>${ETIQUETA_MODO_GUIADO}<`)
  })

  it('abierto, va en un diálogo y la entrada de texto sigue detrás', () => {
    const h = conGuiado()
    expect(h).toContain('role="dialog"')
    expect(h).toContain('data-chat-guiado')
    expect(h).toContain('id="chat-texto"')
  })

  it('dice qué sabe hacer, que los importes no salen y que es educativo', () => {
    const h = html()
    expect(h).toContain('si un gasto o un plan cabría en un mes')
    expect(h).toContain('qué mes será dentro de unos meses')
    expect(h).toContain(TEXTOS.privacidad)
    expect(h).toContain('no es asesoría financiera personalizada')
  })

  it('las sugerencias solo rellenan el modo guiado: no consultan, y lo rellenado es válido o solo pide el importe', () => {
    const [viable, gasto, fecha] = SUGERENCIAS.map(([, parte]) => validarEntradaGuiada({ ...ENTRADA_INICIAL, ...parte }))
    expect(viable).toEqual({ ok: true, solicitud: { opcion: 'VIABILIDAD_GASTO', fecha: { meses: 1 } } })
    expect(gasto).toEqual({ ok: false, errores: { importe: TEXTOS_GUIADO.importeVacio } })
    expect(fecha).toEqual({ ok: true, solicitud: { opcion: 'RESOLVER_FECHA', fecha: { meses: 3 } } })
    expect(SIGUIENTES.map(([r]) => r)).toEqual(['Otro importe', 'Otro mes'])
  })

  it('las sugerencias de arranque desaparecen al haber conversación; tras una respuesta se ofrece seguir', () => {
    const h = html({ mensajes: [{ id: 1, autor: 'ASISTENTE', resultado: resultado() }] })
    expect(h).not.toContain('¿Qué quieres probar?')
    expect(h).toContain('Otro importe')
    expect(h).toContain('Otro mes')
  })

  it('la respuesta se ordena sin cambiar el texto: primera línea destacada, supuestos plegados y descargo a la vista', () => {
    const h = html({ mensajes: [{ id: 1, autor: 'ASISTENTE', resultado: resultado() }] })
    expect(h).toContain('<p class="chat-principal">Si gastas $5,000.00 en enero de 2027 tu cobertura baja.</p>')
    expect(h).toMatch(/<details class="chat-plegado"><summary>Supuestos \(1\)<\/summary>/)
    expect(h).toMatch(/<\/details><p class="chat-descargo">Información educativa y general\.<\/p>/)
  })

  it('la espera son tres puntos con texto para lectores de pantalla, y se quedan quietos si el sistema pide menos movimiento', () => {
    const h = html({ pendiente: 'x' })
    expect(h.match(/<span aria-hidden="true"><\/span>/g)).toHaveLength(3)
    expect(h).toContain(`<em class="solo-lectores">${TEXTOS.consultando}</em>`)
    expect(css.replace(/\r\n/g, '\n')).toMatch(/prefers-reduced-motion: reduce\) \{\n  \.chat-escribiendo span\[aria-hidden\] \{\n    animation: none;/)
  })
})

describe('las respuestas que dicen «usa el modo guiado» ofrecen un botón que lleva a él', () => {
  const respuestaCon = (aviso: AvisoChat | null): ChatVistaProps['mensajes'] => [
    { id: 1, autor: 'PERSONA', texto: 'x' },
    { id: 2, autor: 'ASISTENTE', resultado: resultado({ modo: 'LOCAL', aviso, consultasRestantes: null }) },
  ]
  const todos: AvisoChat[] = ['MENSAJE_RECHAZADO', 'CUOTA_CONSULTAS', 'CUOTA_FALLOS', 'SIN_RED', 'SESION', 'SERVICIO_NO_DISPONIBLE', 'RESPUESTA_INVALIDA', 'FALTA_FECHA', 'FUERA_DE_LISTA']

  it('cada aviso que lo menciona muestra «Usar el modo guiado»; los demás no', () => {
    for (const aviso of todos) {
      const h = html({ mensajes: respuestaCon(aviso) })
      expect(h.includes('data-ir-modo-guiado'), aviso).toBe(ofreceModoGuiado(aviso))
    }
    expect(html({ mensajes: respuestaCon(null) })).not.toContain('data-ir-modo-guiado')
    expect(html({ mensajes: respuestaCon('SESION') })).toContain('Usar el modo guiado')
  })

  it('el botón solo aparece tras la última respuesta', () => {
    const antes = [...respuestaCon('SIN_RED'), { id: 3, autor: 'PERSONA' as const, texto: 'otra' }]
    expect(html({ mensajes: antes })).not.toContain('data-ir-modo-guiado')
  })
})

describe('¿cabe un gasto?: pedir el costo', () => {
  const conCosto = (extra: Partial<ResultadoChat>): ChatVistaProps['mensajes'] => [
    { id: 1, autor: 'PERSONA', texto: 'x' },
    { id: 2, autor: 'ASISTENTE', resultado: resultado({ modo: 'LOCAL', consultasRestantes: null, ...extra }) },
  ]

  it('si la respuesta pide el costo, ofrece indicarlo en lugar de los atajos de seguir', () => {
    const h = html({ mensajes: conCosto({ pideCosto: { anio: 2027, mes: 1 } }) })
    expect(h).toContain('data-indicar-costo')
    expect(h).toContain(TEXTOS_GUIADO.indicarCosto)
    expect(h).not.toContain('Otro importe')
    const sin = html({ mensajes: conCosto({}) })
    expect(sin).not.toContain('data-indicar-costo')
    expect(sin).toContain('Otro importe')
  })

  it('el botón va dentro de la respuesta, antes de la pregunta que pide el costo', () => {
    const lineas = ['Disponible estimado.', 'Es una estimación.', '¿Cuánto calculas que costará?', 'Confianza baja.']
    const h = html({ mensajes: conCosto({ pideCosto: { anio: 2027, mes: 1 }, respuesta: { lineas, supuestos: [], descargo: 'descargo' } }) })
    const lugar = (t: string) => h.indexOf(t)
    expect(lugar('Es una estimación.')).toBeLessThan(lugar('data-indicar-costo'))
    expect(lugar('data-indicar-costo')).toBeLessThan(lugar('¿Cuánto calculas'))
    expect(lugar('¿Cuánto calculas')).toBeLessThan(lugar('Confianza baja.'))
  })

  it('solo vale para la última respuesta y no mientras se consulta', () => {
    const antes = [...conCosto({ pideCosto: { anio: 2027, mes: 1 } }), { id: 3, autor: 'PERSONA' as const, texto: 'otra' }]
    expect(html({ mensajes: antes })).not.toContain('data-indicar-costo')
    expect(html({ mensajes: conCosto({ pideCosto: { anio: 2027, mes: 1 } }), pendiente: 'x' })).not.toContain('data-indicar-costo')
  })

  it('el formulario ofrece el costo como opcional, con su ayuda', () => {
    const h = htmlGuiado({ entrada: { ...ENTRADA_INICIAL, opcion: 'VIABILIDAD_GASTO' } })
    expect(h).toContain('id="guiado-importe"')
    expect(h).toContain(TEXTOS_GUIADO.costoOpcional)
    expect(h).toContain(TEXTOS_GUIADO.costoAyuda)
    expect(htmlGuiado()).not.toContain(TEXTOS_GUIADO.costoAyuda)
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
