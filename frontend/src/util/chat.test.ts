import { describe, expect, it, vi } from 'vitest'
import kotlin from '../../../nucleo/src/main/kotlin/com/finsana/finanzas/domain/ResolutorDeFechas.kt?raw'
import { ApiError } from '../api/http'
import type { AvisoChat, EstadoTarea, InicioChat, ResultadoChat } from '../api/chat'
import {
  CODIGO_OCUPADO, INTERVALO_MS, LIMITE_MENSAJE, MAXIMO_DE_MENSAJES, TEXTOS, TOPE_ESPERA_MS,
  conRespuesta, consultarChat, consultasRestantes, textoDeResultado, textoDeValidacion, tonoDeAviso, validarTexto,
} from './chat'
import type { Dependencias, MensajeChat, ResultadoConsulta } from './chat'

const cuerpo = { lineas: ['Respuesta'], supuestos: [], descargo: 'descargo' }
const res = (extra: Partial<ResultadoChat> = {}): ResultadoChat => ({
  estado: 'LISTA', modo: 'MODELO', aviso: null, respuesta: cuerpo, consultasRestantes: 19, fallosRestantes: 5, ...extra,
})

/** Dependencias falsas: `dormir` avanza el reloj, así el tope se prueba sin esperar. */
function deps(extra: Partial<Dependencias> = {}) {
  let t = 0
  const base = {
    iniciar: vi.fn(async (_texto: string): Promise<InicioChat> => ({ tarea: 'T1' })),
    consultar: vi.fn(async (_tarea: string): Promise<EstadoTarea> => ({ estado: 'PENDIENTE' })),
    ahora: () => t,
    dormir: vi.fn(async (ms: number) => {
      t += ms
    }),
    cancelado: () => false,
  }
  return { ...base, ...extra } as typeof base & Dependencias
}

describe('validación del mensaje', () => {
  it('un mensaje vacío o de espacios no es válido', () => {
    for (const t of ['', '   ', '\n\t ']) expect(validarTexto(t)).toEqual({ ok: false, motivo: 'VACIO' })
  })

  it('500 caracteres valen y 501 no; el texto se envía sin espacios en los extremos', () => {
    expect(validarTexto('x'.repeat(LIMITE_MENSAJE))).toEqual({ ok: true, texto: 'x'.repeat(500) })
    expect(validarTexto('x'.repeat(501))).toEqual({ ok: false, motivo: 'LARGO' })
    expect(validarTexto('  hola  ')).toEqual({ ok: true, texto: 'hola' })
  })

  it('se cuenta en caracteres Unicode, no en unidades UTF-16 (un emoji es uno)', () => {
    expect(validarTexto('😀'.repeat(500)).ok).toBe(true)
    expect(validarTexto('😀'.repeat(501))).toEqual({ ok: false, motivo: 'LARGO' })
  })

  it('el límite es el mismo que el del núcleo (se lee el Kotlin)', () => {
    const m = kotlin.match(/LONGITUD_MAXIMA_MENSAJE\s*=\s*(\d+)/)
    expect(m, 'no se encontró LONGITUD_MAXIMA_MENSAJE en el núcleo').not.toBeNull()
    expect(Number(m![1])).toBe(LIMITE_MENSAJE)
  })

  it('cada motivo tiene su texto', () => {
    expect(textoDeValidacion('VACIO')).toBe(TEXTOS.vacio)
    expect(textoDeValidacion('LARGO')).toBe(TEXTOS.largo)
  })
})

