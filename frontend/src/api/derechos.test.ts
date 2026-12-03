import { beforeEach, describe, expect, it, vi } from 'vitest'

const post = vi.fn(async (..._a: unknown[]) => ({ borrada: true, datosLocales: 'CONSERVADOS' }))
vi.mock('./http', () => ({ get: vi.fn(), post: (...a: unknown[]) => post(...a) }))

import { borrarCuenta } from './derechos'

describe('api de derechos: borrar la cuenta', () => {
  beforeEach(() => post.mockClear())

  it('llama a POST /cuenta/borrar con la confirmación explícita y la elección sobre los datos', async () => {
    await borrarCuenta(false)
    await borrarCuenta(true)
    expect(post).toHaveBeenNthCalledWith(1, '/cuenta/borrar', { confirmar: true, borrarDatosLocales: false })
    expect(post).toHaveBeenNthCalledWith(2, '/cuenta/borrar', { confirmar: true, borrarDatosLocales: true })
  })

  it('no manda correo ni identificadores: solo la confirmación y la elección', async () => {
    await borrarCuenta(true)
    expect(Object.keys(post.mock.calls[0][1] as object).sort()).toEqual(['borrarDatosLocales', 'confirmar'])
  })
})
