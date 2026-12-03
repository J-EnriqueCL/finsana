// Conductor de pruebas de interfaz para la app en el EMULADOR: maneja la WebView por el protocolo de depuración (CDP).
// Solo funciona con el build de depuración (la WebView es depurable únicamente ahí). Requiere Node 22+ (WebSocket integrado).
// No usa datos reales: cada guion parte de `pm clear` (datos de la app vacíos) en un emulador.
import { execFileSync } from 'node:child_process'
import { writeFileSync } from 'node:fs'
import path from 'node:path'

export const PAQUETE = 'com.finsana.app'
const ADB = process.env.ADB ?? path.join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe')
const DISPOSITIVO = process.env.DISPOSITIVO ?? 'emulator-5554'
const PUERTO = Number(process.env.PUERTO_CDP ?? 9222)

export function adb(...args) {
  return execFileSync(ADB, ['-s', DISPOSITIVO, ...args], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 }).trim()
}

export const dormir = (ms) => new Promise((r) => setTimeout(r, ms))

export function reiniciarApp({ limpiarDatos }) {
  adb('shell', 'am', 'force-stop', PAQUETE)
  if (limpiarDatos) adb('shell', 'pm', 'clear', PAQUETE)
  adb('shell', 'am', 'start', '-n', `${PAQUETE}/${PAQUETE}.MainActivity`)
}

/** Funciones que se inyectan en la página. Trabajan sobre el DOM real de React (eventos sintéticos incluidos). */
const AYUDAS = `
(() => {
  if (window.__e2e) return
  const visible = (e) => !!(e && (e.offsetWidth || e.offsetHeight || e.getClientRects().length))
  const norm = (s) => (s ?? '').replace(/\\s+/g, ' ').trim()
  const botones = () => [...document.querySelectorAll('button, a, [role=tab]')].filter(visible)
  const etiquetas = () => [...document.querySelectorAll('label')].filter(visible)
  // Varias pantallas repiten etiquetas (el filtro «Tipo» de la lista y el «Tipo» del formulario): se prefieren los campos de un
  // formulario y, si ahí no está, los demás (por ejemplo el selector «Mes» del encabezado).
  const porEtiqueta = (texto) => {
    const coincide = (x) => norm(x.querySelector('span')?.textContent ?? x.textContent).startsWith(texto)
    const todas = etiquetas()
    const l = todas.filter((x) => x.closest('form')).find(coincide) ?? todas.find(coincide)
    if (!l) throw new Error('No hay un campo con la etiqueta: ' + texto)
    return l.querySelector('input, select, textarea')
  }
  const fijar = (el, valor, proto, evento) => {
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, valor)
    el.dispatchEvent(new Event(evento, { bubbles: true }))
  }
  window.__e2e = {
    texto: () => norm(document.body.innerText),
    existe: (t) => botones().some((b) => norm(b.textContent) === t),
    click: (t, indice = 0) => {
      const c = botones().filter((b) => norm(b.textContent) === t)
      if (!c[indice]) throw new Error('No hay un botón o enlace con el texto: ' + t + ' (índice ' + indice + ')')
      c[indice].click()
    },
    clickContiene: (t, indice = 0) => {
      const c = botones().filter((b) => norm(b.textContent).includes(t))
      if (!c[indice]) throw new Error('No hay un botón o enlace que contenga: ' + t)
      c[indice].click()
    },
    llenar: (etiqueta, valor) => fijar(porEtiqueta(etiqueta), valor, HTMLInputElement.prototype, 'input'),
    elegir: (etiqueta, valor) => {
      const el = porEtiqueta(etiqueta)
      if (![...el.options].some((o) => o.value === valor)) throw new Error('El campo ' + etiqueta + ' no tiene la opción ' + valor)
      fijar(el, valor, HTMLSelectElement.prototype, 'change')
    },
    marcar: (etiqueta, estado) => {
      const el = porEtiqueta(etiqueta)
      if (el.checked !== estado) el.click()
    },
    valor: (etiqueta) => porEtiqueta(etiqueta).value,
    // Acepta de inmediato las confirmaciones (la prueba del diálogo nativo se hace aparte).
    aceptarConfirmaciones: () => { window.confirm = () => true },
    filas: () => [...document.querySelectorAll('li.fila')].map((f) => norm(f.innerText)),
  }
})()
`

