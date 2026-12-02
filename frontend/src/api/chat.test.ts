import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import fuenteApi from './chat.ts?raw'
import fuentePagina from '../pages/Chat.tsx?raw'
import fuenteUtil from '../util/chat.ts?raw'

const post = vi.fn(async (..._a: unknown[]): Promise<unknown> => ({ tarea: 'T1' }))
const get = vi.fn(async (..._a: unknown[]): Promise<unknown> => ({ estado: 'PENDIENTE' }))
vi.mock('./http', () => ({ get: (...a: unknown[]) => get(...a), post: (...a: unknown[]) => post(...a) }))

import { consultarTarea, esResultado, iniciarConsulta } from './chat'
import type { ResultadoChat } from './chat'

const lista: ResultadoChat = {
  estado: 'LISTA', modo: 'MODELO', aviso: null, respuesta: { lineas: ['x'], supuestos: [], descargo: 'd' }, consultasRestantes: 1, fallosRestantes: 5,
}

describe('cliente del chat', () => {
  beforeEach(() => {
    post.mockClear()
    get.mockClear()
  })
  afterEach(() => vi.unstubAllGlobals())

  it('iniciar llama a POST /asistente/mensajes con exactamente {texto}', async () => {
    await iniciarConsulta('¿Puedo gastar 5000 dentro de 2 meses?')
    expect(post).toHaveBeenCalledTimes(1)
    expect(post).toHaveBeenCalledWith('/asistente/mensajes', { texto: '¿Puedo gastar 5000 dentro de 2 meses?' })
    expect(Object.keys(post.mock.calls[0][1] as object)).toEqual(['texto'])
  })

  it('consultar llama a GET /asistente/mensajes/{tarea} con el identificador codificado', async () => {
    await consultarTarea('0b1c-22')
    await consultarTarea('a/b?c#d')
    expect(get.mock.calls.map((c) => c[0])).toEqual(['/asistente/mensajes/0b1c-22', '/asistente/mensajes/a%2Fb%3Fc%23d'])
  })

  it('reconoce la respuesta lista y distingue la tarea y el estado pendiente', () => {
    expect(esResultado(lista)).toBe(true)
    expect(esResultado({ tarea: 'T1' })).toBe(false)
    expect(esResultado({ estado: 'PENDIENTE' })).toBe(false)
  })

  it('no toca el almacenamiento del navegador al llamar', async () => {
    const prohibido = () => {
      throw new Error('el chat no debe usar almacenamiento del navegador')
    }
    vi.stubGlobal('localStorage', new Proxy({}, { get: prohibido, set: prohibido }))
    vi.stubGlobal('sessionStorage', new Proxy({}, { get: prohibido, set: prohibido }))
    await iniciarConsulta('hola')
    await consultarTarea('T1')
    expect(post).toHaveBeenCalledTimes(1)
  })

  it('el código del chat no menciona ningún almacenamiento del navegador ni cookies', () => {
    for (const [ruta, fuente] of [['api/chat.ts', fuenteApi], ['util/chat.ts', fuenteUtil], ['pages/Chat.tsx', fuentePagina]]) {
      expect(fuente.length, `${ruta} se leyó vacío`).toBeGreaterThan(100)
      expect(fuente, ruta).not.toMatch(/localStorage|sessionStorage|indexedDB|document\.cookie/)
    }
  })
})
