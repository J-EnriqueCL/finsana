import { describe, expect, it } from 'vitest'
import type { NivelRiesgo, NivelSalud } from '../api/tipos'
import { conclusionDelAnalisis } from './conclusion'

const SALUDES: NivelSalud[] = ['CRITICA', 'BAJA', 'MEDIA', 'BUENA', 'EXCELENTE']
const RIESGOS: NivelRiesgo[] = ['BAJO', 'MEDIO', 'ALTO']
const a = (salud: NivelSalud, riesgo: NivelRiesgo, hayAlertas = false) => ({ resultado: { salud: { nivel: salud }, riesgo: { nivel: riesgo } }, hayAlertas })

describe('conclusión del análisis en lenguaje llano', () => {
  it('cada combinación de niveles produce un título y un texto, con el mes y sin cifras', () => {
    for (const s of SALUDES) {
      for (const r of RIESGOS) {
        const c = conclusionDelAnalisis(a(s, r), '2026-10')
        expect(c.titulo.length).toBeGreaterThan(5)
        expect(c.texto).toContain('octubre de 2026')
        expect(c.texto).toContain('Según el modelo')
        expect(c.texto.replace(/2026/, '')).not.toMatch(/\d/)
      }
    }
  })

  it('el título repite los niveles del motor, no los reinterpreta', () => {
    expect(conclusionDelAnalisis(a('BUENA', 'BAJO'), '2026-10').titulo).toBe('Salud buena y riesgo bajo')
    expect(conclusionDelAnalisis(a('CRITICA', 'ALTO'), '2026-10').titulo).toBe('Salud crítica y riesgo alto')
    expect(conclusionDelAnalisis(a('MEDIA', 'MEDIO'), '2026-10').titulo).toBe('Salud media y riesgo medio')
  })

  it('el tono: verde solo con salud buena o excelente y riesgo bajo; alerta con salud baja o crítica, riesgo alto o alertas', () => {
    expect(conclusionDelAnalisis(a('BUENA', 'BAJO'), '2026-10').tono).toBe('ok')
    expect(conclusionDelAnalisis(a('EXCELENTE', 'BAJO'), '2026-10').tono).toBe('ok')
    expect(conclusionDelAnalisis(a('BUENA', 'MEDIO'), '2026-10').tono).toBe('info')
    expect(conclusionDelAnalisis(a('MEDIA', 'BAJO'), '2026-10').tono).toBe('info')
    expect(conclusionDelAnalisis(a('BAJA', 'BAJO'), '2026-10').tono).toBe('alerta')
    expect(conclusionDelAnalisis(a('CRITICA', 'MEDIO'), '2026-10').tono).toBe('alerta')
    expect(conclusionDelAnalisis(a('EXCELENTE', 'ALTO'), '2026-10').tono).toBe('alerta')
  })

  it('unas alertas nunca dejan una conclusión tranquilizadora, aunque los niveles sean buenos', () => {
    const c = conclusionDelAnalisis(a('EXCELENTE', 'BAJO', true), '2026-10')
    expect(c.tono).toBe('alerta')
    expect(c.texto).toContain('Hay alertas que conviene revisar')
    expect(conclusionDelAnalisis(a('EXCELENTE', 'BAJO', false), '2026-10').texto).not.toContain('alertas')
  })

  it('no promete ni garantiza nada', () => {
    for (const s of SALUDES) for (const r of RIESGOS) expect(conclusionDelAnalisis(a(s, r, true), '2026-10').texto).not.toMatch(/garantiz|asegur|seguro|predic|probabilidad/i)
  })
})
