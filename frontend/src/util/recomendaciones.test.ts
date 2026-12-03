import { describe, expect, it } from 'vitest'
import type { NivelExplicacion, Recomendacion } from '../api/tipos'
import { presentarRecomendaciones } from './recomendaciones'

const rec = (prioridad: number, tipo: Recomendacion['tipo']): Recomendacion => ({
  codigo: `R${prioridad}`,
  prioridad,
  tipo,
  categoria: 'X',
  titulo: `Título ${prioridad}`,
  explicacion: `Explicación ${prioridad}`,
  evidencia: {},
})

/** Los cinco casos del documento (el quinto, con una lista vacía simulada: no se alcanza con el motor real). */
const CASOS: Record<string, Recomendacion[]> = {
  'alertas y acciones': [rec(1, 'ALERTA'), rec(2, 'ALERTA'), rec(3, 'ACCION'), rec(4, 'ACCION'), rec(5, 'INFORMATIVA')],
  'alertas, sin acciones': [rec(1, 'ALERTA'), rec(2, 'INFORMATIVA')],
  'alertas, sin acciones ni informativas': [rec(1, 'ALERTA')],
  'sin alertas, con acciones': [rec(3, 'ACCION'), rec(4, 'ACCION'), rec(5, 'INFORMATIVA')],
  'solo informativas': [rec(5, 'INFORMATIVA'), rec(6, 'INFORMATIVA')],
  'sin ninguna recomendación': [],
}
const ESTILOS: NivelExplicacion[] = ['UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS']
const prios = (l: Recomendacion[]) => l.map((r) => r.prioridad)

describe('sin estilo (sin capacidad o sin perfil) y «Varias opciones»: la lista de siempre', () => {
  it.each([null, 'VARIAS_OPCIONES'] as const)('con %s no se agrupa nada y se ordena por prioridad', (estilo) => {
    const p = presentarRecomendaciones([rec(3, 'ACCION'), rec(1, 'ALERTA'), rec(2, 'INFORMATIVA')], estilo)
    expect(p.modo).toBe('LISTA')
    expect(prios(p.todas)).toEqual([1, 2, 3])
    expect(p.destacada).toBeNull()
    expect(p.alertas).toEqual([])
    expect(p.resto).toEqual([])
  })

  it('una lista vacía se reconoce como vacía en cualquier estilo (la interfaz decide el aviso)', () => {
    for (const estilo of [null, ...ESTILOS]) expect(presentarRecomendaciones([], estilo).vacio).toBe(true)
  })
})

describe('«Destacar una acción»', () => {
  const p = (c: string) => presentarRecomendaciones(CASOS[c], 'UNA_ACCION')

  it('alertas y acciones: alertas abiertas, la primera acción destacada y el resto plegado (las demás acciones y las informativas)', () => {
    const r = p('alertas y acciones')
    expect(r.modo).toBe('ZONAS')
    expect(prios(r.alertas)).toEqual([1, 2])
    expect(r.destacada?.prioridad).toBe(3)
    expect(prios(r.resto)).toEqual([4, 5])
    expect(r.restoPlegado).toBe(true)
  })

  it('alertas, sin acciones: alertas y, solo si hay informativas, el resto; sin acción destacada', () => {
    const r = p('alertas, sin acciones')
    expect(prios(r.alertas)).toEqual([1])
    expect(r.destacada).toBeNull()
    expect(prios(r.resto)).toEqual([2])
    const sinInfo = p('alertas, sin acciones ni informativas')
    expect(sinInfo.resto).toEqual([])
    expect(sinInfo.destacada).toBeNull()
  })

  it('sin alertas, con acciones: sin zona de alertas; acción destacada y resto', () => {
    const r = p('sin alertas, con acciones')
    expect(r.alertas).toEqual([])
    expect(r.destacada?.prioridad).toBe(3)
    expect(prios(r.resto)).toEqual([4, 5])
  })

  it('solo informativas: se muestran abiertas, porque serían todo el contenido', () => {
    const r = p('solo informativas')
    expect(r.alertas).toEqual([])
    expect(r.destacada).toBeNull()
    expect(prios(r.resto)).toEqual([5, 6])
    expect(r.restoPlegado).toBe(false)
  })

  it('sin ninguna recomendación: estado vacío', () => {
    expect(p('sin ninguna recomendación')).toMatchObject({ modo: 'ZONAS', vacio: true, alertas: [], destacada: null, resto: [] })
  })
})

