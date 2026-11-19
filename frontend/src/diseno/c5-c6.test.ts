import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { FormularioMovimiento } from '../components/FormularioMovimiento'
import { PanoramaVista } from '../components/PanoramaDeCuentas'
import { Bienvenida, Etapas, Pregunta } from '../pages/Cuestionario'
import { PrimerUso } from '../pages/PrimerUso'
import { PREGUNTAS, entrarEnPaso, reiniciarOferta, type PasoPregunta } from '../util/cuestionario'
import { crearBorrador } from '../util/personalizacion'
import { mostrarImporte } from '../util/formato'
import { ETAPAS_DEL_CUESTIONARIO, anchoRelativo, etapaDe, fechaDeAyer, panoramaDe } from './presentacion'

const html = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
const nada = () => undefined

const POSICION = {
  activosTotales: '15000.00',
  activosLiquidos: '9000.00',
  inversiones: '4000.00',
  reservaEmergencia: '3000.00',
  saldoDeudas: '5000.00',
  pasivosRegistrados: '500.00',
  pasivosTotales: '5500.00',
  patrimonio: '9500.00',
  cuotasPrevistas: '600.00',
}

describe('atajo «Ayer»', () => {
  it('es el día anterior, también al cruzar mes, año y febrero bisiesto', () => {
    expect(fechaDeAyer('2026-11-19')).toBe('2026-11-18')
    expect(fechaDeAyer('2026-11-01')).toBe('2026-10-31')
    expect(fechaDeAyer('2026-01-01')).toBe('2025-12-31')
    expect(fechaDeAyer('2024-03-01')).toBe('2024-02-29')
    expect(fechaDeAyer('2026-03-01')).toBe('2026-02-28')
  })
})

describe('registro de un movimiento (C5)', () => {
  const formulario = (extra: Record<string, unknown> = {}) =>
    html(createElement(FormularioMovimiento, { inicial: null, fechaNegocio: '2026-11-19', categorias: [{ codigo: 'SALARIO', tipo: 'INGRESO' as const }], alCancelar: nada, alGuardar: nada, ...extra }))

  it('lo primero que se pide es el monto, y los campos de siempre siguen con sus etiquetas', () => {
    const h = formulario()
    const orden = ['Monto', 'Tipo', 'Categoría', 'Fecha', 'Concepto (opcional)'].map((t) => h.indexOf(`<span>${t}</span>`))
    expect(orden.every((i) => i >= 0)).toBe(true)
    expect(orden).toEqual([...orden].sort((a, b) => a - b))
  })

  it('«Hoy» y «Ayer» son atajos con su estado, y «Hoy» está marcado cuando la fecha es la de hoy', () => {
    const h = formulario()
    expect(h).toMatch(/<button[^>]*class="chip-fecha activo"[^>]*aria-pressed="true"[^>]*>Hoy<\/button>/)
    expect(h).toMatch(/<button[^>]*class="chip-fecha "[^>]*aria-pressed="false"[^>]*>Ayer<\/button>/)
  })

  it('al editar un movimiento de ayer, «Ayer» queda marcado y aparece «Usar la fecha de hoy»', () => {
    const h = formulario({ inicial: { id: 1, tipo: 'INGRESO', monto: '10.00', fecha: '2026-11-18', categoria: 'SALARIO', deudaId: null, concepto: null } })
    expect(h).toMatch(/class="chip-fecha activo"[^>]*aria-pressed="true"[^>]*>Ayer<\/button>/)
    expect(h).toContain('Usar la fecha de hoy')
    expect(h).toContain('Movimiento de otra fecha')
  })

  it('los botones de siempre siguen ahí', () => {
    const h = formulario()
    expect(h).toContain('>Guardar</button>')
    expect(h).toContain('>Cancelar</button>')
  })
})

