import { describe, expect, it } from 'vitest'
import css from '../styles.css?raw'

/**
 * Contraste WCAG de los tokens de color de `styles.css`, en claro y en oscuro. Lee el archivo real: si alguien cambia un token a algo ilegible, esta
 * prueba falla. Texto normal: 4,5:1. Elementos gráficos (barras, líneas): 3:1.
 */
const canal = (v: number) => {
  const c = v / 255
  return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
}
function luminancia(hex: string): number {
  const h = hex.replace('#', '')
  const n = h.length === 3 ? h.split('').map((x) => x + x).join('') : h
  const [r, g, b] = [0, 2, 4].map((i) => parseInt(n.slice(i, i + 2), 16))
  return 0.2126 * canal(r) + 0.7152 * canal(g) + 0.0722 * canal(b)
}
function contraste(a: string, b: string): number {
  const [x, y] = [luminancia(a), luminancia(b)].sort((p, q) => q - p)
  return (x + 0.05) / (y + 0.05)
}

const hoja = css.replace(/\r\n/g, '\n')

/** El cuerpo de la regla que empieza en [inicio] (hasta su llave de cierre). */
function cuerpo(inicio: string): string {
  const i = hoja.indexOf(inicio)
  if (i < 0) throw new Error('no está el bloque ' + inicio)
  const abre = hoja.indexOf('{', i)
  let nivel = 0
  for (let k = abre; k < hoja.length; k++) {
    if (hoja[k] === '{') nivel++
    if (hoja[k] === '}' && --nivel === 0) return hoja.slice(abre + 1, k)
  }
  throw new Error('bloque sin cerrar ' + inicio)
}
function tokens(bloque: string): Record<string, string> {
  const t: Record<string, string> = {}
  for (const m of bloque.matchAll(/(--[a-z0-9-]+):\s*([^;]+);/g)) t[m[1]] = m[2].trim()
  return t
}

const claro = tokens(cuerpo('\n:root {'))
const oscuro = tokens(cuerpo(":root[data-tema='oscuro'] {"))
const oscuroSistema = tokens(cuerpo(":root:not([data-tema='claro']) {"))

const TEXTO: Array<[string, string]> = [
  ['--texto', '--fondo'],
  ['--texto', '--superficie'],
  ['--suave', '--fondo'],
  ['--suave', '--superficie'],
  ['--primario', '--superficie'], // los enlaces
  ['--primario', '--fondo'],
  ['--primario-texto', '--primario'], // botones y opción activa
  ['--ok', '--ok-fondo'],
  ['--alerta', '--alerta-fondo'],
  ['--info', '--info-fondo'],
  ['--peligro', '--superficie'],
  ['--g-eje', '--superficie'],
  // rediseño, fase 1: selección, chips y color del asistente
  ['--primario-suave-texto', '--primario-suave'],
  ['--asistente-texto', '--asistente'],
  ['--asistente-suave-texto', '--asistente-suave'],
  ['--asistente', '--superficie'], // icono y pestaña del chat
]
const GRAFICO = ['--g-ingreso', '--g-salida', '--g-resultado']

for (const [nombre, t] of [['claro', claro], ['oscuro', oscuro], ['oscuro del sistema', oscuroSistema]] as const) {
  describe(`contraste WCAG AA, tema ${nombre}`, () => {
    for (const [a, b] of TEXTO) {
      it(`${a} sobre ${b} llega a 4,5:1`, () => {
        expect(t[a], a).toBeTruthy()
        expect(t[b], b).toBeTruthy()
        expect(contraste(t[a], t[b])).toBeGreaterThanOrEqual(4.5)
      })
    }
    for (const g of GRAFICO) {
      it(`${g} contra la superficie llega a 3:1`, () => {
        expect(contraste(t[g], t['--superficie'])).toBeGreaterThanOrEqual(3)
      })
    }
    it('las tres series de la gráfica son colores distintos', () => {
      expect(new Set(GRAFICO.map((g) => t[g])).size).toBe(GRAFICO.length)
    })
  })
}

/** Los colores de categoría de la dona y de las filas de movimientos (Alcance E): 3:1 contra la superficie y todos distintos, en claro y en oscuro. */
const CATEGORIAS = ['vivienda', 'alimentacion', 'transporte', 'servicios', 'salud', 'educacion', 'entretenimiento', 'otros-gastos', 'deuda', 'otras'].map((c) => `--c-${c}`)
for (const [nombre, t] of [['claro', claro], ['oscuro', oscuro], ['oscuro del sistema', oscuroSistema]] as const) {
  describe(`colores de categoría, tema ${nombre}`, () => {
    for (const c of CATEGORIAS) {
      it(`${c} contra la superficie llega a 3:1`, () => {
        expect(t[c], c).toBeTruthy()
        expect(contraste(t[c], t['--superficie'])).toBeGreaterThanOrEqual(3)
      })
    }
    it('los diez colores son distintos', () => {
      expect(new Set(CATEGORIAS.map((c) => t[c])).size).toBe(CATEGORIAS.length)
    })
  })
}

