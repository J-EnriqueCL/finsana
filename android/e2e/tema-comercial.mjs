// Alcance C: la apariencia (sistema, claro, oscuro) PERSISTE al cerrar y reabrir la app en el gemelo de depuración de la variante comercial (sesión persistente, Supabase SIMULADO,
// emulador). Se guarda por el canal mínimo de la app (una palabra en SharedPreferences); el almacenamiento del navegador sigue apagado. Cuentas y datos ficticios.
// Uso: node e2e/tema-comercial.mjs
import { createHash } from 'node:crypto'
import { mkdtempSync, readFileSync } from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { Guion, Pagina, adb, afirmar, dormir, pulsarNativo } from './cdp.mjs'

const PAQ = 'com.finsana.app.comercial.depuracion'
const AUTO = `${PAQ}/com.finsana.app.derechos.autopruebas.AutopruebasDerechosActivity`
const LANZADOR = `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`
const PUERTO = Number(process.env.PUERTO_CDP_COMERCIAL ?? 9224)
const UID_B = 'cccccccc-0000-4000-8000-0000000000b2'
const UID_A = 'cccccccc-0000-4000-8000-0000000000a1'
const sha = (t) => createHash('sha256').update(t).digest('hex')

function dump() {
  for (let i = 0; i < 8; i++) {
    try {
      adb('shell', 'uiautomator', 'dump', '/sdcard/ui-ses.xml')
      const xml = adb('shell', 'cat', '/sdcard/ui-ses.xml')
      adb('shell', 'rm', '/sdcard/ui-ses.xml')
      if (xml.includes('<hierarchy')) return xml
    } catch { /* reintento */ }
  }
  throw new Error('no se pudo leer la interfaz (uiautomator)')
}
const nodos = (xml) => [...xml.matchAll(/<node ([^>]*?)\/?>/g)].map((m) => {
  const a = Object.fromEntries([...m[1].matchAll(/([\w-]+)="([^"]*)"/g)].map((x) => [x[1], x[2]]))
  const b = (a.bounds ?? '').match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/)
  return { ...a, cx: b ? (+b[1] + +b[3]) / 2 : 0, cy: b ? (+b[2] + +b[4]) / 2 : 0 }
})
const textos = (xml) => nodos(xml).map((n) => n.text).filter(Boolean).join(' | ')
const tocarNodo = (n) => adb('shell', 'input', 'tap', String(Math.round(n.cx)), String(Math.round(n.cy)))
async function esperarNativo(pred, que, ms = 25000) {
  const limite = Date.now() + ms
  let ultimo = ''
  while (Date.now() < limite) {
    try { const xml = dump(); ultimo = textos(xml); if (pred(xml, ultimo)) return { xml, texto: ultimo } } catch { /* reintento */ }
    await dormir(400)
  }
  throw new Error(`No apareció: ${que}. Texto nativo actual: ${ultimo.slice(0, 700)}`)
}
async function iniciarSesionUnaVez(correo, clave) {
  const { xml } = await esperarNativo((x, t) => t.split(' | ').includes('Acceso') && nodos(x).some((n) => n.class === 'android.widget.EditText' && n.enabled === 'true'), 'la pantalla de acceso', 30000)
  const campos = nodos(xml).filter((n) => n.class === 'android.widget.EditText')
  const escribir = (campo, valor) => { tocarNodo(campo); adb('shell', 'input', 'keyevent', '123'); adb('shell', 'input', 'keyevent', ...Array(60).fill('67')); adb('shell', 'input', 'text', valor) }
  escribir(campos[0], correo)
  escribir(campos[1], clave)
  let teclado = false
  try { teclado = adb('shell', 'dumpsys', 'input_method').includes('mInputShown=true') } catch { /* cerrado */ }
  if (teclado) adb('shell', 'input', 'keyevent', '4')
  await dormir(700)
  const boton = nodos(dump()).find((n) => n.text === 'Iniciar sesión' && n.class === 'android.widget.Button')
  afirmar(boton, 'no se encontró «Iniciar sesión»')
  tocarNodo(boton)
}
/**
 * Inicia sesión por la pantalla nativa. Justo tras instalar o reiniciar el emulador, el teclado a veces aún no está listo y la contraseña llega distinta: si el
 * acceso se rechaza, se reintenta (hasta 3 veces). No oculta un fallo real: tras los 3 intentos el paso falla como siempre.
 */
async function iniciarSesionPorLaPantalla(correo, clave) {
  for (let intento = 1; intento <= 3; intento++) {
    await iniciarSesionUnaVez(correo, clave)
    try {
      await esperarNativo((_x, t) => t.includes('Cerrar sesión') || t.includes('Autenticación rechazada'), 'el resultado del acceso', 20000)
      if (textos(dump()).includes('Cerrar sesión')) return
    } catch { /* se deja que el paso siguiente informe */ return }
    await dormir(1500)
  }
}