describe('«Destacar solo lo importante»', () => {
  const p = (c: string) => presentarRecomendaciones(CASOS[c], 'SOLO_ALERTAS')

  it('con alertas: alertas abiertas, sin acción destacada y todo lo demás en el resto plegado', () => {
    const r = p('alertas y acciones')
    expect(prios(r.alertas)).toEqual([1, 2])
    expect(r.destacada).toBeNull()
    expect(prios(r.resto)).toEqual([3, 4, 5])
    expect(r.restoPlegado).toBe(true)
  })

  it('sin alertas, con acciones: las acciones se muestran ABIERTAS (nunca queda toda la orientación tras un pliegue)', () => {
    const r = p('sin alertas, con acciones')
    expect(r.alertas).toEqual([])
    expect(r.destacada).toBeNull()
    expect(prios(r.resto)).toEqual([3, 4, 5])
    expect(r.restoPlegado).toBe(false)
  })

  it('el resto solo se pliega cuando hay alertas: la intención es reducir el ruido cuando las hay', () => {
    for (const [caso, recs] of Object.entries(CASOS)) {
      const r = presentarRecomendaciones(recs, 'SOLO_ALERTAS')
      const hayAlertas = recs.some((x) => x.tipo === 'ALERTA')
      if (r.resto.length > 0) expect(r.restoPlegado, caso).toBe(hayAlertas)
    }
  })

  it('nunca el resto plegado es el único contenido: con resto plegado siempre hay alertas (o una acción destacada)', () => {
    for (const estilo of ESTILOS) {
      for (const [caso, recs] of Object.entries(CASOS)) {
        const r = presentarRecomendaciones(recs, estilo)
        if (r.modo === 'ZONAS' && r.resto.length > 0 && r.restoPlegado) expect(r.alertas.length > 0 || r.destacada !== null, `${estilo} · ${caso}`).toBe(true)
      }
    }
  })

  it('solo alertas: sin resto; solo informativas abiertas; sin ninguna recomendación, estado vacío', () => {
    expect(p('alertas, sin acciones ni informativas').resto).toEqual([])
    expect(p('solo informativas')).toMatchObject({ restoPlegado: false })
    expect(p('sin ninguna recomendación')).toMatchObject({ vacio: true })
  })

  it('con alertas e informativas (sin acciones), el resto se pliega: hay alertas que reducen el ruido', () => {
    expect(p('alertas, sin acciones')).toMatchObject({ restoPlegado: true })
  })
})

describe('invariantes en cualquier estilo y caso', () => {
  for (const estilo of ESTILOS) {
    for (const [nombre, recs] of Object.entries(CASOS)) {
      it(`${estilo} · ${nombre}: no se pierde ninguna recomendación, las alertas nunca van al resto y la prioridad es la original`, () => {
        const p = presentarRecomendaciones(recs, estilo)
        const vistas = p.modo === 'LISTA' ? p.todas : [...p.alertas, ...(p.destacada ? [p.destacada] : []), ...p.resto]
        expect([...prios(vistas)].sort((a, b) => a - b)).toEqual(prios(recs).sort((a, b) => a - b))
        expect(p.resto.some((r) => r.tipo === 'ALERTA')).toBe(false)
        expect(p.alertas.every((r) => r.tipo === 'ALERTA')).toBe(true)
        // todas las alertas de la entrada están en la zona de alertas (o en la lista completa)
        const alertasEntrada = recs.filter((r) => r.tipo === 'ALERTA').length
        if (p.modo === 'ZONAS') expect(p.alertas).toHaveLength(alertasEntrada)
        // la prioridad y el contenido de cada recomendación no se tocan
        for (const v of vistas) expect(recs.find((r) => r.codigo === v.codigo)).toBe(v)
        // solo hay acción destacada con «Destacar una acción» y con al menos una acción
        const hayAcciones = recs.some((r) => r.tipo === 'ACCION')
        expect(p.destacada !== null).toBe(estilo === 'UNA_ACCION' && hayAcciones)
      })
    }
  }

  it('la acción destacada es la primera ACCIÓN por prioridad, aunque llegue desordenada', () => {
    const p = presentarRecomendaciones([rec(9, 'ACCION'), rec(4, 'ACCION'), rec(1, 'ALERTA')], 'UNA_ACCION')
    expect(p.destacada?.prioridad).toBe(4)
  })

  it('no modifica la lista que recibe', () => {
    const entrada = [rec(3, 'ACCION'), rec(1, 'ALERTA')]
    const copia = JSON.stringify(entrada)
    presentarRecomendaciones(entrada, 'UNA_ACCION')
    expect(JSON.stringify(entrada)).toBe(copia)
  })
})