/** Los colores de tipo de activo (dona «Lo que tienes», Alcance E segunda tanda): 3:1 contra la superficie y distintos entre sí, en claro y en oscuro. */
const ACTIVOS = ['liquido', 'inversion', 'inmueble', 'vehiculo', 'otro'].map((c) => `--c-activo-${c}`)
for (const [nombre, t] of [['claro', claro], ['oscuro', oscuro], ['oscuro del sistema', oscuroSistema]] as const) {
  describe(`colores de tipo de activo, tema ${nombre}`, () => {
    for (const c of ACTIVOS) {
      it(`${c} contra la superficie llega a 3:1`, () => {
        expect(t[c], c).toBeTruthy()
        expect(contraste(t[c], t['--superficie'])).toBeGreaterThanOrEqual(3)
      })
    }
    it('los cinco colores son distintos', () => {
      expect(new Set(ACTIVOS.map((c) => t[c])).size).toBe(ACTIVOS.length)
    })
  })
}

/**
 * Los colores de «Lo que debes» (Alcance E, P5): 3:1 contra la superficie, distintos entre sí y de los cinco de activos (van en la MISMA tarjeta, así que un tono no puede
 * significar dos cosas), y ninguno rojo (las deudas no se leen como alarma sin motivo). En claro, en oscuro y en oscuro del sistema.
 */
const DEUDAS = ['tarjeta', 'prestamo', 'hipoteca', 'vehicular', 'educativa', 'otra', 'pasivos'].map((c) => `--c-deuda-${c}`)
function tono(hex: string): number {
  const n = hex.replace('#', '')
  const [r, g, b] = [0, 2, 4].map((i) => parseInt(n.slice(i, i + 2), 16) / 255)
  const max = Math.max(r, g, b)
  const min = Math.min(r, g, b)
  if (max === min) return 0
  const d = max - min
  const h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4
  return Math.round(((h * 60) + 360) % 360)
}
for (const [nombre, t] of [['claro', claro], ['oscuro', oscuro], ['oscuro del sistema', oscuroSistema]] as const) {
  describe(`colores de tipo de deuda, tema ${nombre}`, () => {
    for (const c of DEUDAS) {
      it(`${c} contra la superficie llega a 3:1`, () => {
        expect(t[c], c).toBeTruthy()
        expect(contraste(t[c], t['--superficie'])).toBeGreaterThanOrEqual(3)
      })
    }
    it('los siete colores son distintos entre sí', () => {
      expect(new Set(DEUDAS.map((c) => t[c])).size).toBe(DEUDAS.length)
    })
    it('ninguno es igual a un color de tipo de activo (van en la misma tarjeta)', () => {
      const activos = new Set(ACTIVOS.map((c) => t[c]))
      for (const c of DEUDAS) expect(activos.has(t[c]), c).toBe(false)
    })
    it('ninguno es rojo (tono entre 345° y 12°)', () => {
      for (const c of DEUDAS) {
        const h = tono(t[c])
        expect(h > 12 && h < 345, `${c} tiene el tono ${h}°`).toBe(true)
      }
    })
  })
}

describe('tema oscuro', () => {
  it('el oscuro del sistema y el oscuro elegido a mano tienen EXACTAMENTE los mismos tokens', () => {
    expect(oscuroSistema).toEqual(oscuro)
  })
  it('cubre todos los tokens de color que define el claro', () => {
    const colores = Object.keys(claro).filter((k) => /^--(fondo|superficie|texto|suave|borde|primario|primario-texto|primario-suave|primario-suave-texto|asistente|asistente-texto|asistente-suave|asistente-suave-texto|ok|ok-fondo|alerta|alerta-fondo|peligro|info|info-fondo|g-[a-z]+|sombra)$/.test(k))
    expect(colores.length).toBeGreaterThan(15)
    for (const k of colores) expect(oscuro[k], k).toBeTruthy()
  })
})

describe('colores fijos de la tarjeta principal', () => {
  const pares: Array<[string, string, string]> = [
    ['claro, resultado negativo', '#ffffff', '#92400e'],
    ['oscuro, resultado positivo', '#052e2a', oscuro['--primario']],
    ['oscuro, resultado negativo', '#3b2400', '#fbbf24'],
    ['claro, resultado positivo', claro['--primario-texto'], claro['--primario']],
  ]
  for (const [nombre, texto, fondo] of pares) {
    it(`${nombre}: 4,5:1`, () => {
      expect(contraste(texto, fondo)).toBeGreaterThanOrEqual(4.5)
    })
  }
  it('esos colores siguen escritos en la hoja de estilos', () => {
    for (const hex of ['#92400e', '#052e2a', '#3b2400', '#fbbf24']) expect(hoja).toContain(hex)
  })
})
