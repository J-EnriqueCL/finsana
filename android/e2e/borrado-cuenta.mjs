// Borrado de la cuenta (criterio 20) en el EMULADOR, con el gemelo de depuración de la variante comercial (servicio de derechos simulado). Cuentas ficticias. Cubre: la
// sección en «Mi acceso» (la suscripción de Play se cancela aparte, confirmación explícita, datos locales por omisión conservados), que un servicio caído o que falla no cambia
// nada, el borrado conservando los datos (la sesión y el token se van, la base se queda) y el borrado eligiendo borrar los datos (solo los de ESA cuenta). Uso: node e2e/borrado-cuenta.mjs
import { createHash } from 'node:crypto'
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

const g = new Guion('Borrado de cuenta de la variante comercial (criterio 20; gemelo de depuración, servicio simulado, emulador)')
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


const clic = (selector) => p.evaluar(`document.querySelector(${JSON.stringify(selector)}).click()`)
async function leerArchivo(modo, extras, archivo) {
  adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', modo, ...extras)
  await dormir(1300)
  const t = adb('shell', 'run-as', PAQ, 'cat', archivo)
  adb('shell', 'am', 'start', '-n', LANZADOR)
  await dormir(500)
  return t
}
/** Qué queda de una cuenta: solo existencias (nunca contenido ni UID). */
async function estadoBorrado(uid) {
  const t = await leerArchivo('estado-borrado', ['--es', 'uid', uid], 'files/estado-borrado.txt')
  return Object.fromEntries(t.split(/\r?\n/).filter(Boolean).map((l) => l.split('=')).map(([k, v]) => [k, v === 'true' ? true : v === 'false' ? false : Number(v)]))
}
const registroServicio = async () => (await leerArchivo('registro-transporte', [], 'files/registro-transporte.txt')).split(/\r?\n/).filter(Boolean)
const llamadasDeBorrado = async () => (await registroServicio()).filter((l) => l.includes('functions/v1/borrar-cuenta')).length
async function abrirBorrar() {
  await irAMiAcceso()
  await p.esperarTexto('Borrar mi cuenta')
}
async function crearActivo(nombre) {
  const r = await pedir('POST', '/api/v1/activos', JSON.stringify({ nombre, tipo: 'LIQUIDO', valor: '500.00' }))
  afirmar(r.estado === 201, 'no se pudo crear el activo: ' + JSON.stringify(r))
}
async function cerrarSesionYEntrar(correo, clave) {
  cerrarPagina()
  await pulsarNativo('Cerrar sesión')
  await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'volver al acceso', 30000)
  await entrar(correo, clave)
}

