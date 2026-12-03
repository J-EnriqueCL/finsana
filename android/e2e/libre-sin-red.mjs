// Lo que NUNCA depende del derecho, de la red ni de Google (alcance B, S10): con el gemelo de depuración de la variante comercial, SIN derecho, en MODO AVIÓN, con el servicio de
// derechos caído y Google Play apagado, se puede ver y registrar lo creado, consultar y exportar (JSON legible y respaldo) sin una sola llamada de red; lo único cerrado es crear análisis
// nuevos. Uso: node e2e/libre-sin-red.mjs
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

const g = new Guion('Exportar y acceder a lo creado sin derecho, sin red y sin Google (S10; gemelo de depuración, modo avión, emulador)')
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



const DESCARGAS = '/sdcard/Download'
const tmp = mkdtempSync(path.join(os.tmpdir(), 'finsana-e2e-libre-'))
const limpiarDescargas = () => adb('shell', `rm -f ${DESCARGAS}/finsana-exportacion-* ${DESCARGAS}/finsana-respaldo-*`)
const listarDescargas = () => adb('shell', 'ls', DESCARGAS).split(/\r?\n/).map((x) => x.trim()).filter(Boolean)
function traer(prefijo) {
  const nombre = listarDescargas().filter((n) => n.startsWith(prefijo)).sort().pop()
  afirmar(nombre, `no se encontró un archivo «${prefijo}…» en Descargas; hay: ${listarDescargas().join(', ')}`)
  const local = path.join(tmp, nombre)
  adb('pull', `${DESCARGAS}/${nombre}`, local)
  return { nombre, bytes: readFileSync(local) }
}
async function leerArchivo(modo, extras, archivo) {
  adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', modo, ...extras)
  await dormir(1300)
  const t = adb('shell', 'run-as', PAQ, 'cat', archivo)
  adb('shell', 'am', 'start', '-n', LANZADOR)
  await dormir(500)
  return t
}
const llamadasDeRed = async () => (await leerArchivo('registro-transporte', [], 'files/registro-transporte.txt')).split(/\r?\n/).filter(Boolean).length
async function irARespaldo() {
  await irA('Más')
  await p.esperarTexto('Herramientas que usas de vez en cuando')
  await p.e2e('click', 'Respaldo')
  await p.esperarTexto('Respaldo y restauración')
}
const modoAvion = (on) => adb('shell', 'cmd', 'connectivity', 'airplane-mode', on ? 'enable' : 'disable')

