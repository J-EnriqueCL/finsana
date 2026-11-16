import { describe, expect, it } from 'vitest'
import { textoAvisoPerfil } from './avisoRespaldo'

describe('aviso de restauración', () => {
  it('v3 con perfil guardado', () => {
    expect(textoAvisoPerfil(3, true)).toBe('Este respaldo no incluye tu perfil. Al restaurarlo, se quitará tu perfil actual.')
  })
  it('v3 sin perfil', () => {
    expect(textoAvisoPerfil(3, false)).toBe('Este respaldo reemplazará tus datos actuales.')
  })
  it('v3 mientras se consulta el perfil: nada todavía', () => {
    expect(textoAvisoPerfil(3, null)).toBeNull()
  })
  it('v4 conserva el aviso general', () => {
    expect(textoAvisoPerfil(4, true)).toBe('También se reemplazan tus preferencias (perfil).')
    expect(textoAvisoPerfil(4, false)).toBe('También se reemplazan tus preferencias (perfil).')
  })
})