async function conectarComercial(ms = 30000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    try {
      const pid = adb('shell', 'pidof', PAQ)
      if (pid) {
        adb('forward', `tcp:${PUERTO}`, `localabstract:webview_devtools_remote_${pid.split(/\s+/)[0]}`)
        const paginas = await (await fetch(`http://127.0.0.1:${PUERTO}/json`)).json()
        const pagina = paginas.find((x) => x.type === 'page' && x.url.startsWith('https://appassets.androidplatform.net'))
        if (pagina) {
          const ws = new WebSocket(pagina.webSocketDebuggerUrl)
          await new Promise((res, rej) => { ws.addEventListener('open', res, { once: true }); ws.addEventListener('error', () => rej(new Error('CDP')), { once: true }) })
          const pg = new Pagina(ws)
          await pg.enviar('Runtime.enable')
          return pg
        }
      }
    } catch { /* reintento */ }
    await dormir(500)
  }
  throw new Error('No se pudo conectar a la WebView del gemelo comercial')
}
async function esperarInicio(pagina, ms = 15000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    let t = ''
    try { t = await pagina.e2e('texto') } catch { /* cargando */ }
    if (t.includes('Registrar movimiento')) return
    if (t.includes('Vamos a ajustar FinSana a tu manera')) { await pagina.e2e('click', 'Configurar después'); await pagina.esperarTexto('Registrar movimiento', ms); return }
    await dormir(150)
  }
  await pagina.esperarTexto('Registrar movimiento', 1000)
}


/** Una petición por el puente nativo REAL (el mismo canal que usa la interfaz). Devuelve {estado, cuerpo}. */
const pedir = async (metodo, url, cuerpo = null) => {
  const r = await p.evaluar(`new Promise((resolver) => {
    const puente = window.finsanaNativo
    const id = 'e2e' + Math.random().toString(36).slice(2, 10)
    const previo = puente.onmessage
    const cortar = setTimeout(() => { puente.onmessage = previo; resolver({ estado: 'timeout' }) }, 15000)
    puente.onmessage = (e) => {
      try {
        const s = JSON.parse(e.data)
        if (s.id === id) { clearTimeout(cortar); puente.onmessage = previo; resolver({ estado: s.estado, cuerpo: s.cuerpo }); return }
      } catch { /* no es nuestra */ }
      if (previo) previo(e)
    }
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify(url)}, cuerpo: ${JSON.stringify(cuerpo)} }))
  })`)
  // El puente entrega el cuerpo como TEXTO JSON.
  let c = r.cuerpo
  if (typeof c === 'string' && c !== '') { try { c = JSON.parse(c) } catch { /* se deja el texto */ } }
  return { estado: r.estado, cuerpo: c }
}

const g = new Guion('Apariencia persistente (gemelo comercial, interfaz real, emulador)')
let p
const cerrarPagina = () => { try { p?.cerrar() } catch { /* ya cerrada */ } p = undefined }
const huellaA = sha(UID_A)

/** Cambia, sin reiniciar nada, cómo responden el Google Play simulado y el servicio simulado. */
async function configurar(extras) {
  adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'configurar', ...extras)
  await dormir(1200)
  adb('shell', 'am', 'start', '-n', LANZADOR) // vuelve al primer plano
  await dormir(600)
}
async function registroCompras() {
  adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'registro-compras')
  await dormir(1200)
  const t = adb('shell', 'run-as', PAQ, 'cat', 'files/registro-compras.txt')
  adb('shell', 'am', 'start', '-n', LANZADOR)
  await dormir(500)
  return t.split(/\r?\n/).filter(Boolean)
}
const derecho = async () => (await pedir('GET', '/api/v1/derecho')).cuerpo
async function irA(pestana) {
  for (let i = 0; i < 60; i++) { try { if (await p.e2e('existe', pestana)) break } catch { /* recargando */ } await dormir(250) }
  await p.e2e('click', pestana)
}
async function irAMiAcceso() {
  await irA('Más')
  await p.esperarTexto('Herramientas que usas de vez en cuando')
  await p.evaluar('window.__e2e.clickContiene(' + JSON.stringify('Mi acceso') + ')') // la entrada lleva también una descripción
  await p.esperarTexto('Compra inicial')
}
async function abrirInicio() {
  await irA('Inicio')
  await p.esperarTexto('Registrar movimiento')
}
async function entrar(correo, clave) {
  await iniciarSesionPorLaPantalla(correo, clave)
  await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos', 30000)
  p = await conectarComercial()
  await esperarInicio(p)
}
/** Pulsa un botón de «Mi acceso» y espera a que el mensaje de la compra diga `texto`. */
async function accionYMensaje(boton, texto, ms = 25000) {
  await p.e2e('click', boton)
  await p.esperarTexto(texto, ms)
}