try {
  await g.paso('Ana, sin derecho, crea datos (con el servicio todavía disponible)', async () => {
    limpiarDescargas()
    adb('shell', 'am', 'force-stop', PAQ)
    adb('shell', 'pm', 'clear', PAQ)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(2500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await entrar('ana@ejemplo.test', 'clave-ficticia-A')
    const r = await pedir('POST', '/api/v1/activos', JSON.stringify({ nombre: 'Caja sin derecho', tipo: 'LIQUIDO', valor: '500.00' }))
    afirmar(r.estado === 201, 'no se pudo crear el activo: ' + JSON.stringify(r))
    const d = await derecho()
    afirmar(d.vigente === false && d.motivo === 'SIN_DERECHO', 'Ana no debe tener derecho: ' + JSON.stringify(d))
  })

  await g.paso('SIN derecho, SIN red (modo avión) y SIN Google Play ni servicio: ver lo ya creado, editarlo y consultar la exportación funcionan', async () => {
    await configurar(['--es', 'servicio', 'caido', '--es', 'play', 'off'])
    modoAvion(true)
    await dormir(2500)
    const r = await pedir('GET', '/api/v1/activos')
    afirmar(r.estado === 200 && JSON.stringify(r.cuerpo).includes('Caja sin derecho'), 'lo ya creado debe poder leerse: ' + JSON.stringify(r).slice(0, 200))
    const alta = await pedir('POST', '/api/v1/activos', JSON.stringify({ nombre: 'Otra caja', tipo: 'LIQUIDO', valor: '10.00' }))
    afirmar(alta.estado === 201, 'registrar debe seguir libre: ' + alta.estado)
    const e = await pedir('GET', '/api/v1/exportacion/estado')
    afirmar(e.estado === 200, 'la exportación debe estar disponible: ' + e.estado)
    const a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado === 403 && a.cuerpo.codigo === 'DERECHO_REQUERIDO', 'lo único que se cierra es crear análisis nuevos: ' + a.estado)
  })

  await g.paso('exportar el JSON legible y el respaldo sin derecho, sin red y sin Google: se guardan, se verifican y NO hay una sola llamada de red nueva', async () => {
    const antes = await llamadasDeRed()
    await irARespaldo()
    await p.esperarTexto('Exportación legible')
    await p.e2e('click', 'Exportar archivo legible')
    await pulsarNativo('SAVE')
    await p.esperarTexto('Exportación guardada y verificada', 20000)
    const legible = traer('finsana-exportacion-')
    const m = JSON.parse(legible.bytes.toString('utf8'))
    afirmar(m.formato === 'finsana-exportacion' && m.activos.some((x) => x.nombre === 'Caja sin derecho') && m.activos.some((x) => x.nombre === 'Otra caja'), 'el JSON legible debe traer todo')
    await p.e2e('click', 'Exportar respaldo')
    await pulsarNativo('SAVE')
    await p.esperarTexto('Respaldo guardado y verificado', 20000)
    const resp = traer('finsana-respaldo-')
    afirmar(resp.bytes.toString('utf8').includes('Caja sin derecho'), 'el respaldo debe traer los datos')
    const despues = await llamadasDeRed()
    afirmar(despues === antes, `exportar no debe tocar la red: ${antes} -> ${despues} llamadas`)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'registro-compras')
    await dormir(1200)
    const regPlay = adb('shell', 'run-as', PAQ, 'cat', 'files/registro-compras.txt').split(/\r?\n/).filter(Boolean)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(500)
    afirmar(!regPlay.some((x) => x.startsWith('comprar') || x.startsWith('reconocer')), 'exportar no debe tocar Google Play: ' + regPlay.join(','))
    // Criterio 14 / punto 11: el token de renovación NO está en la exportación, ni en el respaldo, ni en la base financiera (y sí hay sesión guardada: la prueba es significativa)
    const marcas = (b) => ['refresco-', 'tok-simulado', 'refresh_token', 'access_token'].filter((m) => b.includes(m))
    afirmar(marcas(legible.bytes.toString('latin1')).length === 0, 'la exportación legible no debe traer tokens: ' + marcas(legible.bytes.toString('latin1')))
    afirmar(marcas(resp.bytes.toString('latin1')).length === 0, 'el respaldo no debe traer tokens: ' + marcas(resp.bytes.toString('latin1')))
    const guardada = adb('shell', 'run-as', PAQ, 'ls', 'files/sesion').split(/\r?\n/).map((x) => x.trim()).filter(Boolean)
    afirmar(guardada.length > 0, 'debe haber una sesión guardada para que la comprobación del token tenga sentido')
    const bases = adb('shell', 'run-as', PAQ, 'ls', 'databases').split(/\r?\n/).map((x) => x.trim()).filter((x) => x.startsWith('finsana'))
    afirmar(bases.length > 0, 'debe existir la base financiera de la cuenta')
    for (const b of bases) {
      const n = adb('shell', 'run-as', PAQ, 'sh', '-c', `"grep -c -a -e refresco- -e tok-simulado -e refresh_token databases/${b}; true"`).trim()
      afirmar(n === '0', `la base financiera ${b} no debe contener el token de renovación (coincidencias: ${n})`)
    }
  })

  await g.paso('al volver la red nada se rompe: lo creado sigue ahí, y crear análisis sigue cerrado hasta tener derecho (nunca se borró ni se bloqueó nada más)', async () => {
    modoAvion(false)
    await dormir(2500)
    await configurar(['--es', 'servicio', 'ok', '--es', 'play', 'on'])
    const r = await pedir('GET', '/api/v1/activos')
    afirmar(r.estado === 200 && JSON.stringify(r.cuerpo).includes('Otra caja'), 'los datos siguen ahí')
    afirmar((await derecho()).vigente === false, 'sin compra sigue sin derecho')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { modoAvion(false) } catch { /* ya activo */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
