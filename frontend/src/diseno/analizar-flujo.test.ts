import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { AyudaBreve, ProgresoDelAsistente } from '../pages/Analizar'

const nada = () => undefined
const progreso = (paso: number) => renderToStaticMarkup(createElement(ProgresoDelAsistente, { paso, irA: nada }))

describe('avance del asistente de Analizar (C4)', () => {
  it('dice en qué paso va, de cuántos, y su nombre', () => {
    expect(progreso(1)).toContain('Paso 1 de 4 · Movimientos')
    expect(progreso(2)).toContain('Paso 2 de 4 · Datos al cierre')
    expect(progreso(3)).toContain('Paso 3 de 4 · Gastos básicos')
    expect(progreso(4)).toContain('Paso 4 de 4 · Revisar y analizar')
  })

  it('la barra es accesible: rol, rango, valor y texto del valor', () => {
    const h = progreso(3)
    expect(h).toContain('role="progressbar"')
    expect(h).toContain('aria-valuemin="1"')
    expect(h).toContain('aria-valuemax="4"')
    expect(h).toContain('aria-valuenow="3"')
    expect(h).toContain('aria-valuetext="Paso 3 de 4: Gastos básicos"')
    expect(h).toContain('width:75%')
  })

  it('los cuatro pasos siguen siendo botones, en orden, con el actual marcado', () => {
    const h = progreso(2)
    const botones = [...h.matchAll(/<button[^>]*class="paso([^"]*)"[^>]*>/g)]
    expect(botones).toHaveLength(4)
    for (const nombre of ['Movimientos', 'Datos al cierre', 'Gastos básicos', 'Revisar y analizar']) expect(h).toContain(`<span class="paso-nombre">${nombre}</span>`)
    expect(h.match(/aria-current="step"/g)).toHaveLength(1)
    expect(h).toMatch(/class="paso actual[^"]*"[^>]*aria-current="step"|aria-current="step"[^>]*class="paso actual/)
  })

  it('los pasos anteriores al actual se marcan como vistos con icono y con texto, no solo con color', () => {
    expect(progreso(1)).not.toContain('visto')
    const h3 = progreso(3)
    expect(h3.match(/ \(visto\)/g)).toHaveLength(2)
    expect(h3.match(/class="paso[^"]*visto/g)).toHaveLength(2)
    expect(h3).toMatch(/paso-numero"><svg/)
    expect(progreso(4).match(/ \(visto\)/g)).toHaveLength(3)
  })

  it('el paso actual y los futuros conservan su número', () => {
    const h = progreso(2)
    expect(h).toContain('<span class="paso-numero">2</span>')
    expect(h).toContain('<span class="paso-numero">3</span>')
    expect(h).toContain('<span class="paso-numero">4</span>')
  })
})

describe('ayuda breve', () => {
  it('es un pliegue cerrado con una frase corta', () => {
    const h = renderToStaticMarkup(createElement(AyudaBreve, { titulo: '¿Para qué?', children: 'Porque sí.' }))
    expect(h).toBe('<details class="ayuda-breve"><summary>¿Para qué?</summary><p>Porque sí.</p></details>')
    expect(h).not.toContain(' open')
  })
})
