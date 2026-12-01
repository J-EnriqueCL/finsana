// Ayudas de las pruebas: proveedor y cuotas en memoria, y peticiones HTTP. Nada de esto toca la red ni credenciales reales.
import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from '../supabase/functions/_compartido/cuotas.ts'
import type { Cuotas, Reserva } from '../supabase/functions/_compartido/cuotas.ts'
import type { OpcionesDeConsulta, ProveedorDeModelo, RespuestaDelProveedor, UsoDeTokens } from '../supabase/functions/_compartido/proveedor.ts'

export const UID_A = 'aaaaaaaa-0000-4000-8000-000000000001'
export const UID_B = 'bbbbbbbb-0000-4000-8000-000000000002'

export const PROPUESTA_OK = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '2' } }
export const PREGUNTA_OK = '¿Puedo gastar {IMPORTE_1} dentro de 2 meses?'

/** Proveedor simulado: responde de una cola (o la respuesta por omision) y guarda las preguntas que recibio. */
export class ProveedorSimulado implements ProveedorDeModelo {
  cola: Array<unknown> = []
  porOmision: unknown = PROPUESTA_OK
  preguntas: string[] = []
  /** Las opciones (variante) con las que se llamo, en orden. */
  opciones: Array<OpcionesDeConsulta | undefined> = []
  /** El uso de tokens que informa el proveedor simulado (por omision, ninguno). */
  uso: UsoDeTokens | null = null
  async proponer(pregunta: string, opciones?: OpcionesDeConsulta): Promise<RespuestaDelProveedor> {
    this.preguntas.push(pregunta)
    this.opciones.push(opciones)
    const r = this.cola.length > 0 ? this.cola.shift() : this.porOmision
    if (r instanceof Error) throw r
    return { propuesta: r, uso: this.uso }
  }
}

/** Cuotas en memoria con la misma semantica que el SQL. */
export class CuotasMemoria implements Cuotas {
  filas = new Map<string, { consultas: number; fallos: number }>()
  private clave = (id: string, dia: string) => `${id}|${dia}`
  async reservar(id: string, dia: string): Promise<Reserva> {
    const k = this.clave(id, dia)
    const f = this.filas.get(k) ?? { consultas: 0, fallos: 0 }
    this.filas.set(k, f)
    if (f.fallos >= FALLOS_POR_DIA) return { estado: 'FALLOS_AGOTADOS' }
    if (f.consultas >= CONSULTAS_POR_DIA) return { estado: 'CONSULTAS_AGOTADAS' }
    f.consultas++
    return { estado: 'RESERVADA', consultas: f.consultas, fallos: f.fallos }
  }
  async registrarFallo(id: string, dia: string): Promise<void> {
    const f = this.filas.get(this.clave(id, dia))
    if (!f) return
    f.consultas = Math.max(f.consultas - 1, 0)
    f.fallos = Math.min(f.fallos + 1, FALLOS_POR_DIA)
  }
  async devolverConsulta(id: string, dia: string): Promise<void> {
    const f = this.filas.get(this.clave(id, dia))
    if (f) f.consultas = Math.max(f.consultas - 1, 0)
  }
  estado(id: string, dia: string) { return this.filas.get(this.clave(id, dia)) }
}

export const relojFijo = (iso: string) => () => new Date(iso)

export function peticion(cuerpo: unknown, cabeceras: Record<string, string> = { Authorization: 'Bearer token-de-prueba' }, metodo = 'POST'): Request {
  return new Request('https://ejemplo.invalid/functions/v1/asistente', {
    method: metodo,
    headers: cabeceras,
    body: metodo === 'GET' ? undefined : typeof cuerpo === 'string' ? cuerpo : JSON.stringify(cuerpo),
  })
}
