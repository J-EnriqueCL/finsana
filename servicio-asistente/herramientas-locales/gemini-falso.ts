// «Gemini» de mentira, SOLO para las pruebas locales (etapa 3b, tramo 1). Imita lo minimo de `generateContent`: valida la cabecera de la clave (falsa) y
// devuelve propuestas fijas segun reglas sencillas, o simula fallos con palabras clave. No usa red, no llama a ningun servicio, no guarda ni escribe
// el contenido de las preguntas (solo cuenta las llamadas). No es parte de la funcion: no se despliega.
//
// Palabras clave que simulan fallos (sin digitos: el proxy rechaza las cifras de 3 o mas digitos):
//   FALLAHTTP -> 500    FALLALIMITE -> 429    BASURA -> texto que no es JSON    BLOQUEADA -> respuesta bloqueada    CORTADA -> cortada por longitud
//   LENTO -> responde despues de `demoraLentoMs` (por omision 12 s, mas que el limite de 10 s del proxy)    PROPUESTAMALA -> JSON valido pero propuesta invalida
//
// Uso (desde `servicio-asistente/`):  GEMINI_FALSO_CLAVE=<clave falsa> node herramientas-locales/gemini-falso.ts
//   GEMINI_FALSO_PUERTO (por omision 54399) y GEMINI_FALSO_HOST (por omision 127.0.0.1; si el contenedor de la funcion no lo alcanza, otro a eleccion).

import { createServer } from 'node:http'
import type { IncomingMessage, Server, ServerResponse } from 'node:http'

export interface OpcionesGeminiFalso {
  /** La clave (FALSA) que debe llegar en `x-goog-api-key`. */
  clave: string
  demoraLentoMs?: number
}

export interface GeminiFalso {
  servidor: Server
  puerto: number
  /** Cuantas llamadas a `generateContent` recibio (para comprobar que NO se llamo cuando una cuota esta agotada). */
  llamadas(): number
  cerrar(): Promise<void>
}

const RUTA = /^\/v1beta\/models\/[a-z0-9][a-z0-9.\-]*:generateContent$/
const MARCADOR = /\{IMPORTE_\d{1,2}}/
const MARCADOR_JUNTO_A_TIEMPO = /\{IMPORTE_\d{1,2}}\s+(dias|días|meses|mes|semanas|semana|anos|años|ano|año)(?![a-záéíóúñ])/i

/** La propuesta que haria un modelo razonable. Es una imitacion: solo sirve para probar el cableado. */
export function proponerFalso(pregunta: string): unknown {
  if (MARCADOR_JUNTO_A_TIEMPO.test(pregunta)) return { herramienta: 'fuera_de_lista', parametros: {} }
  const marcador = pregunta.match(MARCADOR)?.[0]
  const meses = pregunta.match(/dentro de (\d{1,2}) meses/i)?.[1] ?? (/este mes/i.test(pregunta) ? '0' : undefined)
  if (marcador && /gast/i.test(pregunta) && meses !== undefined) return { herramienta: 'simular_gasto', parametros: { importe: marcador, meses } }
  if (!marcador && /que mes|qué mes/i.test(pregunta) && meses !== undefined) return { herramienta: 'resolver_fecha', parametros: { meses } }
  return { herramienta: 'fuera_de_lista', parametros: {} }
}

const envolver = (texto: string, extra: object = {}) =>
  JSON.stringify({ candidates: [{ content: { parts: [{ text: texto }] }, finishReason: 'STOP' }], ...extra })

function leerCuerpo(req: IncomingMessage): Promise<string> {
  return new Promise((resolver, rechazar) => {
    let t = ''
    req.on('data', (c) => { t += c; if (t.length > 65_536) { rechazar(new Error('cuerpo grande')); req.destroy() } })
    req.on('end', () => resolver(t))
    req.on('error', rechazar)
  })
}

export async function crearGeminiFalso(o: OpcionesGeminiFalso, puerto = 0, host = '127.0.0.1'): Promise<GeminiFalso> {
  let llamadas = 0
  const temporizadores = new Set<ReturnType<typeof setTimeout>>()
  const json = (res: ServerResponse, estado: number, cuerpo: string) => {
    res.writeHead(estado, { 'Content-Type': 'application/json' })
    res.end(cuerpo)
  }

  const servidor = createServer(async (req, res) => {
    try {
      if (req.method === 'GET' && req.url === '/__estado') return json(res, 200, JSON.stringify({ llamadas }))
      if (req.method !== 'POST' || !RUTA.test(req.url ?? '')) return json(res, 404, '{}')
      if (req.headers['x-goog-api-key'] !== o.clave) return json(res, 403, '{}')
      llamadas++
      const cuerpo = JSON.parse(await leerCuerpo(req))
      const pregunta: string = cuerpo?.contents?.[0]?.parts?.[0]?.text ?? ''
      const responder = (estado: number, texto: string) => json(res, estado, texto)

      if (pregunta.includes('FALLAHTTP')) return responder(500, '{}')
      if (pregunta.includes('FALLALIMITE')) return responder(429, '{}')
      if (pregunta.includes('BASURA')) return responder(200, 'esto no es json')
      if (pregunta.includes('BLOQUEADA')) return responder(200, JSON.stringify({ promptFeedback: { blockReason: 'SAFETY' } }))
      if (pregunta.includes('CORTADA')) {
        return responder(200, JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify(proponerFalso('x')) }] }, finishReason: 'MAX_TOKENS' }] }))
      }
      if (pregunta.includes('PROPUESTAMALA')) return responder(200, envolver(JSON.stringify({ herramienta: 'borrar_todo', parametros: {} })))
      if (pregunta.includes('LENTO')) {
        const t = setTimeout(() => { temporizadores.delete(t); if (!res.destroyed) responder(200, envolver(JSON.stringify(proponerFalso(pregunta)))) }, o.demoraLentoMs ?? 12_000)
        temporizadores.add(t)
        return
      }
      return responder(200, envolver(JSON.stringify(proponerFalso(pregunta))))
    } catch {
      if (!res.headersSent) json(res, 400, '{}')
    }
  })

  await new Promise<void>((ok) => servidor.listen(puerto, host, ok))
  const direccion = servidor.address()
  const puertoReal = typeof direccion === 'object' && direccion ? direccion.port : puerto
  return {
    servidor,
    puerto: puertoReal,
    llamadas: () => llamadas,
    cerrar: () => new Promise<void>((ok) => {
      temporizadores.forEach((t) => clearTimeout(t))
      servidor.closeAllConnections()
      servidor.close(() => ok())
    }),
  }
}

if (import.meta.main) {
  const clave = process.env.GEMINI_FALSO_CLAVE
  if (!clave) {
    console.error('Falta GEMINI_FALSO_CLAVE (una clave FALSA de pruebas; nunca una clave real).')
    process.exit(1)
  }
  const puerto = Number(process.env.GEMINI_FALSO_PUERTO ?? 54399)
  const host = process.env.GEMINI_FALSO_HOST ?? '127.0.0.1'
  const g = await crearGeminiFalso({ clave }, puerto, host)
  console.log(`Gemini falso escuchando en http://${host}:${g.puerto}/v1beta/models`)
}
