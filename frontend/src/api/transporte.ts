/**
 * Transporte NATIVO (app Android). En la app, la interfaz corre dentro de una WebView que inyecta `window.finsanaNativo`
 * (`WebViewCompat.addWebMessageListener`, solo para el origen local de la app). Cada petición de `api()` viaja por ese canal como
 * un mensaje de texto y la respuesta vuelve por el mismo canal; no hay servidor ni red.
 *
 * Protocolo (lo valida el lado nativo antes de tocar datos):
 *   JS → nativo: {"id": "n1", "metodo": "POST", "url": "/api/v1/...?...", "cuerpo": null | "<texto JSON>"}
 *   nativo → JS: {"id": "n1", "estado": 200, "cuerpo": null | "<texto JSON>"}
 *
 * Garantías de este módulo:
 * - toda petición termina: con la respuesta nativa, con un rechazo por abortar (el temporizador de `http.ts` aborta) o con un
 *   rechazo si el canal falla; una respuesta que llega tarde (ya abortada) se ignora y no deja nada pendiente;
 * - la respuesta se entrega como un `Response` estándar, así `http.ts` no distingue el transporte;
 * - fuera de la app (navegador, pruebas) `puenteNativo()` es `null` y todo sigue yendo por `fetch`.
 */

interface PuenteNativo {
  postMessage(mensaje: string): void
  onmessage: ((evento: { data: unknown }) => void) | null
}

declare global {
  interface Window {
    finsanaNativo?: PuenteNativo
  }
}

export type { PuenteNativo }

/** El puente inyectado por la app Android, o `null` si no estamos dentro de ella. */
export function puenteNativo(): PuenteNativo | null {
  return typeof window !== 'undefined' && window.finsanaNativo ? window.finsanaNativo : null
}

export const esNativo = () => puenteNativo() !== null

interface Pendiente {
  resolver: (r: Response) => void
}

const pendientes = new Map<string, Pendiente>()
let contador = 0
let escuchando: PuenteNativo | null = null

function recibir(datos: unknown) {
  if (typeof datos !== 'string') return
  let sobre: { id?: unknown; estado?: unknown; cuerpo?: unknown }
  try {
    sobre = JSON.parse(datos)
  } catch {
    return
  }
  if (typeof sobre.id !== 'string') return
  const pendiente = pendientes.get(sobre.id)
  if (!pendiente) return // ya abortada o desconocida
  pendientes.delete(sobre.id)
  const estado = typeof sobre.estado === 'number' ? sobre.estado : 500
  const cuerpo = typeof sobre.cuerpo === 'string' ? sobre.cuerpo : null
  const sinCuerpo = cuerpo === null || estado === 204 || estado === 205 || estado === 304
  pendiente.resolver(
    new Response(sinCuerpo ? null : cuerpo, { status: estado >= 200 && estado <= 599 ? estado : 500, headers: { 'Content-Type': 'application/json' } }),
  )
}

/** Envía una petición por el puente y devuelve la respuesta como `Response`. Rechaza con `AbortError` si `senal` se aborta. */
export function solicitarNativo(
  puente: PuenteNativo,
  metodo: string,
  url: string,
  cuerpo: string | undefined,
  senal?: AbortSignal,
): Promise<Response> {
  if (escuchando !== puente) {
    puente.onmessage = (evento) => recibir(evento.data)
    escuchando = puente
  }
  return new Promise<Response>((resolver, rechazar) => {
    if (senal?.aborted) {
      rechazar(new DOMException('Solicitud abortada', 'AbortError'))
      return
    }
    const id = `n${++contador}`
    pendientes.set(id, { resolver })
    senal?.addEventListener(
      'abort',
      () => {
        if (pendientes.delete(id)) rechazar(new DOMException('Solicitud abortada', 'AbortError'))
      },
      { once: true },
    )
    try {
      puente.postMessage(JSON.stringify({ id, metodo, url, cuerpo: cuerpo ?? null }))
    } catch (e) {
      pendientes.delete(id)
      rechazar(e)
    }
  })
}

/** Solo para pruebas: olvida el estado del módulo. */
export function reiniciarTransporteNativo() {
  pendientes.clear()
  escuchando = null
  contador = 0
}
