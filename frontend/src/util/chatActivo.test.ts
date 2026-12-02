import { afterEach, describe, expect, it, vi } from 'vitest'
import fuenteApp from '../App.tsx?raw'
import fuenteMas from '../pages/Mas.tsx?raw'
import fuentePuerta from './chatActivo.ts?raw'

/**
 * La puerta del chat: `CON_CHAT` es de CONSTRUCCIÓN (`import.meta.env.MODE === 'prueba'`) y `chatDisponible()` exige además la capacidad `asistente` dentro del
 * objeto que declara `personalizacion: true`. Cada caso carga el módulo de nuevo con otro modo.
 */

const cargar = async (modo: string, capacidades: unknown) => {
  vi.resetModules()
  vi.stubEnv('MODE', modo)
  vi.stubGlobal('window', capacidades === undefined ? {} : { finsanaCapacidades: capacidades })
  return import('./chatActivo')
}

afterEach(() => {
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
})

const CON_TODO = { personalizacion: true, asistente: true }

describe('la puerta del chat financiero', () => {
  it('en la construcción normal nunca está abierta, ni siquiera con la capacidad', async () => {
    const m = await cargar('production', CON_TODO)
    expect(m.CON_CHAT).toBe(false)
    expect(m.chatDisponible()).toBe(false)
  })

  it('en el modo de las pruebas de Vitest tampoco', async () => {
    const m = await cargar('test', CON_TODO)
    expect(m.CON_CHAT).toBe(false)
    expect(m.chatDisponible()).toBe(false)
  })

  it('solo en la construcción de prueba y con la capacidad está abierta', async () => {
    const m = await cargar('prueba', CON_TODO)
    expect(m.CON_CHAT).toBe(true)
    expect(m.chatDisponible()).toBe(true)
  })

  it('en la construcción de prueba, sin la capacidad correcta sigue cerrada', async () => {
    for (const raro of [undefined, null, {}, { personalizacion: true }, { personalizacion: true, asistente: 'true' }, { personalizacion: true, asistente: 1 }, { personalizacion: false, asistente: true }, { asistente: true }, 'asistente']) {
      const m = await cargar('prueba', raro)
      expect(m.CON_CHAT).toBe(true)
      expect(m.chatDisponible(), JSON.stringify(raro)).toBe(false)
    }
  })

  it('sin window (entorno sin navegador) no hay chat', async () => {
    vi.resetModules()
    vi.stubEnv('MODE', 'prueba')
    vi.stubGlobal('window', undefined)
    const m = await import('./chatActivo')
    expect(m.chatDisponible()).toBe(false)
  })
})

/**
 * Invariantes de CONSTRUCCIÓN (D2, opción B) que el renderizado no ve: lo que importan `App.tsx`, `Mas.tsx` y la puerta decide si el chat entra en el paquete
 * normal. Son comprobaciones sobre el texto del código; el control definitivo es el escaneo del paquete construido en `compilar.ps1`.
 */
describe('el chat no entra en el paquete normal: cómo lo cargan App, Más y la puerta', () => {
  const importaElChat = /from\s+['"](?:\.\.?\/)+(?:util\/chat|api\/chat|pages\/Chat)['"]/

  it('la puerta compara el modo con un literal (Rollup debe poder resolverlo al construir)', () => {
    expect(fuentePuerta).toMatch(/export const CON_CHAT: boolean = import\.meta\.env\.MODE === 'prueba'/)
  })

  it('ni App, ni Más, ni la puerta importan el chat de forma estática', () => {
    for (const [nombre, fuente] of [['App.tsx', fuenteApp], ['pages/Mas.tsx', fuenteMas], ['util/chatActivo.ts', fuentePuerta]]) {
      expect(fuente.length, `${nombre} se leyó vacío`).toBeGreaterThan(100)
      expect(fuente, nombre).not.toMatch(importaElChat)
    }
  })

  it('App carga la pantalla solo con CON_CHAT y con una importación dinámica, y la ruta existe solo con CON_CHAT', () => {
    expect(fuenteApp).toMatch(/const Chat = CON_CHAT \? lazy\(\(\) => import\('\.\/pages\/Chat'\)/)
    expect(fuenteApp).toMatch(/\{CON_CHAT && \(\s*<Route\s+path="chat"/)
    expect(fuenteApp.match(/pages\/Chat/g)?.length).toBe(1)
  })

  it('Más muestra el bloque del chat solo con CON_CHAT y conChat', () => {
    expect(fuenteMas).toMatch(/\{CON_CHAT && conChat && \(/)
  })
})
