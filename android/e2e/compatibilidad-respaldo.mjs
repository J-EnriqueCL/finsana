// Compatibilidad del RESPALDO INTERNO entre la app personal (com.finsana.app) y el gemelo de depuración de la variante comercial, en AMBAS direcciones,
// con los selectores de archivo REALES del sistema y Supabase simulado. Datos ficticios; parte de `pm clear` en las dos apps.
// 1) la personal exporta un respaldo y la comercial lo valida y lo restaura (y la cuenta sigue abriendo);
// 2) la comercial exporta y la personal lo valida y lo restaura. Uso: node e2e/compatibilidad-respaldo.mjs
import { Guion, Pagina, adb, afirmar, conectar, dormir, pulsarNativo, reiniciarApp } from './cdp.mjs'

const COM = 'com.finsana.app.comercial.depuracion'
const AUTO = `${COM}/com.finsana.app.derechos.autopruebas.AutopruebasDerechosActivity`
const LANZADOR = `${COM}/com.finsana.app.prueba.AccesoPruebaActivity`
const PUERTO = Number(process.env.PUERTO_CDP_COMERCIAL ?? 9224)
const DESCARGAS = '/sdcard/Download'

function dump() {
  for (let i = 0; i < 8; i++) {
    try {
      adb('shell', 'uiautomator', 'dump', '/sdcard/ui-compat.xml')
      const xml = adb('shell', 'cat', '/sdcard/ui-compat.xml')
      adb('shell', 'rm', '/sdcard/ui-compat.xml')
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
  throw new Error(`No apareció: ${que}. Texto nativo actual: ${ultimo.slice(0, 600)}`)
}
async function iniciarSesionPorLaPantalla(correo, clave) {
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
async function conectarComercial(ms = 30000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    try {
      const pid = adb('shell', 'pidof', COM)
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

const g = new Guion('Compatibilidad del respaldo entre la app personal y la comercial (ambas direcciones, selectores reales, emulador)')
let p
const cerrarPagina = () => { try { p?.cerrar() } catch { /* ya cerrada */ } p = undefined }
const limpiarDescargas = () => adb('shell', `rm -f ${DESCARGAS}/finsana-respaldo-*`)
const respaldos = () => adb('shell', 'ls', DESCARGAS).split(/\r?\n/).map((x) => x.trim()).filter((n) => /^finsana-respaldo-.*\.finsana/.test(n))

async function irA(pestana) {
  for (let i = 0; i < 60; i++) { try { if (await p.e2e('existe', pestana)) break } catch { /* recargando */ } await dormir(250) }
  await p.e2e('click', pestana)
}
async function nuevoActivo(nombre, valor) {
  await irA('Patrimonio')
  await p.esperarTexto('Aquí registras tus saldos')
  await p.e2e('click', 'Activos y reserva')
  await p.e2e('click', 'Nuevo activo')
  await p.esperarCampo('Nombre')
  await p.e2e('llenar', 'Nombre', nombre)
  await p.e2e('elegir', 'Tipo', 'LIQUIDO')
  await p.e2e('llenar', 'Valor', valor)
  await p.e2e('click', 'Guardar')
  await p.esperarTexto(nombre)
}
async function textoDeActivos() {
  await irA('Patrimonio')
  await p.esperarTexto('Aquí registras tus saldos')
  await p.e2e('click', 'Activos y reserva')
  await dormir(600)
  return p.e2e('texto')
}
async function irARespaldo(esComercial) {
  await irA('Más')
  await p.esperarTexto('Herramientas que usas de vez en cuando')
  await p.e2e('click', 'Respaldo')
  await p.esperarTexto('Respaldo y restauración')
}
async function exportarRespaldo() {
  const antes = respaldos()
  await p.e2e('click', 'Exportar respaldo')
  await pulsarNativo('SAVE')
  await p.esperarTexto('Respaldo guardado y verificado', 30000)
  const despues = respaldos().filter((n) => !antes.includes(n))
  afirmar(despues.length === 1, `se esperaba un respaldo nuevo y hay: ${JSON.stringify(respaldos())}`)
  return despues[0]
}
async function restaurar(nombre, esperaEn) {
  await p.e2e('click', 'Elegir archivo de respaldo…')
  await pulsarNativo(nombre)
  await p.esperarTexto('Reemplazar mis datos con este respaldo', 30000)
  afirmar((await p.e2e('texto')).includes('El respaldo es válido'), 'el respaldo debe validarse')
  await p.clickSinEsperar('Reemplazar mis datos con este respaldo') // window.confirm bloquea el clic: se acepta aparte
  await pulsarNativo('Aceptar')
  await p.esperarTexto('Datos restaurados', 30000)
  await p.e2e('click', 'Recargar')
  for (let i = 0; i < 60; i++) { try { if (await p.e2e('existe', 'Patrimonio')) break } catch { /* recargando */ } await dormir(250) }
  const t = await textoDeActivos()
  for (const e of esperaEn) afirmar(t.includes(e), `tras restaurar debía verse «${e}»: ${t.slice(0, 300)}`)
}

try {
  let desdePersonal = ''
  await g.paso('personal → comercial (1/2): la app personal crea un activo y exporta su respaldo', async () => {
    limpiarDescargas()
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await nuevoActivo('Caja personal e2e', '1500.25')
    await irARespaldo()
    desdePersonal = await exportarRespaldo()
    cerrarPagina()
    adb('shell', 'am', 'force-stop', 'com.finsana.app')
  })

  await g.paso('personal → comercial (2/2): la comercial valida el respaldo de la personal, lo restaura y la cuenta sigue abriendo con sus datos', async () => {
    adb('shell', 'am', 'force-stop', COM)
    adb('shell', 'pm', 'clear', COM)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await iniciarSesionPorLaPantalla('ana@ejemplo.test', 'clave-ficticia-A')
    await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ana@ejemplo.test'), 'la pantalla de datos', 30000)
    p = await conectarComercial()
    await esperarInicio(p)
    await irARespaldo(true)
    await restaurar(desdePersonal, ['Caja personal e2e'])
    // la cuenta debe seguir abriendo: se cierra la sesión y se vuelve a entrar (la marca de propiedad no se tocó)
    cerrarPagina()
    await pulsarNativo('Cerrar sesión')
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'volver al acceso', 30000)
    await iniciarSesionPorLaPantalla('ana@ejemplo.test', 'clave-ficticia-A')
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos otra vez', 30000)
    p = await conectarComercial()
    await esperarInicio(p)
    afirmar((await textoDeActivos()).includes('Caja personal e2e'), 'tras reabrir la cuenta los datos restaurados deben seguir ahí')
  })

  let desdeComercial = ''
  await g.paso('comercial → personal (1/2): la comercial agrega un activo y exporta su respaldo (en claro, mismo formato)', async () => {
    await nuevoActivo('Añadido en comercial e2e', '77.00')
    await irARespaldo(true)
    adb('shell', `rm -f ${DESCARGAS}/${desdePersonal}`) // evita nombres iguales dentro del mismo minuto
    desdeComercial = await exportarRespaldo()
    const cab = adb('shell', `head -c 160 ${DESCARGAS}/${desdeComercial}`)
    afirmar(cab.startsWith('{"formato":"finsana-respaldo","version":1,"esquema":4'), 'encabezado inesperado: ' + cab)
    cerrarPagina()
    await pulsarNativo('Cerrar sesión')
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'volver al acceso', 30000)
  })

  await g.paso('comercial → personal (2/2): la app personal valida el respaldo de la comercial y lo restaura con sus dos activos', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await irARespaldo(false)
    await restaurar(desdeComercial, ['Caja personal e2e', 'Añadido en comercial e2e'])
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  try { limpiarDescargas() } catch { /* sin dispositivo */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