describe('panorama de Mis cuentas (C5)', () => {
  it('muestra las cifras de la posición tal como las entrega la capa de datos, sin derivar ninguna', () => {
    const p = panoramaDe(POSICION)
    expect(p.patrimonio).toBe('9500.00')
    const valores = Object.fromEntries([...p.activos, ...p.pasivos].map((f) => [f.clave, f.valor]))
    expect(valores).toEqual({ activosTotales: '15000.00', activosLiquidos: '9000.00', inversiones: '4000.00', pasivosTotales: '5500.00', saldoDeudas: '5000.00', pasivosRegistrados: '500.00' })
    expect(p.reservaDentroDelDinero).toBe('3000.00')
  })

  it('no hay una fila de «otros bienes»: no es un dato de la posición y no se calcula', () => {
    const h = html(createElement(PanoramaVista, { panorama: panoramaDe(POSICION) }))
    expect(h).not.toMatch(/otros bienes<\/span>/i)
    expect(h).toContain('incluyen también otros bienes')
  })

  it('el ancho de cada barra es relativo al mayor del grupo y solo sirve para dibujar', () => {
    const p = panoramaDe(POSICION)
    const ancho = Object.fromEntries([...p.activos, ...p.pasivos].map((f) => [f.clave, f.ancho]))
    expect(ancho.activosTotales).toBe(100)
    expect(ancho.activosLiquidos).toBe(60)
    expect(ancho.inversiones).toBe(27)
    expect(ancho.saldoDeudas).toBe(33)
    expect(anchoRelativo('0.00', 100)).toBe(0)
    expect(anchoRelativo('-5.00', 100)).toBe(0)
    expect(anchoRelativo('abc', 100)).toBe(0)
    expect(anchoRelativo('50', 0)).toBe(0)
  })

  it('cada barra lleva su cifra en texto y el patrimonio se muestra con su signo', () => {
    const h = html(createElement(PanoramaVista, { panorama: panoramaDe({ ...POSICION, patrimonio: '-1200.00' }) }))
    for (const v of ['15000.00', '9000.00', '4000.00', '5500.00', '5000.00', '500.00']) expect(h).toContain(mostrarImporte(v))
    expect(h).toContain(mostrarImporte('-1200.00'))
    expect(h).toContain('panorama-cifra negativo')
    expect(h).toContain('Dentro del dinero hay ' + mostrarImporte('3000.00'))
  })

  it('sin nada registrado hay un estado vacío que explica qué verás', () => {
    const cero = { ...POSICION, activosTotales: '0.00', activosLiquidos: '0.00', inversiones: '0.00', reservaEmergencia: '0.00', saldoDeudas: '0.00', pasivosRegistrados: '0.00', pasivosTotales: '0.00', patrimonio: '0.00' }
    const p = panoramaDe(cero)
    expect(p.vacio).toBe(true)
    expect(html(createElement(PanoramaVista, { panorama: p }))).toContain('data-panorama="vacio"')
  })

  it('con Inversiones o Deudas apagados, su fila solo aparece si tiene saldo', () => {
    const sin = panoramaDe({ ...POSICION, inversiones: '0.00', saldoDeudas: '0.00' }, { inversiones: false, deudas: false })
    expect(sin.activos.map((f) => f.clave)).not.toContain('inversiones')
    expect(sin.pasivos.map((f) => f.clave)).not.toContain('saldoDeudas')
    const con = panoramaDe(POSICION, { inversiones: false, deudas: false })
    expect(con.activos.map((f) => f.clave)).toContain('inversiones')
    expect(con.pasivos.map((f) => f.clave)).toContain('saldoDeudas')
    expect(panoramaDe({ ...POSICION, inversiones: '0.00' }).activos.map((f) => f.clave)).toContain('inversiones')
  })
})