const modoAvion = (on) => adb('shell', 'cmd', 'connectivity', 'airplane-mode', on ? 'enable' : 'disable')

const atributo = () => p.evaluar("document.documentElement.getAttribute('data-tema')")
const inicial = () => p.evaluar('window.finsanaTemaInicial')
const fondo = () => p.evaluar('getComputedStyle(document.body).backgroundColor')
const preferencias = () => adb('shell', 'run-as', PAQ, 'cat', 'shared_prefs/apariencia.xml')
const palabraGuardada = () => (preferencias().match(/<string name="tema">([^<]*)<\/string>/) ?? [])[1]
async function elegir(valor) {
  await p.evaluar(`document.querySelector('input[name=tema][value=${valor}]').click(); 1`)
  await dormir(500)
}
async function irAMas() {
  await irA('Más')
  await p.esperarTexto('Apariencia')
}
/** Cierra el proceso y lo reabre: la sesión persistente entra sola (sin pedir contraseña). */
async function reabrir() {
  cerrarPagina()
  modoAvion(true) // como en sesion-persistente: sin red la sesión guardada se abre sola con el UID ya validado
  await dormir(1500)
  adb('shell', 'am', 'force-stop', PAQ)
  await dormir(800)
  adb('shell', 'am', 'start', '-n', LANZADOR)
  await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos (sesión persistente)', 30000)
  p = await conectarComercial()
  await esperarInicio(p)
}

try {
  await g.paso('primera apertura: sigue al sistema, la app dejó la palabra «sistema» antes de pintar y el almacenamiento del navegador sigue apagado', async () => {
    adb('shell', 'am', 'force-stop', PAQ)
    adb('shell', 'pm', 'clear', PAQ)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(2500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await entrar('ana@ejemplo.test', 'clave-ficticia-A')
    afirmar((await inicial()) === 'sistema', `la palabra inicial debe ser «sistema»: ${await inicial()}`)
    afirmar((await atributo()) === null, 'sin elección no debe forzarse ningún tema')
    const dom = await p.evaluar("(() => { try { localStorage.setItem('x','1'); return true } catch { return false } })()")
    afirmar(dom === false, 'el almacenamiento del navegador debe seguir apagado')
  })

  await g.paso('elegir «Oscuro» lo aplica al instante y guarda UNA palabra, sin correo, identificadores ni tokens', async () => {
    await irAMas()
    await elegir('oscuro')
    afirmar((await atributo()) === 'oscuro' && (await fondo()) === 'rgb(14, 21, 20)', 'debe verse oscura al instante')
    afirmar(!(await p.evaluar("!!document.querySelector('[data-tema-sin-guardar]')")), 'no debe avisar de que no se guarda: sí se guarda')
    afirmar((await palabraGuardada()) === 'oscuro', 'la app debe guardar «oscuro»: ' + preferencias())
    afirmar([...preferencias().matchAll(/<(string|int|long|boolean|float|set)\b/g)].length === 1, 'las preferencias deben tener UNA sola entrada: ' + preferencias())
    afirmar(!/ana@|cccccccc|token|refresco/i.test(preferencias()), 'nada de correo, identificadores ni tokens: ' + preferencias())
  })

  await g.paso('cerrar el proceso y reabrir la app (la sesión vuelve sola): sigue oscura desde el primer momento', async () => {
    await reabrir()
    afirmar((await inicial()) === 'oscuro', `la palabra inicial debe ser «oscuro»: ${await inicial()}`)
    afirmar((await atributo()) === 'oscuro' && (await fondo()) === 'rgb(14, 21, 20)', 'debe abrir oscura')
    await irAMas()
    afirmar(await p.evaluar("document.querySelector('input[name=tema][value=oscuro]').checked"), 'la opción «Oscuro» debe verse elegida')
  })

  await g.paso('«Claro» persiste y «Igual que el teléfono» vuelve a seguir al sistema, también sin red', async () => {
    await elegir('claro')
    afirmar((await palabraGuardada()) === 'claro', 'debe guardar «claro»')
    modoAvion(true)
    await dormir(2500)
    await reabrir()
    afirmar((await atributo()) === 'claro' && (await fondo()) === 'rgb(245, 247, 246)', 'debe abrir clara, aun sin red')
    await irAMas()
    await elegir('sistema')
    afirmar((await palabraGuardada()) === 'sistema', 'debe guardar «sistema»')
    await reabrir()
    afirmar((await atributo()) === null && (await inicial()) === 'sistema', 'debe abrir siguiendo al sistema')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { modoAvion(false) } catch { /* ya activo */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
