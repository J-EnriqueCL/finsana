import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { EntendidoChat, ResultadoChat } from '../api/chat'
import { TEXTOS } from '../util/chat'
import type { MensajeChat } from '../util/chat'
import { entradaParaCorregir, entradaParaOtroMes, solicitudDeMesElegido, validarEntradaGuiada, ENTRADA_INICIAL } from '../util/chatGuiado'
import { ChatVista } from './Chat'
import type { ChatVistaProps } from './Chat'
import css from './chat.css?raw'

const base: ChatVistaProps = { mensajes: [], pendiente: null, texto: '', errorDeTexto: null, alCambiarTexto: () => undefined, alEnviar: () => undefined }
const html = (props: Partial<ChatVistaProps> = {}) => renderToStaticMarkup(createElement(ChatVista, { ...base, ...props }))

const resultado = (extra: Partial<ResultadoChat> = {}): ResultadoChat => ({
  estado: 'LISTA', modo: 'MODELO', aviso: null, respuesta: { lineas: ['Primera.', 'Segunda.', 'Tercera.'], supuestos: [], descargo: 'Descargo.' },
  consultasRestantes: 19, fallosRestantes: 5, ...extra,
})
const conversacion = (r: ResultadoChat): MensajeChat[] => [{ id: 1, autor: 'PERSONA', texto: 'x' }, { id: 2, autor: 'ASISTENTE', resultado: r }]

const entendido: EntendidoChat = {
  opcion: 'SIMULAR_GASTO', importe: '5000', anio: 2027, mes: 2, despuesDe: 1, opcionesDeMes: [],
  lineas: ['Entendí: simular un gasto de $5,000.00 en febrero de 2027.', 'Mes: escribiste «dentro de 2 meses»; contado desde diciembre de 2026.'],
}
const faltaMes: EntendidoChat = {
  opcion: 'SIMULAR_GASTO', importe: '5000', despuesDe: 1,
  lineas: ['Entendí: simular un gasto de $5,000.00. Mes: falta. Elegirlo no gasta otra consulta.'],
  opcionesDeMes: [
    { etiqueta: 'Este mes · diciembre de 2026', anio: 2026, mes: 12 },
    { etiqueta: 'El mes que entra · enero de 2027', anio: 2027, mes: 1 },
    { etiqueta: 'En 2 meses · febrero de 2027', anio: 2027, mes: 2 },
  ],
}
const sinFecha = resultado({ aviso: 'FALTA_FECHA', entendido: faltaMes, respuesta: { lineas: ['¿Para qué mes es?'], supuestos: [], descargo: 'Descargo.' } })
const orden = (h: string, ...partes: string[]) => {
  const lugares = partes.map((p) => h.indexOf(p))
  expect(lugares.every((l) => l >= 0), `faltan partes: ${partes.filter((_, i) => lugares[i] < 0).join(' | ')}`).toBe(true)
  expect([...lugares].sort((a, b) => a - b)).toEqual(lugares)
}

describe('«Entendí» y «Corregir»', () => {
  it('el bloque va tras la línea que indica el teléfono, dentro de la respuesta, con «Corregir»', () => {
    const h = html({ mensajes: conversacion(resultado({ entendido })) })
    orden(h, 'Primera.', 'data-entendido', entendido.lineas[0], 'Mes: escribiste', 'data-corregir', 'Segunda.', 'Descargo.')
    expect(h).toContain('>Corregir</button>')
    const tras = html({ mensajes: conversacion(resultado({ entendido: { ...entendido, despuesDe: 2 } })) })
    orden(tras, 'Primera.', 'Segunda.', 'data-entendido', 'Tercera.')
  })

  it('«Corregir» solo en la última respuesta; el texto «Entendí» se conserva', () => {
    const antes: MensajeChat[] = [...conversacion(resultado({ entendido })), { id: 3, autor: 'PERSONA', texto: 'otra' }]
    const h = html({ mensajes: antes })
    expect(h).toContain(entendido.lineas[0])
    expect(h).not.toContain('data-corregir')
    expect(html({ mensajes: conversacion(resultado({ entendido })), pendiente: 'x' })).not.toContain('data-corregir')
  })

  it('sin «entendido» no hay bloque', () => {
    expect(html({ mensajes: conversacion(resultado()) })).not.toContain('data-entendido')
  })

  it('«Corregir» rellena el modo guiado con la herramienta, el importe plano y el mes de calendario', () => {
    expect(entradaParaCorregir(entendido)).toEqual({ opcion: 'SIMULAR_GASTO', importe: '5000', modoFecha: 'CALENDARIO', anio: '2027', mes: '2' })
    expect(entradaParaCorregir({ ...entendido, opcion: 'RESOLVER_FECHA', importe: undefined }).importe).toBe('')
    expect(validarEntradaGuiada({ ...ENTRADA_INICIAL, ...entradaParaCorregir(entendido) }).ok).toBe(true)
  })
})

