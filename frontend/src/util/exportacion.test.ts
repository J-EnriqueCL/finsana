import { afterEach, describe, expect, it, vi } from 'vitest'
import { tieneCapacidad } from '../api/capacidades'
import { errorDeContrasena, textoRecordatorio, textoUltimaExportacion } from './exportacion'

describe('exportacion: textos y contraseña', () => {
  it('el recordatorio del primer acceso explica que los datos viven solo en el teléfono', () => {
    expect(textoRecordatorio('PRIMER_ACCESO', null)).toContain('solo en este teléfono')
  })
  it('el recordatorio periódico dice cuántos días, en singular y plural', () => {
    expect(textoRecordatorio('PERIODICO', 95)).toContain('Hace 95 días')
    expect(textoRecordatorio('PERIODICO', 1)).toContain('Hace 1 día ')
    expect(textoRecordatorio('PERIODICO', null)).toContain('mucho tiempo')
  })
  it('la última exportación se describe, o se dice que no hay', () => {
    expect(textoUltimaExportacion(null, null)).toBe('Todavía no has exportado tus datos.')
    expect(textoUltimaExportacion(undefined, null)).toBe('Todavía no has exportado tus datos.')
    expect(textoUltimaExportacion(0, false)).toBe('Última exportación: hoy.')
    expect(textoUltimaExportacion(3, true)).toBe('Última exportación: hace 3 días (cifrada).')
  })
  it('la contraseña vacía significa sin cifrar y es válida', () => {
    expect(errorDeContrasena('', '')).toBeNull()
  })
  it('una contraseña corta, larga o sin confirmar se rechaza con su motivo', () => {
    expect(errorDeContrasena('corta', 'corta')).toContain('al menos 8')
    expect(errorDeContrasena('x'.repeat(129), 'x'.repeat(129))).toContain('128')
    expect(errorDeContrasena('12345678', '1234567')).toContain('no coinciden')
    expect(errorDeContrasena('12345678', '12345678')).toBeNull()
  })
})

describe('capacidades de la variante comercial', () => {
  afterEach(() => vi.unstubAllGlobals())
  const poner = (valor: unknown) => vi.stubGlobal('window', { finsanaCapacidades: valor })

  it('sin objeto no hay ninguna', () => {
    vi.stubGlobal('window', {})
    expect(tieneCapacidad('exportacion')).toBe(false)
    expect(tieneCapacidad('derechos')).toBe(false)
  })
  it('solo cuenta true y dentro de una declaración con personalizacion', () => {
    poner({ personalizacion: true, personalizacionPospuesta: false, exportacion: true, derechos: true })
    expect(tieneCapacidad('exportacion')).toBe(true)
    expect(tieneCapacidad('derechos')).toBe(true)
    poner({ personalizacion: true, exportacion: 'true', derechos: 1 })
    expect(tieneCapacidad('exportacion')).toBe(false)
    expect(tieneCapacidad('derechos')).toBe(false)
    poner({ exportacion: true })
    expect(tieneCapacidad('exportacion')).toBe(false)
  })
  it('la variante prueba (sin esas capacidades) no las tiene', () => {
    poner({ personalizacion: true, personalizacionPospuesta: true })
    expect(tieneCapacidad('exportacion')).toBe(false)
  })
  it('un acceso que lanza se trata como ausente', () => {
    vi.stubGlobal('window', { get finsanaCapacidades() { throw new Error('x') } })
    expect(tieneCapacidad('exportacion')).toBe(false)
  })
})
