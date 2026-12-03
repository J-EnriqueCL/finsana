import { describe, expect, it } from 'vitest'
import { esPendiente, type FaseRespaldo } from './respaldo'

describe('esPendiente', () => {
  it('solo espera mientras se elige el archivo o se procesa', () => {
    const pendientes: FaseRespaldo[] = ['ESPERANDO_SELECTOR', 'PROCESANDO']
    const finales: FaseRespaldo[] = ['INACTIVO', 'EXPORTADO', 'VALIDADO', 'RESTAURADO', 'CANCELADO', 'ERROR']
    for (const f of pendientes) expect(esPendiente(f)).toBe(true)
    for (const f of finales) expect(esPendiente(f)).toBe(false)
  })
})