describe('falta la fecha: botones de mes dentro de la respuesta', () => {
  it('van justo después de la pregunta, antes de «Entendí»; sin «Corregir» ni el botón suelto del modo guiado', () => {
    const h = html({ mensajes: conversacion(sinFecha) })
    orden(h, '¿Para qué mes es?', 'data-elegir-mes', 'Este mes · diciembre de 2026', 'El mes que entra · enero de 2027', 'En 2 meses · febrero de 2027', 'Otro mes…', 'data-entendido', 'Descargo.')
    expect((h.match(/data-mes-elegido/g) ?? []).length).toBe(3)
    expect(h).toContain('aria-label="Este mes, diciembre de 2026"')
    expect(h).toContain('data-otro-mes')
    expect(h).not.toContain('data-corregir')
    expect(h).not.toContain('data-ir-modo-guiado')
    expect(h).not.toContain('Otro importe')
  })

  it('los botones solo en la última respuesta', () => {
    const h = html({ mensajes: [...conversacion(sinFecha), { id: 3, autor: 'PERSONA', texto: 'otra' }] })
    expect(h).not.toContain('data-mes-elegido')
    expect(h).not.toContain('data-otro-mes')
  })

  it('un botón de mes pide el cálculo por el modo guiado, con la marca de mes elegido', () => {
    expect(solicitudDeMesElegido(faltaMes, { anio: 2027, mes: 1 })).toEqual({ opcion: 'SIMULAR_GASTO', importe: '5000', fecha: { anio: 2027, mes: 1 }, mesElegido: true })
    expect(solicitudDeMesElegido({ ...faltaMes, opcion: 'VIABILIDAD_GASTO', importe: undefined }, { anio: 2027, mes: 1 })).toEqual({
      opcion: 'VIABILIDAD_GASTO', fecha: { anio: 2027, mes: 1 }, mesElegido: true,
    })
  })

  it('«Otro mes…» abre el formulario con la herramienta y el importe, y el mes vacío', () => {
    expect(entradaParaOtroMes(faltaMes)).toEqual({ opcion: 'SIMULAR_GASTO', importe: '5000', modoFecha: 'CALENDARIO', anio: '', mes: '' })
  })

  it('los botones miden al menos 48 px y ocupan el ancho', () => {
    const regla = css.replace(/\r\n/g, '\n').match(/\.chat-meses \.boton \{[^}]*\}/)?.[0] ?? ''
    expect(regla).toContain('min-height: 48px')
    expect(regla).toContain('width: 100%')
  })
})

describe('tras «fuera de la lista» no se ofrece seguir', () => {
  it('ni «Otro importe» ni «Otro mes»; tras un resultado sí', () => {
    const fuera = html({ mensajes: conversacion(resultado({ aviso: 'FUERA_DE_LISTA' })) })
    expect(fuera).not.toContain('Otro importe')
    expect(fuera).not.toContain('Otro mes')
    expect(html({ mensajes: conversacion(resultado()) })).toContain('Otro importe')
  })
})

describe('ayuda sobre el dinero', () => {
  it('la explicación del chat dice cómo indicar dinero', () => {
    expect(TEXTOS.intro).toContain('Para indicar dinero, escribe «pesos» o $')
    expect(html()).toContain('«2027 pesos» o «$2027»')
  })
})
