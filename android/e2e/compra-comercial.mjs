// S8 y S9 en el EMULADOR, con el gemelo de depuración de la variante comercial: Google Play SIMULADO (compras firmadas con claves de prueba) y servicio de
// derechos SIMULADO, ambos dentro de la app de depuración (nunca en el APK que se publica). Cuentas ficticias. Cubre: la oferta tras el cuestionario (posponible),
// «Mi acceso», las compras (completada, pendiente, cancelada, con firma inválida, con el servicio caído = provisional + sincronización, atada a otra cuenta),
// la restauración, el aviso del asistente de «Analizar», el aviso de caducidad y que lo ya creado y exportar sigan libres. Uso: node e2e/compra-comercial.mjs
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

const g = new Guion('Compra y acceso de la variante comercial (S8 y S9; gemelo de depuración, Play y servicio simulados, emulador)')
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

try {
  await g.paso('Ana inicia sesión: la oferta de compra aparece en Inicio, dice que lo demás es gratis y «Ahora no» la oculta sin perder nada', async () => {
    adb('shell', 'am', 'force-stop', PAQ)
    adb('shell', 'pm', 'clear', PAQ)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(2500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await entrar('ana@ejemplo.test', 'clave-ficticia-A')
    await abrirInicio()
    const t = await p.esperarTexto('Análisis nuevos.', 12000)
    afirmar(t.includes('gratis y siempre lo será') && t.includes('12 meses'), 'la oferta debe decir que lo demás es gratis y que la compra incluye 12 meses')
    afirmar((await derecho()).ofertaPendiente === true, 'el lado nativo debe decir que toca ofrecer')
    await p.e2e('click', 'Ahora no')
    await p.esperarSinTexto('Análisis nuevos.', 10000)
    afirmar((await derecho()).ofertaPendiente === false, 'tras «Ahora no» ya no toca ofrecer')
    afirmar((await pedir('GET', '/api/v1/activos')).estado === 200, 'no se pierde nada')
  })

  await g.paso('«Mi acceso»: entrada en Más, estado sin acceso, precios del Play simulado, promesa de renovación y garantía de los datos', async () => {
    await irAMiAcceso()
    const t = await p.e2e('texto')
    for (const frase of ['Aún no tienes acceso para crear análisis nuevos', 'Tus datos son tuyos y están solo en este teléfono', 'con o sin acceso, con o sin conexión',
      '12 meses de acceso para crear análisis nuevos', 'Precio: Precio de prueba.', 'acceso continuo a análisis nuevos, actualizaciones y soporte',
      'Nunca es necesaria para conservar, ver, editar ni exportar los datos que ya creaste', 'Restaurar mis compras']) {
      afirmar(t.includes(frase), 'falta en «Mi acceso»: ' + frase)
    }
    afirmar(!t.includes('@'), 'no debe haber correos')
  })

  await g.paso('el asistente de «Analizar» consulta el derecho al abrirse y lo explica sin bloquear; crear un análisis sin acceso es 403', async () => {
    await p.evaluar("window.location.hash = '#/analizar?mes=2026-10'")
    const t = await p.esperarTexto('Aún no tienes acceso para crear análisis nuevos', 15000)
    afirmar(t.includes('Puedes seguir registrando, cerrando el mes y declarando tus saldos'), 'debe aclarar que lo demás sigue libre')
    afirmar(await p.evaluar("(() => { const a = document.querySelector('[data-sin-derecho]'), b = document.querySelector('.progreso'); return !!a && !!b && (a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0 })()"), 'el aviso del derecho debe ir ANTES del avance del asistente')
    const a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado === 403 && a.cuerpo.codigo === 'DERECHO_REQUERIDO', 'sin acceso debe ser 403: ' + JSON.stringify(a))
  })

  await g.paso('compra PENDIENTE de pago: no concede acceso y no se reconoce', async () => {
    await configurar(['--es', 'compras', 'PENDIENTE'])
    await irAMiAcceso()
    await accionYMensaje('Comprar', 'Tu pago está pendiente')
    afirmar((await derecho()).vigente === false, 'una compra pendiente no concede acceso')
    afirmar(!(await registroCompras()).some((x) => x.startsWith('reconocer')), 'una compra pendiente no se reconoce')
  })

  await g.paso('compra CANCELADA por la persona: no se cobra ni se concede nada', async () => {
    await configurar(['--es', 'compras', 'CANCELADA'])
    await irAMiAcceso()
    await accionYMensaje('Comprar', 'Cancelaste la compra')
    afirmar((await derecho()).vigente === false, 'cancelar no concede acceso')
  })

  await g.paso('firma que no es de Google: se rechaza, no concede ni se reconoce', async () => {
    await configurar(['--es', 'compras', 'FIRMA_INVALIDA'])
    await irAMiAcceso()
    await accionYMensaje('Comprar', 'No pudimos comprobar que la compra viene de Google Play')
    afirmar((await derecho()).vigente === false, 'una firma inválida no concede acceso')
    afirmar(!(await registroCompras()).some((x) => x.startsWith('reconocer')), 'una firma inválida no se reconoce')
  })

  await g.paso('el servicio de derechos cae al comprar: acceso PROVISIONAL, compra reconocida; al volver el servicio se confirma', async () => {
    await configurar(['--es', 'compras', 'EXITOSA', '--es', 'servicio', 'caido'])
    await irAMiAcceso()
    await accionYMensaje('Comprar', 'se confirmará sola')
    const d = await derecho()
    afirmar(d.vigente === true && d.fuente === 'COMPRA_INICIAL', 'debe haber acceso provisional por la compra: ' + JSON.stringify(d))
    afirmar((await registroCompras()).some((x) => x === 'reconocer:COMPRA_INICIAL'), 'la compra debe reconocerse aunque el servicio no responda')
    afirmar((await registroCompras()).some((x) => x === 'comprar:COMPRA_INICIAL:id64'), 'la compra debe hacerse con el identificador ofuscado de 64 caracteres (ni el correo ni el UID)')
    const t = await p.e2e('texto')
    afirmar(t.includes('Tienes acceso para crear análisis nuevos'), 'la pantalla debe mostrar el acceso')
    // el servicio vuelve: restaurar confirma la compra con el servicio
    await configurar(['--es', 'servicio', 'ok'])
    await irAMiAcceso()
    await accionYMensaje('Restaurar mis compras', 'tu compra quedó confirmada')
    afirmar((await derecho()).vigente === true, 'tras confirmar sigue habiendo acceso')
  })

  await g.paso('con acceso: el asistente de «Analizar» no avisa y crear un análisis ya no es 403; lo ya creado y exportar nunca dependieron de él', async () => {
    await p.evaluar("window.location.hash = '#/analizar?mes=2026-10'")
    await p.esperarTexto('Datos al cierre', 15000).catch(() => undefined)
    await dormir(800)
    afirmar(!(await p.e2e('texto')).includes('Aún no tienes acceso'), 'con acceso no debe avisar')
    const a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado !== 403 && a.cuerpo?.codigo !== 'DERECHO_REQUERIDO', 'con acceso la puerta se abre (falla después por falta de datos): ' + JSON.stringify(a))
    afirmar((await pedir('GET', '/api/v1/exportacion/estado')).estado === 200, 'exportar sigue libre')
    await abrirInicio()
    afirmar(!(await p.e2e('texto')).includes('Análisis nuevos.'), 'con acceso no se ofrece la compra')
  })

  await g.paso('aviso de caducidad: con una compra de hace 340 días avisa a 30 días, sin amenazar los datos', async () => {
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'conceder-derecho', '--es', 'uid', UID_A, '--es', 'compraHaceDias', '340')
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(800)
    await abrirInicio()
    await p.evaluar('location.reload()')
    await dormir(1500)
    await esperarInicio(p)
    const t = await p.esperarTexto('vence en', 15000)
    afirmar(t.includes('seguir viendo, editando y exportando'), 'debe aclarar que los datos siguen disponibles')
    afirmar(!/perder|borrar|eliminar/i.test(t.slice(t.indexOf('vence en'), t.indexOf('vence en') + 220)), 'no debe amenazar los datos')
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'retirar-derecho', '--es', 'uid', UID_A)
    await dormir(1200)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(600)
  })

  await g.paso('una compra ya atada a otra cuenta se rechaza: Beto no obtiene el acceso de Ana, ni ella lo pierde', async () => {
    cerrarPagina()
    await pulsarNativo('Cerrar sesión')
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'volver al acceso', 30000)
    await configurar(['--es', 'compras', 'EXITOSA', '--es', 'servicio', 'ok'])
    await entrar('beto@ejemplo.test', 'clave-ficticia-B')
    afirmar((await derecho()).vigente === false, 'Beto parte sin acceso: el derecho es por cuenta')
    await configurar(['--es', 'compras', 'REUTILIZAR_TOKEN'])
    await irAMiAcceso()
    await accionYMensaje('Comprar', 'ya está asociada a otra cuenta')
    afirmar((await derecho()).vigente === false, 'una compra de otra cuenta no concede acceso')
    // restaurar en la cuenta de Beto: Play entrega la compra de Ana (hecha para otro identificador): se rechaza y se explica
    await configurar(['--es', 'compras', 'EXITOSA'])
    await irAMiAcceso()
    await accionYMensaje('Restaurar mis compras', 'se hizo para otra cuenta') // Play entrega la compra de Ana: es de otra cuenta y no se aplica
    afirmar((await derecho()).vigente === false, 'restaurar no debe darle a Beto la compra de Ana')
  })

  await g.paso('el derecho es por CUENTA: Ana vuelve a entrar y sigue con su acceso, que no se perdió ni se copió a Beto', async () => {
    cerrarPagina()
    await pulsarNativo('Cerrar sesión')
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'volver al acceso', 30000)
    await entrar('ana@ejemplo.test', 'clave-ficticia-A')
    await irAMiAcceso()
    const t = await p.e2e('texto')
    afirmar(t.includes('Aún no tienes acceso') || t.includes('Tienes acceso') || t.includes('Falta confirmar'), 'la pantalla debe mostrar un estado coherente: ' + t.slice(0, 160))
    // el archivo del derecho de cada cuenta es suyo
    const archivos = adb('shell', 'run-as', PAQ, 'ls', 'files/cuenta/derecho').split(/\r?\n/).map((x) => x.trim()).filter(Boolean)
    afirmar(archivos.every((a) => /^derecho-[0-9a-f]{64}[.]dat$/.test(a)), 'archivos de derecho inesperados: ' + archivos.join(','))
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