describe('una consulta de punta a punta', () => {
  it('un texto inválido no llama a nadie', async () => {
    const d = deps()
    expect(await consultarChat('   ', d)).toEqual({ tipo: 'TEXTO_INVALIDO', motivo: 'VACIO' })
    expect(await consultarChat('x'.repeat(501), d)).toEqual({ tipo: 'TEXTO_INVALIDO', motivo: 'LARGO' })
    expect(d.iniciar).not.toHaveBeenCalled()
  })

  it('un mensaje rechazado en el teléfono llega resuelto: no se espera ni se pregunta por ninguna tarea', async () => {
    const rechazo = res({ modo: 'LOCAL', aviso: 'MENSAJE_RECHAZADO', consultasRestantes: null, fallosRestantes: null })
    const d = deps({ iniciar: vi.fn(async () => rechazo) })
    expect(await consultarChat('cinco mil', d)).toEqual({ tipo: 'RESPUESTA', resultado: rechazo })
    expect(d.consultar).not.toHaveBeenCalled()
    expect(d.dormir).not.toHaveBeenCalled()
  })

  it('envía el texto limpio al iniciar y pregunta por la tarea hasta que está lista', async () => {
    const d = deps()
    d.consultar.mockResolvedValueOnce({ estado: 'PENDIENTE' }).mockResolvedValueOnce({ estado: 'PENDIENTE' }).mockResolvedValueOnce(res())
    const r = await consultarChat('  ¿Puedo gastar 5000 dentro de 2 meses?  ', d)
    expect(r).toEqual({ tipo: 'RESPUESTA', resultado: res() })
    expect(d.iniciar).toHaveBeenCalledWith('¿Puedo gastar 5000 dentro de 2 meses?')
    expect(d.consultar.mock.calls).toEqual([['T1'], ['T1'], ['T1']])
    expect(d.dormir.mock.calls).toEqual([[INTERVALO_MS], [INTERVALO_MS]])
  })

  it('pasado el tope deja de esperar: 121 consultas en 60 s y ninguna más', async () => {
    const d = deps()
    expect(await consultarChat('hola', d)).toEqual({ tipo: 'AGOTADO' })
    expect(TOPE_ESPERA_MS).toBe(60_000) // más que el peor caso (~50 s con renovación de sesión)
    expect(INTERVALO_MS).toBe(500) // se pregunta por la tarea cada medio segundo
    expect(d.consultar).toHaveBeenCalledTimes(TOPE_ESPERA_MS / INTERVALO_MS + 1)
  })

  it('el tope y el intervalo se pueden cambiar', async () => {
    const d = deps({ topeMs: 1000, intervaloMs: 250 })
    expect(await consultarChat('hola', d)).toEqual({ tipo: 'AGOTADO' })
    expect(d.consultar).toHaveBeenCalledTimes(5)
  })

  it('una tarea que ya no existe (404) es «caducó»', async () => {
    const d = deps({ consultar: vi.fn(async () => { throw new ApiError(404, 'TAREA_NO_ENCONTRADA', 'x') }) })
    expect(await consultarChat('hola', d)).toEqual({ tipo: 'CADUCO' })
  })

  it('otro error al preguntar, o uno que no es de la API, es un error con su código', async () => {
    const a = deps({ consultar: vi.fn(async () => { throw new ApiError(500, 'ERROR_INTERNO', 'x') }) })
    expect(await consultarChat('hola', a)).toEqual({ tipo: 'ERROR', codigo: 'ERROR_INTERNO' })
    const b = deps({ consultar: vi.fn(async () => { throw new Error('texto que no debe salir') }) })
    expect(await consultarChat('hola', b)).toEqual({ tipo: 'ERROR', codigo: 'DESCONOCIDO' })
  })

  it('un 409 de «ocupado» al iniciar es ocupado; cualquier otro error al iniciar es un error', async () => {
    const ocupado = deps({ iniciar: vi.fn(async () => { throw new ApiError(409, CODIGO_OCUPADO, 'x') }) })
    expect(await consultarChat('hola', ocupado)).toEqual({ tipo: 'OCUPADO' })
    const otro409 = deps({ iniciar: vi.fn(async () => { throw new ApiError(409, 'OTRO', 'x') }) })
    expect(await consultarChat('hola', otro409)).toEqual({ tipo: 'ERROR', codigo: 'OTRO' })
    const cuerpoMalo = deps({ iniciar: vi.fn(async () => { throw new ApiError(400, 'CUERPO_INVALIDO', 'x') }) })
    expect(await consultarChat('hola', cuerpoMalo)).toEqual({ tipo: 'ERROR', codigo: 'CUERPO_INVALIDO' })
  })

  it('si la pantalla se va (cancelado) deja de esperar y no pregunta más', async () => {
    let cancelar = false
    const d = deps({ cancelado: () => cancelar })
    d.consultar.mockImplementation(async () => {
      cancelar = true
      return { estado: 'PENDIENTE' }
    })
    expect(await consultarChat('hola', d)).toEqual({ tipo: 'CANCELADO' })
    expect(d.consultar).toHaveBeenCalledTimes(1)

    const antes = deps({ cancelado: () => true })
    expect(await consultarChat('hola', antes)).toEqual({ tipo: 'CANCELADO' })
    expect(antes.consultar).not.toHaveBeenCalled()
  })
})

