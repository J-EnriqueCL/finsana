// Reembolsos, revocaciones y contracargos en el EMULADOR, con el gemelo de depuración de la variante comercial (Google Play y servicio de derechos SIMULADOS dentro de la
// app de depuración; nunca en el APK que se publica). Cuentas ficticias. El contracargo NO se provoca aquí con Google real: el servicio simulado dice «en revisión» tal
// como lo diría el servicio real tras el aviso de Google; con Google real se prueba en el canal interno con el instrumento de prueba «approves then charges back».
// Comprueba que: un contracargo pendiente no concede derecho; un reembolso confirmado termina el derecho; la revisión solo se levanta cuando el servicio lo confirma al abrir
// la app; la gracia de 7 días sigue cubriendo una caída pasajera; y que en TODOS los estados lo ya creado se puede ver, editar y exportar, y lo único cerrado es crear
// análisis nuevos. Uso: node e2e/revocacion-comercial.mjs [carpeta-de-capturas]
import { createHash } from 'node:crypto'
import { Guion, Pagina, adb, afirmar, dormir, pulsarNativo } from './cdp.mjs'

const PAQ = 'com.finsana.app.comercial.depuracion'
const AUTO = `${PAQ}/com.finsana.app.derechos.autopruebas.AutopruebasDerechosActivity`
const LANZADOR = `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`
const PUERTO = Number(process.env.PUERTO_CDP_COMERCIAL ?? 9224)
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

const g = new Guion('Reembolsos, revocaciones y contracargos (gemelo de depuración, Google Play y servicio simulados, emulador)')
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


const SALIDA = process.argv[2] ?? '.'
/** Con un estado de la compra, comprueba que lo ya creado se ve, se edita y se exporta, y que crear un análisis nuevo es 403. */
async function soloSeCierraElAnalisis(etiqueta) {
  const antes = await pedir('GET', '/api/v1/activos')
  afirmar(antes.estado === 200, etiqueta + ': ver lo creado debe seguir libre')
  const alta = await pedir('POST', '/api/v1/activos', JSON.stringify({ nombre: 'Caja ' + etiqueta, tipo: 'LIQUIDO', valor: '10.00' }))
  afirmar(alta.estado === 201 || alta.estado === 200, etiqueta + ': editar debe seguir libre: ' + JSON.stringify(alta))
  const despues = await pedir('GET', '/api/v1/activos')
  afirmar(despues.estado === 200 && JSON.stringify(despues.cuerpo).includes('Caja ' + etiqueta), etiqueta + ': lo nuevo debe verse')
  afirmar((await pedir('GET', '/api/v1/exportacion/estado')).estado === 200, etiqueta + ': exportar debe seguir libre')
  const a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
  afirmar(a.estado === 403 && a.cuerpo.codigo === 'DERECHO_REQUERIDO', etiqueta + ': crear un análisis nuevo debe ser 403: ' + JSON.stringify(a))
}
/**
 * Vuelve a abrir la pantalla como lo hace la persona al regresar a la app: se RECREA la actividad (un cambio de la escala de letra del sistema la recrea) sin matar
 * el proceso, así el servicio y el Google Play simulados conservan su estado y la sesión sigue. Al crearse la pantalla, la app confirma el derecho si toca.
 */
async function reabrir() {
  cerrarPagina()
  adb('shell', 'settings', 'put', 'system', 'font_scale', '1.15')
  await dormir(2500)
  adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0')
  await dormir(2500)
  p = await conectarComercial()
  await esperarInicio(p)
}

