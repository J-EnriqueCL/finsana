// S7 en el EMULADOR: sesión persistente de la variante comercial (gemelo de depuración com.finsana.app.comercial.depuracion), con Supabase SIMULADO.
// Cubre: el token de renovación se guarda cifrado FUERA de la base y sin verse en claro; matar el proceso y reabrir SIN RED con el UID ya validado; renovación
// con rotación (el archivo cambia); revocación por el servidor (se pide iniciar sesión, los datos locales se conservan); cierre de sesión (borra el token y pide
// el cierre remoto de mejor esfuerzo) y que, tras cerrar, un arranque nuevo NO reabre nada. Datos y cuentas ficticios. Uso: node e2e/sesion-persistente.mjs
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

const g = new Guion('Sesión persistente de la variante comercial (S7; gemelo de depuración, Supabase simulado, emulador)')
let p
const cerrarPagina = () => { try { p?.cerrar() } catch { /* ya cerrada */ } p = undefined }

const huella = sha(UID_A)
const archivoSesion = () => adb('shell', 'run-as', PAQ, 'ls', 'files/sesion').split(/\r?\n/).map((x) => x.trim()).filter(Boolean)
const hayArchivo = () => archivoSesion().includes('sesion.dat')
const hashArchivo = () => adb('shell', 'run-as', PAQ, 'sha256sum', 'files/sesion/sesion.dat').split(/\s+/)[0]
const bases = () => adb('shell', 'run-as', PAQ, 'ls', 'databases').split(/\r?\n/).map((x) => x.trim()).filter(Boolean)

/** Mata el proceso y vuelve a arrancar: primero el modo del transporte simulado (en el MISMO proceso nuevo) y después la pantalla de entrada. */
async function arrancarDeNuevo(extras = []) {
  cerrarPagina()
  adb('shell', 'am', 'force-stop', PAQ)
  await dormir(500)
  adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso', ...extras)
  await dormir(1500)
  adb('shell', 'am', 'start', '-n', LANZADOR)
}
const registro = async () => {
  adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'registro-transporte')
  await dormir(1500)
  return adb('shell', 'run-as', PAQ, 'cat', 'files/registro-transporte.txt')
}