describe('avisos', () => {
  const todos: AvisoChat[] = ['MENSAJE_RECHAZADO', 'CUOTA_CONSULTAS', 'CUOTA_FALLOS', 'SIN_RED', 'SESION', 'SERVICIO_NO_DISPONIBLE', 'RESPUESTA_INVALIDA', 'FALTA_FECHA', 'FUERA_DE_LISTA']

  it('sin aviso la respuesta es normal; el mensaje rechazado y la falta de fecha son informativos y el resto es una alerta', () => {
    expect(tonoDeAviso(null)).toBe('normal')
    expect(tonoDeAviso('MENSAJE_RECHAZADO')).toBe('info')
    expect(tonoDeAviso('FALTA_FECHA')).toBe('info')
    expect(tonoDeAviso('FUERA_DE_LISTA')).toBe('normal')
    for (const a of todos.filter((x) => x !== 'MENSAJE_RECHAZADO' && x !== 'FALTA_FECHA' && x !== 'FUERA_DE_LISTA')) expect(tonoDeAviso(a), a).toBe('alerta')
  })

  it('cada resultado que no es una respuesta tiene su texto; las respuestas y la cancelación, ninguno', () => {
    const casos: Array<[ResultadoConsulta, string | null]> = [
      [{ tipo: 'OCUPADO' }, TEXTOS.ocupado],
      [{ tipo: 'AGOTADO' }, TEXTOS.agotado],
      [{ tipo: 'CADUCO' }, TEXTOS.caduco],
      [{ tipo: 'ERROR', codigo: 'X' }, TEXTOS.error],
      [{ tipo: 'TEXTO_INVALIDO', motivo: 'VACIO' }, TEXTOS.vacio],
      [{ tipo: 'TEXTO_INVALIDO', motivo: 'LARGO' }, TEXTOS.largo],
      [{ tipo: 'RESPUESTA', resultado: res() }, null],
      [{ tipo: 'CANCELADO' }, null],
    ]
    for (const [r, esperado] of casos) expect(textoDeResultado(r), r.tipo).toBe(esperado)
  })

  it('los textos son educativos y no prometen asesoría', () => {
    expect(TEXTOS.intro).toContain('no es asesoría financiera personalizada')
    for (const t of Object.values(TEXTOS)) expect(t).not.toMatch(/\{IMPORTE_\d+\}/)
  })
})

describe('la conversación en memoria', () => {
  it('agrega la pregunta y la respuesta con ids consecutivos', () => {
    const m = conRespuesta([], '  ¿Qué mes es dentro de 3 meses?  ', { tipo: 'RESPUESTA', resultado: res() }, 1)
    expect(m).toEqual([
      { id: 1, autor: 'PERSONA', texto: '¿Qué mes es dentro de 3 meses?' },
      { id: 2, autor: 'ASISTENTE', resultado: res() },
    ])
  })

  it('un error o un tiempo agotado agrega la pregunta y un aviso con su texto', () => {
    const m = conRespuesta([], 'hola', { tipo: 'AGOTADO' }, 7)
    expect(m).toEqual([
      { id: 7, autor: 'PERSONA', texto: 'hola' },
      { id: 8, autor: 'AVISO', texto: TEXTOS.agotado },
    ])
  })

  it('un texto inválido o una consulta cancelada no agregan nada y no mutan la lista anterior', () => {
    const previos: MensajeChat[] = [{ id: 1, autor: 'PERSONA', texto: 'a' }]
    for (const r of [{ tipo: 'TEXTO_INVALIDO', motivo: 'VACIO' }, { tipo: 'CANCELADO' }] as ResultadoConsulta[]) {
      const m = conRespuesta(previos, 'x', r, 5)
      expect(m).toEqual(previos)
      expect(m).not.toBe(previos)
    }
    expect(previos).toHaveLength(1)
  })

  it('conserva solo los últimos mensajes', () => {
    let m: MensajeChat[] = []
    let id = 1
    for (let i = 0; i < 40; i++) {
      m = conRespuesta(m, `pregunta ${i}`, { tipo: 'RESPUESTA', resultado: res() }, id)
      id += 2
    }
    expect(m).toHaveLength(MAXIMO_DE_MENSAJES)
    expect(m[m.length - 1].id).toBe(id - 1)
    expect(m[0].id).toBe(id - MAXIMO_DE_MENSAJES)
  })

  it('las consultas que quedan son las de la última respuesta que lo informó', () => {
    expect(consultasRestantes([])).toBeNull()
    const sin = res({ consultasRestantes: null })
    let m: MensajeChat[] = conRespuesta([], 'a', { tipo: 'RESPUESTA', resultado: res({ consultasRestantes: 12 }) }, 1)
    expect(consultasRestantes(m)).toBe(12)
    m = conRespuesta(m, 'b', { tipo: 'RESPUESTA', resultado: sin }, 3)
    expect(consultasRestantes(m)).toBe(12)
    m = conRespuesta(m, 'c', { tipo: 'RESPUESTA', resultado: res({ consultasRestantes: 0 }) }, 5)
    expect(consultasRestantes(m)).toBe(0)
    expect(consultasRestantes(conRespuesta([], 'x', { tipo: 'OCUPADO' }, 1))).toBeNull()
  })
})