/** Nombre anterior de una pantalla -> pasos para llegar a ella con la navegación nueva (Inicio, Movimientos, Mis cuentas, Más). */
const NAVEGACION_ANTERIOR = {
  Patrimonio: ['Mis cuentas'],
  Periodos: ['Más', 'Cerrar mes y saldos'],
  'Análisis': ['Más', 'Análisis de mi situación'],
  Respaldo: ['Más', 'Respaldo'],
}

export class Pagina {
  constructor(ws) {
    this.ws = ws
    this.siguiente = 1
    this.pendientes = new Map()
    // Si la conexión se cierra (la página se recargó o la actividad se recreó), nada debe quedar pendiente para siempre.
    ws.addEventListener('close', () => {
      for (const [, pendiente] of this.pendientes) pendiente.rechazar(new Error('Se cerró la conexión con la página (¿se recargó?)'))
      this.pendientes.clear()
    })
    ws.addEventListener('message', (m) => {
      const msg = JSON.parse(m.data)
      const p = this.pendientes.get(msg.id)
      if (p) {
        this.pendientes.delete(msg.id)
        msg.error ? p.rechazar(new Error(JSON.stringify(msg.error))) : p.resolver(msg.result)
      }
    })
  }

  enviar(metodo, params = {}) {
    const id = this.siguiente++
    return new Promise((resolver, rechazar) => {
      this.pendientes.set(id, { resolver, rechazar })
      this.ws.send(JSON.stringify({ id, method: metodo, params }))
    })
  }

  async evaluar(expresion) {
    const r = await this.enviar('Runtime.evaluate', { expression: expresion, awaitPromise: true, returnByValue: true })
    if (r.exceptionDetails) {
      throw new Error(r.exceptionDetails.exception?.description ?? r.exceptionDetails.text)
    }
    return r.result.value
  }

  /** Llama a una ayuda inyectada: `await p.e2e('click', 'Guardar')`. */
  async e2e(nombre, ...args) {
    // Tras el rediseño, algunas pantallas ya no están en la barra inferior: se llega a ellas con los pasos nuevos.
    const camino = nombre === 'click' ? NAVEGACION_ANTERIOR[args[0]] : undefined
    if (camino) {
      await this.evaluar(AYUDAS)
      const visible = await this.evaluar(`window.__e2e.existe(${JSON.stringify(args[0])})`)
      if (!visible) {
        for (const [i, paso] of camino.entries()) {
          // El primer paso es una pestaña (texto exacto); el segundo, una tarjeta de «Más» (título + descripción).
          await this.evaluar(`window.__e2e.${i === 0 ? 'click' : 'clickContiene'}(${JSON.stringify(paso)})`)
          await dormir(400)
        }
        return
      }
    }
    await this.evaluar(AYUDAS)
    return this.evaluar(`window.__e2e.${nombre}(...${JSON.stringify(args)})`)
  }

  /**
   * Como `click`, pero NO espera a que el manejador termine: sirve cuando el clic abre un diálogo NATIVO (`window.confirm`), que
   * bloquea el hilo de JavaScript hasta que se cierra; si se esperara, el guion no podría tocar el diálogo.
   */
  async clickSinEsperar(texto, indice = 0) {
    await this.evaluar(AYUDAS)
    await this.evaluar(`setTimeout(() => window.__e2e.click(${JSON.stringify(texto)}, ${indice}), 0); 1`)
  }

  /** Espera a que exista un campo de formulario con esa etiqueta (el texto de un botón no prueba que el formulario ya se pintó). */
  async esperarCampo(etiqueta, ms = 15000) {
    const limite = Date.now() + ms
    while (Date.now() < limite) {
      try {
        await this.e2e('valor', etiqueta)
        return
      } catch { /* aún no existe */ }
      await dormir(150)
    }
    throw new Error('No apareció el campo: ' + etiqueta)
  }

  async esperarTexto(texto, ms = 15000) {
    const limite = Date.now() + ms
    let ultimo = ''
    while (Date.now() < limite) {
      try {
        ultimo = await this.e2e('texto')
        if (ultimo.includes(texto)) return ultimo
      } catch { /* la página puede estar recargando */ }
      await dormir(150)
    }
    throw new Error(`No apareció el texto «${texto}» en ${ms} ms. Texto actual: ${ultimo.slice(0, 400)}`)
  }