describe('onboarding (C6)', () => {
  it('las etapas agrupan las seis preguntas, cada una en una sola etapa y en orden', () => {
    const todas = ETAPAS_DEL_CUESTIONARIO.flatMap((e) => [...e.pasos])
    expect(todas).toEqual([...PREGUNTAS])
    for (const p of PREGUNTAS) expect(etapaDe(p)).toBeGreaterThanOrEqual(0)
    expect(etapaDe('BIENVENIDA')).toBe(-1)
    expect(etapaDe('REVISION')).toBe(-1)
    expect(ETAPAS_DEL_CUESTIONARIO.map((e) => e.nombre)).toEqual(['Sobre ti', 'Qué quieres ver', 'Cómo quieres verlo'])
  })

  it('la etapa actual va marcada, las anteriores como listas con icono y texto', () => {
    const h = html(createElement(Etapas, { paso: 'P5' }))
    expect(h.match(/aria-current="step"/g)).toHaveLength(1)
    expect(h).toMatch(/class="actual"[^>]*aria-current="step"|aria-current="step"[^>]*class="actual"/)
    expect(h.match(/ \(lista\)/g)).toHaveLength(2)
    expect(h).toContain('Sobre ti')
    expect(h).toContain('Cómo quieres verlo')
    expect(html(createElement(Etapas, { paso: 'P1' }))).not.toContain('(lista)')
  })

  it('cada pregunta muestra su etapa, su progreso de siempre y sus botones', () => {
    const b = crearBorrador()
    for (const p of PREGUNTAS as readonly PasoPregunta[]) {
      const h = html(createElement(Pregunta, { paso: p, borrador: entrarEnPaso(b, p), desdeRevision: false, alCambiar: nada, alAdelante: nada, alAtras: nada, alCancelar: nada }))
      expect(h).toContain('class="etapas"')
      expect(h).toContain(`Pregunta ${(PREGUNTAS as readonly string[]).indexOf(p) + 1} de 6`)
      expect(h).toContain('role="progressbar"')
    }
  })

  it('la bienvenida es breve y conserva sus promesas, sus botones y la posibilidad de dejarlo para después sin perder nada', () => {
    const h = html(createElement(Bienvenida, { modo: 'PRIMER_USO', enCurso: false, alEmpezar: nada, alPosponer: nada, alCancelar: nada }))
    expect(h).toContain('Vamos a ajustar FinSana a tu manera')
    expect(h).toContain('Son 6 preguntas cortas')
    expect(h).toContain('Tus datos se quedan en este teléfono.')
    expect(h).toContain('Lo que apagues no se borra, y puedes cambiarlo cuando quieras en Más.')
    expect(h).toContain('Configurar después')
    expect(h).toContain('no se pierde nada')
    expect(h.match(/<li>/g)).toHaveLength(2)
    expect(h.length).toBeLessThan(2600)
  })

  it('en una repetición no ofrece «Configurar después» y conserva su promesa extra', () => {
    const h = html(createElement(Bienvenida, { modo: 'REPETICION', enCurso: false, alEmpezar: nada, alPosponer: nada, alCancelar: nada }))
    expect(h).not.toContain('Configurar después')
    expect(h).toContain('Si no respondes las preguntas sobre tu conocimiento y tus situaciones, tu configuración actual no cambia.')
  })
})

describe('primer uso (C6)', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    reiniciarOferta()
  })

  it('con capacidad y sin posponer, la espera muestra la marca y «Iniciando…» (no la aplicación)', () => {
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false } })
    reiniciarOferta()
    const h = html(createElement(PrimerUso, null, createElement('p', null, 'La aplicación')))
    expect(h).toContain('arranque-marca')
    expect(h).toContain('Iniciando…')
    expect(h).not.toContain('La aplicación')
  })

  it('sin capacidad la aplicación aparece al instante, como siempre', () => {
    vi.stubGlobal('window', {})
    const h = html(createElement(PrimerUso, null, createElement('p', null, 'La aplicación')))
    expect(h).toBe('<p>La aplicación</p>')
  })
})