try {
  await g.paso('Ana inicia sesión con datos creados y un derecho; la sesión queda guardada', async () => {
    adb('shell', 'am', 'force-stop', PAQ)
    adb('shell', 'pm', 'clear', PAQ)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(2500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await entrar('ana@ejemplo.test', 'clave-ficticia-A')
    await crearActivo('Caja de Ana')
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'conceder-derecho', '--es', 'uid', UID_A)
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(500)
    const e = await estadoBorrado(UID_A)
    afirmar(e.sesionGuardada === true && e.archivosDeBase > 0 && e.archivosDeLaCuenta > 0 && e.borradasEnElServicio === 0, 'estado inicial inesperado: ' + JSON.stringify(e))
  })

  await g.paso('«Mi acceso» ofrece borrar la cuenta, avisa de que la suscripción de Play se cancela aparte y pide confirmación; «Cancelar» no llama a nadie', async () => {
    await abrirBorrar()
    const t = await p.e2e('texto')
    afirmar(t.includes('No cancela tu renovación de Google Play') && t.includes('se cancela aparte'), 'debe avisar de que la suscripción de Google Play se cancela aparte')
    afirmar(!t.includes('Sí, borrar mi cuenta'), 'sin pedirlo no debe haber confirmación')
    await p.e2e('click', 'Borrar mi cuenta…')
    const c = await p.esperarTexto('¿Qué pasa con tus datos de este teléfono?')
    afirmar(c.includes('Conservar mis datos en este teléfono') && c.includes('Sí, borrar mi cuenta'), 'debe pedir la elección sobre los datos y la confirmación')
    afirmar(await p.evaluar("document.querySelector('[data-datos=conservar]').checked === true && document.querySelector('[data-datos=borrar]').checked === false"), 'por omisión los datos se conservan')
    await clic('[data-datos=borrar]')
    await p.esperarTexto('No se puede deshacer')
    await p.e2e('click', 'Cancelar')
    await p.esperarSinTexto('Sí, borrar mi cuenta', 8000)
    afirmar((await llamadasDeBorrado()) === 0, 'cancelar no debe llamar al servicio')
    afirmar((await estadoBorrado(UID_A)).sesionGuardada === true, 'cancelar no cierra la sesión')
  })

  await g.paso('si el servicio no responde o falla, NO cambia nada: ni la sesión, ni la base, ni el token; y se puede reintentar', async () => {
    for (const [extras, que] of [[['--es', 'servicio', 'caido'], 'el servicio no responde'], [['--es', 'servicio', 'ok', '--es', 'borrado', 'falla'], 'el servicio falla']]) {
      await configurar(extras)
      await abrirBorrar()
      await p.e2e('click', 'Borrar mi cuenta…')
      await p.esperarTexto('¿Qué pasa con tus datos de este teléfono?')
      await clic('[data-datos=borrar]') // aun eligiendo borrar los datos, si el servicio no confirma no se borra nada
      await clic('[data-accion=confirmar-borrado]')
      const t = await p.esperarTexto('No se cambió nada', 20000)
      afirmar(t.includes('No se pudo borrar la cuenta ahora'), `${que}: debe explicar que no se pudo y que no cambió nada`)
      const e = await estadoBorrado(UID_A)
      afirmar(e.sesionGuardada === true && e.archivosDeBase > 0 && e.archivosDeLaCuenta > 0 && e.borradasEnElServicio === 0, `${que}: no debe cambiar nada: ` + JSON.stringify(e))
      afirmar((await pedir('GET', '/api/v1/activos')).estado === 200, `${que}: los datos siguen abiertos`)
    }
    await configurar(['--es', 'servicio', 'ok', '--es', 'borrado', 'ok'])
  })

  await g.paso('Ana borra su cuenta CONSERVANDO los datos: el servicio la borra, se cierra la sesión y el token se va, la base se queda y la cuenta ya no entra', async () => {
    const llamadasAntes = await llamadasDeBorrado()
    await abrirBorrar()
    await p.e2e('click', 'Borrar mi cuenta…')
    await p.esperarTexto('¿Qué pasa con tus datos de este teléfono?')
    await p.e2e('click', 'Sí, borrar mi cuenta').catch(() => undefined) // la pantalla se retira al cerrar la sesión
    const { texto } = await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'la pantalla de acceso tras el borrado', 40000)
    afirmar(texto.includes('Tu cuenta de FinSana se eliminó') && texto.includes('se cancela aparte desde Google Play'), 'debe avisar del borrado y de la suscripción de Play: ' + texto.slice(0, 400))
    cerrarPagina()
    const e = await estadoBorrado(UID_A)
    afirmar(e.borradasEnElServicio === 1, 'el servicio debe haber borrado la cuenta: ' + JSON.stringify(e))
    afirmar(e.sesionGuardada === false, 'el token de renovación debe haberse borrado')
    afirmar(e.archivosDeBase > 0 && e.archivosDeLaCuenta > 0, 'los datos locales se conservan salvo que se elijan borrar: ' + JSON.stringify(e))
    const llamadas = await registroServicio()
    afirmar(llamadas.filter((l) => l.includes('borrar-cuenta')).length === llamadasAntes + 1, 'una sola llamada nueva a borrar-cuenta: ' + llamadas.join(' | '))
  })

  await g.paso('la cuenta borrada ya no puede iniciar sesión (no existe en el servicio)', async () => {
    await iniciarSesionUnaVez('ana@ejemplo.test', 'clave-ficticia-A')
    const { texto } = await esperarNativo((_x, t) => t.includes('Autenticación rechazada') || t.includes('Cerrar sesión'), 'el resultado del acceso', 30000)
    afirmar(!texto.includes('Cerrar sesión') && texto.includes('Autenticación rechazada'), 'una cuenta borrada no debe poder entrar: ' + texto.slice(0, 300))
  })

  await g.paso('Beto borra su cuenta ELIGIENDO borrar sus datos: se va todo lo suyo y NADA de lo de Ana', async () => {
    await iniciarSesionPorLaPantalla('beto@ejemplo.test', 'clave-ficticia-B')
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos de Beto', 30000)
    p = await conectarComercial()
    await esperarInicio(p)
    await crearActivo('Caja de Beto')
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'conceder-derecho', '--es', 'uid', UID_B)
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(500)
    const antes = await estadoBorrado(UID_B)
    afirmar(antes.archivosDeBase > 0 && antes.archivosDeLaCuenta > 0, 'Beto debe tener datos: ' + JSON.stringify(antes))
    await abrirBorrar()
    await p.e2e('click', 'Borrar mi cuenta…')
    await p.esperarTexto('¿Qué pasa con tus datos de este teléfono?')
    await clic('[data-datos=borrar]')
    const adv = await p.esperarTexto('No se puede deshacer')
    afirmar(adv.includes('movimientos, deudas, activos, pasivos, periodos y análisis'), 'debe advertir qué se pierde')
    await p.e2e('click', 'Sí, borrar mi cuenta').catch(() => undefined)
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'la pantalla de acceso tras el borrado', 40000)
    cerrarPagina()
    await dormir(1500)
    const b = await estadoBorrado(UID_B)
    afirmar(b.archivosDeBase === 0 && b.archivosDeLaCuenta === 0, 'los datos de Beto deben haberse borrado: ' + JSON.stringify(b))
    afirmar(b.sesionGuardada === false && b.borradasEnElServicio === 2, 'sin sesión guardada y con 2 cuentas borradas en el servicio: ' + JSON.stringify(b))
    const a = await estadoBorrado(UID_A)
    afirmar(a.archivosDeBase > 0 && a.archivosDeLaCuenta > 0, 'lo de Ana no se toca: ' + JSON.stringify(a))
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