  async esperarSinTexto(texto, ms = 15000) {
    const limite = Date.now() + ms
    while (Date.now() < limite) {
      const t = await this.e2e('texto')
      if (!t.includes(texto)) return t
      await dormir(150)
    }
    throw new Error(`Siguió apareciendo el texto «${texto}» tras ${ms} ms`)
  }

  async captura(archivo) {
    const r = await this.enviar('Page.captureScreenshot', { format: 'png' })
    writeFileSync(archivo, Buffer.from(r.data, 'base64'))
  }

  cerrar() {
    this.ws.close()
  }
}

/** Se conecta a la página de la app (reintenta mientras arranca). */
export async function conectar(ms = 30000) {
  const limite = Date.now() + ms
  let ultimo = 'sin intentos'
  while (Date.now() < limite) {
    try {
      const pid = adb('shell', 'pidof', PAQUETE)
      if (pid) {
        adb('forward', `tcp:${PUERTO}`, `localabstract:webview_devtools_remote_${pid.split(/\s+/)[0]}`)
        const paginas = await (await fetch(`http://127.0.0.1:${PUERTO}/json`)).json()
        const pagina = paginas.find((p) => p.type === 'page' && p.url.startsWith('https://appassets.androidplatform.net'))
        if (pagina) {
          const ws = new WebSocket(pagina.webSocketDebuggerUrl)
          await new Promise((res, rej) => {
            ws.addEventListener('open', res, { once: true })
            ws.addEventListener('error', () => rej(new Error('No se pudo abrir el WebSocket de CDP')), { once: true })
          })
          const p = new Pagina(ws)
          await p.enviar('Runtime.enable')
          return p
        }
        ultimo = 'no hay una página de la app todavía'
      } else {
        ultimo = 'la app no está en ejecución'
      }
    } catch (e) {
      ultimo = String(e.message ?? e)
    }
    await dormir(500)
  }
  throw new Error(`No se pudo conectar a la WebView: ${ultimo}`)
}

/** Registro de un guion: imprime cada paso y devuelve un resumen. */
export class Guion {
  constructor(titulo) {
    this.titulo = titulo
    this.pasos = []
  }

  async paso(nombre, f) {
    const t0 = Date.now()
    try {
      await f()
      this.pasos.push({ nombre, ok: true, ms: Date.now() - t0 })
      console.log(`OK    ${nombre} (${Date.now() - t0} ms)`)
    } catch (e) {
      this.pasos.push({ nombre, ok: false, ms: Date.now() - t0, error: String(e.message ?? e) })
      console.log(`FALLO ${nombre}\n      ${String(e.message ?? e)}`)
      throw e
    }
  }

  resumen() {
    const fallos = this.pasos.filter((p) => !p.ok).length
    console.log(`\n${this.titulo}: ${fallos === 0 ? 'TODOS LOS PASOS APROBADOS' : 'HAY FALLOS'} (${this.pasos.length - fallos} de ${this.pasos.length})`)
    return fallos === 0
  }
}

export function afirmar(cond, mensaje) {
  if (!cond) throw new Error(mensaje)
}

/** Centro (x, y) del primer elemento NATIVO (fuera de la WebView: diálogos, selector de archivos) cuyo texto es exactamente `texto`. */
export function centroNativo(texto) {
  let xml
  try {
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui-finsana.xml')
    xml = adb('shell', 'cat', '/sdcard/ui-finsana.xml')
    adb('shell', 'rm', '/sdcard/ui-finsana.xml')
  } catch {
    return null // uiautomator falla a veces mientras la pantalla anima: quien llama reintenta
  }
  const m = [...xml.matchAll(/<node[^>]*text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/g)].find((x) => x[1] === texto)
  if (!m) return null
  return [Math.round((Number(m[2]) + Number(m[4])) / 2), Math.round((Number(m[3]) + Number(m[5])) / 2)]
}

/** Espera a que aparezca un elemento nativo con ese texto y lo toca. */
export async function pulsarNativo(texto, intentos = 40) {
  let c = null
  for (let i = 0; i < intentos && !c; i++) {
    c = centroNativo(texto)
    if (!c) await dormir(300)
  }
  if (!c) throw new Error(`No apareció el elemento nativo «${texto}»`)
  adb('shell', 'input', 'tap', String(c[0]), String(c[1]))
}