try {
  await g.paso('Ana inicia sesión: el token de renovación queda guardado CIFRADO, fuera de la base y sin verse en claro', async () => {
    adb('shell', 'am', 'force-stop', PAQ)
    adb('shell', 'pm', 'clear', PAQ)
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await iniciarSesionPorLaPantalla('ana@ejemplo.test', 'clave-ficticia-A')
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos', 30000)
    p = await conectarComercial()
    await esperarInicio(p)
    await p.e2e('click', 'Patrimonio')
    await p.esperarTexto('Aquí registras tus saldos')
    await p.e2e('click', 'Activos y reserva')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarCampo('Nombre')
    await p.e2e('llenar', 'Nombre', 'Caja sesion e2e')
    await p.e2e('elegir', 'Tipo', 'LIQUIDO')
    await p.e2e('llenar', 'Valor', '55.00')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Caja sesion e2e')
    afirmar(hayArchivo(), 'debe existir files/sesion/sesion.dat: ' + archivoSesion().join(','))
    const crudo = adb('shell', 'run-as', PAQ, 'cat', 'files/sesion/sesion.dat')
    afirmar(!crudo.includes('refresco') && !crudo.includes(UID_A) && !crudo.includes('ana@'), 'el archivo no debe mostrar el token, el UID ni el correo')
    afirmar(!bases().some((b) => b.includes('sesion')), 'ninguna base debe guardar la sesión')
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'estado-sesion')
    await dormir(1500)
    const est = adb('shell', 'run-as', PAQ, 'cat', 'files/estado-sesion-guardada.txt')
    afirmar(est.includes('guardada=true') && est.includes(`huella8=${huella.slice(0, 8)}`), 'la sesión guardada debe ser la de Ana (huella ' + huella.slice(0, 8) + '): ' + est)
    afirmar(!est.includes('refresco') && est.split('\n').length === 2, 'el estado no debe traer tokens')
    adb('shell', 'am', 'start', '-n', LANZADOR) // vuelve a primer plano
  })

  let antes = ''
  await g.paso('matar el proceso y reabrir SIN RED: la cuenta se abre sola, con el UID ya validado y sin pedir contraseña', async () => {
    antes = hashArchivo()
    await arrancarDeNuevo(['--es', 'red', 'off'])
    const { texto } = await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos sin iniciar sesión', 40000)
    afirmar(!texto.includes('Iniciar sesión'), 'no debía pedir iniciar sesión')
    p = await conectarComercial()
    await esperarInicio(p)
    await p.e2e('click', 'Patrimonio')
    await p.esperarTexto('Aquí registras tus saldos')
    await p.e2e('click', 'Activos y reserva')
    const t = await p.esperarTexto('Caja sesion e2e')
    afirmar(t.includes('Caja sesion e2e'), 'los datos de la cuenta deben estar')
    await dormir(2500) // da tiempo a que la renovación (sin red) falle sin cerrar nada
    afirmar(hayArchivo() && hashArchivo() === antes, 'sin red la renovación no debe cambiar ni borrar la sesión guardada')
    const e = await p.evaluar('document.body.innerText.includes("Cerrar sesión") || true')
    afirmar(e === true, 'la página sigue viva')
  })

  await g.paso('con red, la renovación ROTA el token: el archivo cambia y la cuenta sigue abierta', async () => {
    await arrancarDeNuevo()
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos', 40000)
    const limite = Date.now() + 20000
    let ahora = antes
    while (Date.now() < limite && ahora === antes) { await dormir(500); ahora = hashArchivo() }
    afirmar(ahora !== antes, 'la renovación debía guardar un token nuevo (el archivo no cambió)')
    antes = ahora
    afirmar((await registro()).split('\n').includes('POST /auth/v1/token'), 'debía haber llamado a la renovación')
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la cuenta sigue abierta tras renovar', 5000)
  })

  await g.paso('el servidor revoca la sesión: se cierra la cuenta, se pide iniciar sesión, el token se borra y los DATOS LOCALES se conservan', async () => {
    await arrancarDeNuevo(['--es', 'revocar', 'on'])
    const { texto } = await esperarNativo((_x, t) => t.includes('La sesión ya no es válida'), 'el aviso de sesión no válida', 60000)
    afirmar(texto.includes('Iniciar sesión') && !texto.includes('Cerrar sesión'), 'debe volver a la pantalla de acceso')
    afirmar(!hayArchivo(), 'el token revocado debe borrarse')
    afirmar(bases().includes(`finsana-${huella}.db`), 'la base local de la cuenta debe conservarse: ' + bases().join(','))
  })

  await g.paso('cerrar sesión borra el token y pide el cierre remoto de mejor esfuerzo; un arranque nuevo NO reabre nada y los datos siguen', async () => {
    await arrancarDeNuevo()
    await esperarNativo((_x, t) => t.includes('Acceso'), 'la pantalla de acceso', 30000)
    await iniciarSesionPorLaPantalla('ana@ejemplo.test', 'clave-ficticia-A')
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos', 30000)
    afirmar(hayArchivo(), 'tras iniciar sesión de nuevo debe haber token guardado')
    await pulsarNativo('Cerrar sesión')
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'volver a la pantalla de acceso', 30000)
    afirmar(!hayArchivo(), 'cerrar sesión debe borrar el token')
    await dormir(1500)
    afirmar((await registro()).split('\n').includes('POST /auth/v1/logout'), 'debía pedir el cierre remoto')
    await arrancarDeNuevo()
    await dormir(6000)
    const { texto } = await esperarNativo((_x, t) => t.length > 0, 'alguna pantalla', 15000)
    afirmar(texto.includes('Iniciar sesión') && !texto.includes('Cerrar sesión'), 'un arranque nuevo tras cerrar sesión no debe reabrir la cuenta')
    afirmar(bases().includes(`finsana-${huella}.db`), 'los datos locales siguen en el teléfono')
  })

  await g.paso('un token ilegible (clave perdida o archivo alterado) no se confunde con una sesión: se pide iniciar sesión y no se toca nada más', async () => {
    await iniciarSesionPorLaPantalla('ana@ejemplo.test', 'clave-ficticia-A')
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos', 30000)
    afirmar(hayArchivo(), 'debía haber token')
    adb('shell', 'run-as', PAQ, 'sh', '-c', '"printf XXXX >> files/sesion/sesion.dat"')
    await arrancarDeNuevo()
    const { texto } = await esperarNativo((_x, t) => t.includes('Iniciar sesión') || t.includes('Cerrar sesión'), 'alguna pantalla', 40000)
    await dormir(4000)
    const t2 = textos(dump())
    afirmar(t2.includes('Iniciar sesión') && !t2.includes('Cerrar sesión'), 'con el token alterado debe pedir iniciar sesión: ' + t2.slice(0, 200))
    afirmar(!hayArchivo(), 'el token ilegible se borra')
    afirmar(bases().includes(`finsana-${huella}.db`), 'los datos locales siguen')
    void texto
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