try {
  await g.paso('Ana compra y tiene acceso: todo normal (punto de partida)', async () => {
    adb('shell', 'am', 'force-stop', PAQ)
    adb('shell', 'pm', 'clear', PAQ)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(2500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await entrar('ana@ejemplo.test', 'clave-ficticia-A')
    await configurar(['--es', 'compras', 'EXITOSA', '--es', 'servicio', 'ok', '--es', 'compra', 'normal'])
    await irAMiAcceso()
    await accionYMensaje('Comprar', 'tu compra quedó confirmada')
    const d = await derecho()
    afirmar(d.vigente === true && d.motivo === 'VIGENTE', 'debe haber acceso: ' + JSON.stringify(d))
    const a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado !== 403 && a.cuerpo?.codigo !== 'DERECHO_REQUERIDO', 'con acceso la puerta se abre: ' + JSON.stringify(a))
  })

  await g.paso('contracargo pendiente: al restaurar, la cuenta queda EN REVISIÓN, sin acceso para análisis nuevos y con el texto honesto; lo ya creado sigue libre', async () => {
    await configurar(['--es', 'compra', 'en-revision'])
    await irAMiAcceso()
    await p.e2e('click', 'Restaurar mis compras')
    const t = await p.esperarTexto('Tu compra está en revisión', 25000)
    afirmar(t.includes('no puedes crear análisis nuevos') && t.includes('siguen disponibles') && t.includes('exportarlos'), 'el texto debe aclarar qué sigue disponible')
    afirmar(!/perder|borrar|eliminar|bloquead/i.test(t.slice(t.indexOf('Tu compra está en revisión'), t.indexOf('Tu compra está en revisión') + 300)), 'no debe amenazar los datos')
    const d = await derecho()
    afirmar(d.vigente === false && d.motivo === 'EN_REVISION', 'el derecho debe estar en revisión: ' + JSON.stringify(d))
    await soloSeCierraElAnalisis('en revisión')
    await p.captura(SALIDA + '/revocacion-en-revision.png')
  })

  await g.paso('al volver a abrir la app sigue en revisión (sin gracia) y, cuando el servicio confirma que la compra sigue válida, el acceso vuelve solo', async () => {
    await reabrir()
    afirmar((await derecho()).motivo === 'EN_REVISION', 'tras reabrir sigue en revisión mientras el servicio no confirme otra cosa')
    await configurar(['--es', 'compra', 'normal']) // Google confirma que la compra sigue válida
    await reabrir() // al abrir, una cuenta en revisión se vuelve a preguntar al servicio
    for (let i = 0; i < 40 && (await derecho()).motivo === 'EN_REVISION'; i++) await dormir(500)
    const d = await derecho()
    afirmar(d.vigente === true && d.motivo === 'VIGENTE', 'al confirmarlo el servicio, la revisión termina y hay acceso: ' + JSON.stringify(d))
  })

  await g.paso('reembolso confirmado por Google: al restaurar termina el derecho, con el texto de reembolso; lo ya creado y exportar siguen libres', async () => {
    await configurar(['--es', 'compra', 'reembolsado'])
    await irAMiAcceso()
    await p.e2e('click', 'Restaurar mis compras')
    const t = await p.esperarTexto('Tu compra fue reembolsada', 25000)
    afirmar(t.includes('Tus datos y tus análisis guardados siguen disponibles'), 'debe aclarar que los datos siguen')
    const d = await derecho()
    afirmar(d.vigente === false && d.motivo === 'REEMBOLSADO', 'debe estar reembolsado: ' + JSON.stringify(d))
    await soloSeCierraElAnalisis('reembolsado')
    await reabrir()
    afirmar((await derecho()).motivo === 'REEMBOLSADO', 'tras reabrir sigue sin derecho')
    await soloSeCierraElAnalisis('reembolsado, tras reabrir')
  })

  await g.paso('sin servicio ni red la gracia sigue: un acceso confirmado no se pierde por una caída pasajera', async () => {
    await configurar(['--es', 'compra', 'normal', '--es', 'servicio', 'ok'])
    await irAMiAcceso()
    await p.e2e('click', 'Restaurar mis compras')
    await p.esperarTexto('Tienes acceso para crear análisis nuevos', 25000)
    await configurar(['--es', 'servicio', 'caido'])
    await reabrir()
    const d = await derecho()
    afirmar(d.vigente === true, 'con el servicio caído, el acceso confirmado hace poco sigue (gracia de 7 días): ' + JSON.stringify(d))
    await configurar(['--es', 'servicio', 'ok'])
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0') } catch { /* sin emulador */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
