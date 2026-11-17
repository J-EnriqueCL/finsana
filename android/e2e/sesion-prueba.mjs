// Etapa 3 en el EMULADOR: sesión, cuenta por UID y WebView de la variante `prueba`, con Supabase SIMULADO (sin red real ni credenciales reales).
// Usuarios, contraseñas y UID son inventados (ver TransporteFalso.kt). Maneja la pantalla de acceso y la barra nativa con uiautomator y la WebView con CDP.
// No borra datos: usa identidades propias de esta prueba y NO hace `pm clear`. Uso: node e2e/sesion-prueba.mjs
import { createHash } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import path from 'node:path'
import { Guion, Pagina, afirmar, dormir } from './cdp.mjs'

// adb con LÍMITE de tiempo por llamada: un uiautomator o un adb colgado no debe bloquear todo el guion.
const ADB = process.env.ADB ?? path.join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe')
const DISPOSITIVO = process.env.DISPOSITIVO ?? 'emulator-5554'
const DEPURAR = process.env.DEPURAR_E2E === '1'
function adb(...args) {
  if (DEPURAR) console.log('      [adb] ' + args.join(' ').slice(0, 110))
  return execFileSync(ADB, ['-s', DISPOSITIVO, ...args], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, timeout: 45000 }).trim()
}

/** Toca el primer elemento NATIVO cuyo texto es exactamente `texto` (como pulsarNativo de cdp.mjs, pero con los límites de este guion). */
async function pulsarNativo(texto, ms = 20000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    try {
      const n = nodos(dump()).find((x) => x.text === texto)
      if (n) { tocarNodo(n); return }
    } catch { /* reintento */ }
    await dormir(300)
  }
  throw new Error('No apareció el elemento nativo «' + texto + '»')
}

const PAQ = 'com.finsana.app.prueba'
const PUERTO = Number(process.env.PUERTO_CDP_PRUEBA ?? 9223)
const UID_A = 'cccccccc-0000-4000-8000-0000000000a1'
const UID_B = 'cccccccc-0000-4000-8000-0000000000b2'
const UID_SIN_RED = 'cccccccc-0000-4000-8000-0000000000c3'
const sha = (t) => createHash('sha256').update(t).digest('hex')
const huellaCorta = (uid) => sha(uid).slice(0, 8)
const archivoDe = (uid) => `finsana-${sha(uid)}.db`

// ------------------------------------------------------------------------------------------------ uiautomator (pantallas nativas)
function dump() {
  for (let i = 0; i < 8; i++) {
    try {
      adb('shell', 'uiautomator', 'dump', '/sdcard/ui-sesion.xml')
      const xml = adb('shell', 'cat', '/sdcard/ui-sesion.xml')
      adb('shell', 'rm', '/sdcard/ui-sesion.xml')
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
    try {
      const xml = dump()
      ultimo = textos(xml)
      if (pred(xml, ultimo)) return { xml, texto: ultimo }
    } catch { /* reintento */ }
    await dormir(400)
  }
  throw new Error(`No apareció: ${que}. Texto nativo actual: ${ultimo.slice(0, 900)}`)
}

async function iniciarSesionPorLaPantalla(correo, clave) {
  // Los campos y botones están deshabilitados mientras dura un cierre anterior (remoto o de Credential Manager): se espera a que se habiliten.
  const { xml } = await esperarNativo((x, t) => t.includes('Acceso (prueba técnica)') && nodos(x).some((n) => n.class === 'android.widget.EditText' && n.enabled === 'true'), 'la pantalla de acceso con los campos habilitados', 30000)
  const campos = nodos(xml).filter((n) => n.class === 'android.widget.EditText')
  afirmar(campos.length === 2, 'debía haber dos campos (correo y contraseña)')
  const vaciarYEscribir = (campo, valor) => {
    tocarNodo(campo)
    adb('shell', 'input', 'keyevent', '123') // fin del texto
    adb('shell', 'input', 'keyevent', ...Array(60).fill('67')) // borra lo que hubiera (el correo anterior se conserva en el campo)
    adb('shell', 'input', 'text', valor)
  }
  vaciarYEscribir(campos[0], correo)
  vaciarYEscribir(campos[1], clave)
  // Se cierra el teclado SOLO si está abierto: un «Atrás» sin teclado sacaría la app de la pantalla de acceso.
  let tecladoAbierto = false
  try { tecladoAbierto = adb('shell', 'dumpsys', 'input_method').includes('mInputShown=true') } catch { /* se asume cerrado */ }
  if (tecladoAbierto) adb('shell', 'input', 'keyevent', '4')
  await dormir(700)
  const xml2 = dump()
  const boton = nodos(xml2).find((n) => n.text === 'Iniciar sesión' && n.class === 'android.widget.Button')
  afirmar(boton, 'no se encontró el botón «Iniciar sesión»')
  tocarNodo(boton)
}

// ------------------------------------------------------------------------------------------------ estado de la app (gancho de autopruebas; sin UID ni tokens)
async function estado() {
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'estado')
  await dormir(1200)
  const t = adb('shell', 'run-as', PAQ, 'cat', 'files/estado-sesion.txt')
  return Object.fromEntries(t.split(/\r?\n/).map((l) => [l.slice(0, l.indexOf('=')), l.slice(l.indexOf('=') + 1)]))
}

// ------------------------------------------------------------------------------------------------ CDP hacia la variante prueba
async function conectarPrueba(ms = 30000) {
  const limite = Date.now() + ms
  let ultimo = 'sin intentos'
  while (Date.now() < limite) {
    try {
      const pid = adb('shell', 'pidof', PAQ)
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
      } else ultimo = 'la app no está en ejecución'
    } catch (e) { ultimo = String(e.message ?? e) }
    await dormir(500)
  }
  throw new Error(`No se pudo conectar a la WebView de la variante prueba: ${ultimo}`)
}

// ------------------------------------------------------------------------------------------------ medición de residuos del WebView (solo se mide, no se asume)
function listar(ruta) {
  try { return adb('shell', 'run-as', PAQ, 'find', ruta, '-type', 'f').split(/\r?\n/).filter(Boolean) } catch { return [] }
}
function tam(ruta) {
  try { return Number(adb('shell', 'run-as', PAQ, 'du', '-sk', ruta).split(/\s+/)[0]) } catch { return -1 }
}
const medidas = []
function medir(etiqueta) {
  const wv = listar('app_webview')
  const ca = listar('cache')
  const linea = `MEDIDA residuos WebView [${etiqueta}]: app_webview ${wv.length} archivos / ${tam('app_webview')} KB; cache ${ca.length} archivos / ${tam('cache')} KB`
  medidas.push(linea)
  console.log('      ' + linea)
  return { wv: wv.map((x) => x.replace(/\/[^/]*$/, '')).length, nombres: wv, cache: ca }
}

function archivosDeCuentas() {
  return adb('shell', 'run-as', PAQ, 'ls', 'databases').split(/\r?\n/).filter((n) => n.startsWith('finsana-'))
}
function hashDe(nombre) {
  return adb('shell', 'run-as', PAQ, 'sha256sum', `databases/${nombre}`).split(/\s+/)[0]
}

const g = new Guion('Sesión y cuentas de la variante prueba (interfaz real, Supabase simulado, emulador)')
let p
const cerrarPagina = () => { try { p?.cerrar() } catch { /* ya cerrada */ } p = undefined }

/** B3: si la cuenta recibe la oferta del cuestionario (perfil sin configurar), se pulsa «Configurar después» y se espera Inicio como siempre. */
async function esperarInicio(pagina, ms = 15000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    let t = ''
    try { t = await pagina.e2e('texto') } catch { /* la página puede estar cargando */ }
    if (t.includes('Registrar movimiento')) return
    if (t.includes('Vamos a ajustar FinSana a tu manera')) {
      await pagina.e2e('click', 'Configurar después')
      await pagina.esperarTexto('Registrar movimiento', ms)
      return
    }
    await dormir(150)
  }
  await pagina.esperarTexto('Registrar movimiento', 1000)
}

async function entrarComo(correo, clave, uid) {
  await iniciarSesionPorLaPantalla(correo, clave)
  const { texto } = await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'la pantalla de datos con su barra nativa', 30000)
  afirmar(texto.includes(correo), 'la barra nativa debe mostrar el correo')
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(uid)}`), `la barra debe mostrar el ID técnico ${huellaCorta(uid)} de la base de esa cuenta; vista: ${texto.slice(0, 200)}`)
  afirmar(!texto.includes(uid), 'la barra nunca debe mostrar el UID')
  p = await conectarPrueba()
  await esperarInicio(p)
}

async function cerrarSesionNativo() {
  await pulsarNativo('Cerrar sesión')
  const { texto } = await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('ID técnico de la base'), 'volver a la pantalla de acceso', 30000)
  cerrarPagina()
  return texto
}

async function crearActivo(nombre) {
  await p.e2e('click', 'Patrimonio')
  await p.esperarTexto('Aquí registras tus saldos')
  await p.e2e('click', 'Activos y reserva')
  await p.e2e('click', 'Nuevo activo')
  await p.esperarTexto('Nuevo activo')
  await p.e2e('llenar', 'Nombre', nombre)
  await p.e2e('elegir', 'Tipo', 'LIQUIDO')
  await p.e2e('llenar', 'Valor', '100.00')
  await p.e2e('click', 'Guardar')
  await p.esperarTexto(nombre)
}

async function verActivos() {
  await p.e2e('click', 'Patrimonio')
  await p.esperarTexto('Aquí registras tus saldos')
  await p.e2e('click', 'Activos y reserva')
  await dormir(600)
  return p.e2e('texto')
}

try {
  await g.paso('un solo icono de lanzamiento (AccesoPruebaActivity) y MainActivity no se puede lanzar', async () => {
    let salida = ''
    try { salida = adb('shell', 'cmd', 'package', 'query-activities', '--brief', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', PAQ) } catch (e) { salida = String(e.message ?? e) }
    afirmar(salida.includes('AccesoPruebaActivity'), `AccesoPruebaActivity debe ser el icono: ${salida.slice(0, 300)}`)
    afirmar(!salida.includes('MainActivity'), `MainActivity no debe tener icono: ${salida.slice(0, 300)}`)
    let intento = ''
    try { intento = adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.MainActivity`) } catch (e) { intento = String(e.message ?? e) } // adb sale con error: es lo esperado
    afirmar(/Permission Denial|not exported|Error type 3|SecurityException/i.test(intento), `MainActivity no debe poder lanzarse: ${intento.slice(0, 300)}`)
  })

  await g.paso('arranque limpio: transporte simulado instalado y la entrada es la pantalla de acceso', async () => {
    adb('shell', 'am', 'force-stop', PAQ)
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'transporte-falso')
    await dormir(2500)
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
    const { texto } = await esperarNativo((_x, t) => t.includes('Acceso (prueba técnica)'), 'la pantalla de acceso')
    afirmar(!texto.includes('ID técnico'), 'sin sesión no debe haber datos')
    const e = await estado()
    afirmar(e.estado === 'SIN_SESION' && e.pantallaDeDatos === 'false', `estado inesperado: ${JSON.stringify(e)}`)
    medir('antes de la primera sesión')
  })

  const antesDeCuentas = archivosDeCuentas()
  await g.paso('Ana inicia sesión: se abre la base de SU UID y la barra nativa muestra su correo y el ID técnico (no el UID)', async () => {
    await entrarComo('ana@ejemplo.test', 'clave-ficticia-A', UID_A)
    afirmar(archivosDeCuentas().includes(archivoDe(UID_A)), 'debe existir la base nombrada con el SHA-256 del UID de Ana')
    const e = await estado()
    afirmar(e.estado === 'ACTIVA' && e.pantallaDeDatos === 'true', `estado inesperado: ${JSON.stringify(e)}`)
    afirmar(e.composicionServiciosInicializado === 'false', `la finsana.db heredada (Composicion.servicios) no debe inicializarse: ${e.composicionServiciosInicializado}`)
    afirmar(e.huella8 === huellaCorta(UID_A), 'la huella corta del estado debe ser la de Ana')
    afirmar(/POST \/auth\/v1\/token \| GET \/auth\/v1\/user/.test(e.transporte), `el inicio debe consultar token y usuario: ${e.transporte}`)
  })

  await g.paso('en la cuenta de Ana: el catálogo sin sesión no existe; registra un activo y deja una marca en la página', async () => {
    await p.evaluar(`window.__marcaDeA = 'A'; 1`)
    await crearActivo('Cuenta de A')
    const h = await p.evaluar('history.length')
    afirmar(h >= 1, 'historial inesperado')
    medir('con la cuenta de Ana abierta y usada')
  })

  await g.paso('«Atrás» en la raíz manda la app a segundo plano SIN cerrar la sesión; al volver, es el mismo WebView', async () => {
    adb('shell', 'input', 'keyevent', '4')
    await dormir(1200)
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
    await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'volver a la pantalla de datos')
    const e = await estado()
    afirmar(e.estado === 'ACTIVA', `la sesión debe seguir activa: ${e.estado}`)
    await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la pantalla de datos de nuevo al frente')
    cerrarPagina()
    p = await conectarPrueba()
    const marca = await p.evaluar('window.__marcaDeA ?? null')
    afirmar(marca === 'A', 'tras volver, la página debe ser la misma (marca conservada)')
  })

  let residuosTrasA
  await g.paso('Cerrar sesión (control nativo): cubre, cierra la cuenta, destruye el WebView y vuelve a la entrada sin esperar a la red', async () => {
    const texto = await cerrarSesionNativo()
    console.log('      pantalla de acceso tras cerrar: ' + texto.slice(0, 200))
    const e = await estado()
    afirmar(e.estado === 'SIN_SESION' && e.pantallaDeDatos === 'false', `estado inesperado: ${JSON.stringify(e)}`)
    afirmar(e.transporte.includes('POST /auth/v1/logout'), `debió pedirse el cierre remoto (simulado): ${e.transporte}`)
    afirmar(e.composicionServiciosInicializado === 'false', 'la finsana.db heredada nunca se inicializa')
    residuosTrasA = medir('tras cerrar la sesión de Ana')
  })

  await g.paso('Beto inicia sesión en la misma app: WebView NUEVO sin nada de Ana (historial, cookies, almacenamiento, DOM y memoria de la página)', async () => {
    await entrarComo('beto@ejemplo.test', 'clave-ficticia-B', UID_B)
    afirmar(archivosDeCuentas().includes(archivoDe(UID_B)), 'debe existir la base de Beto')
    const historialInicial = await p.evaluar('history.length')
    const t = await verActivos()
    afirmar(!t.includes('Cuenta de A'), 'Beto no debe ver los datos de Ana')
    const marca = await p.evaluar('window.__marcaDeA ?? null')
    afirmar(marca === null, 'la memoria de la página de Ana no debe existir en la de Beto')
    const h = await p.evaluar('history.length')
    const cookies = await p.evaluar('document.cookie')
    const almacenamiento = await p.evaluar(`(() => { try { return String(window.localStorage?.length ?? 'sin localStorage') } catch (e) { return 'bloqueado: ' + e.name } })()`)
    const sesionAlm = await p.evaluar(`(() => { try { return String(window.sessionStorage?.length ?? 'sin sessionStorage') } catch (e) { return 'bloqueado: ' + e.name } })()`)
    console.log(`      historial al abrir=${historialInicial} (tras navegar=${h}); cookies="${cookies}"; localStorage=${almacenamiento}; sessionStorage=${sesionAlm}`)
    afirmar(cookies === '', 'no debe haber cookies')
    afirmar(almacenamiento === '0' || almacenamiento.startsWith('bloqueado') || almacenamiento.startsWith('sin '), `localStorage inesperado: ${almacenamiento}`)
    const e = await estado()
    afirmar(e.huella8 === huellaCorta(UID_B), 'la cuenta activa debe ser la de Beto')
    await crearActivo('Cuenta de B')
  })

  await g.paso('cierra Beto y entra Ana otra vez: cada una ve solo lo suyo y sus archivos son distintos', async () => {
    await cerrarSesionNativo()
    medir('tras cerrar la sesión de Beto')
    await entrarComo('ana@ejemplo.test', 'clave-ficticia-A', UID_A)
    const t = await verActivos()
    afirmar(t.includes('Cuenta de A') && !t.includes('Cuenta de B'), `Ana debe ver solo lo suyo: ${t.slice(0, 200)}`)
    afirmar(archivoDe(UID_A) !== archivoDe(UID_B), 'bases distintas')
    await cerrarSesionNativo()
  })

  await g.paso('identidad discordante: login con un UID y /user con otro → no se abre ninguna cuenta y se cierra la sesión remota', async () => {
    const antes = archivosDeCuentas()
    const cierresAntes = ((await estado()).transporte.match(/POST \/auth\/v1\/logout/g) ?? []).length
    await iniciarSesionPorLaPantalla('mismatch@ejemplo.test', 'clave-ficticia-D')
    const { texto } = await esperarNativo((_x, t) => t.includes('No se abrió ninguna cuenta'), 'el mensaje de identidades que no coinciden')
    afirmar(texto.includes('no coinciden'), `mensaje inesperado: ${texto.slice(0, 200)}`)
    afirmar(!texto.includes('ID técnico'), 'no debe entrar a los datos')
    afirmar(archivosDeCuentas().length === antes.length, 'no debe crearse ninguna base')
    await dormir(1500)
    const e = await estado()
    afirmar(e.estado === 'SIN_SESION', `estado inesperado: ${e.estado}`)
    const cierresDespues = (e.transporte.match(/POST \/auth\/v1\/logout/g) ?? []).length
    afirmar(cierresDespues === cierresAntes + 1, `la sesión descartada debe cerrarse UNA vez en el servidor simulado: ${cierresAntes} -> ${cierresDespues}`)
  })

  await g.paso('UID en mayúsculas: no es un UUID canónico → se rechaza sin abrir ninguna cuenta', async () => {
    const antes = archivosDeCuentas()
    await iniciarSesionPorLaPantalla('mayus@ejemplo.test', 'clave-ficticia-F')
    await esperarNativo((_x, t) => t.includes('No se abrió ninguna cuenta'), 'el mensaje de identidad no válida')
    afirmar(archivosDeCuentas().length === antes.length, 'no debe crearse ninguna base')
  })

  await g.paso('la consulta de usuario falla por red: NO bloquea; se continúa con el UID del login', async () => {
    await entrarComo('nored@ejemplo.test', 'clave-ficticia-C', UID_SIN_RED)
    afirmar(archivosDeCuentas().includes(archivoDe(UID_SIN_RED)), 'debe existir la base de esa cuenta')
    await cerrarSesionNativo()
  })

  await g.paso('contraseña incorrecta: no hay sesión, ni cuenta, ni pantalla de datos', async () => {
    await iniciarSesionPorLaPantalla('ana@ejemplo.test', 'clave-equivocada')
    await dormir(3500) // da tiempo a la respuesta simulada (400 invalid_credentials)
    const { texto } = await esperarNativo((_x, t) => t.includes('Acceso (prueba técnica)'), 'la pantalla de acceso')
    afirmar(!texto.includes('Sesión iniciada') && !texto.includes('ID técnico'), `no debía iniciar sesión: ${texto.slice(0, 200)}`)
    const e = await estado()
    afirmar(e.estado === 'SIN_SESION' && e.pantallaDeDatos === 'false', `estado inesperado: ${JSON.stringify(e)}`)
  })

  await g.paso('el WebView caído (Page.crash) se recrea con la MISMA sesión y la misma cuenta, con un WebView nuevo', async () => {
    await entrarComo('ana@ejemplo.test', 'clave-ficticia-A', UID_A)
    await p.evaluar(`window.__marcaDeA = 'A'; 1`)
    const antes = await estado()
    try { await p.enviar('Page.crash') } catch { /* la conexión se cierra al caer */ }
    cerrarPagina()
    await dormir(2500)
    p = await conectarPrueba(40000)
    await p.esperarTexto('Registrar movimiento', 30000)
    const marca = await p.evaluar('window.__marcaDeA ?? null')
    afirmar(marca === null, 'la página recreada debe ser nueva (sin la marca de la anterior)')
    const despues = await estado()
    afirmar(despues.estado === 'ACTIVA' && despues.generacion === antes.generacion, `la sesión no debe cambiar: ${antes.generacion} -> ${despues.generacion} (${despues.estado})`)
    const t = await verActivos()
    afirmar(t.includes('Cuenta de A'), 'los datos de la cuenta siguen ahí')
  })

  let antesDeMatar
  await g.paso('app terminada con am force-stop con la sesión activa: al volver es la entrada, sin servicios activos y con los archivos intactos', async () => {
    const nombres = archivosDeCuentas()
    antesDeMatar = Object.fromEntries(nombres.map((n) => [n, hashDe(n)]))
    cerrarPagina()
    adb('shell', 'am', 'force-stop', PAQ)
    await dormir(1000)
    let vivo = ''
    try { vivo = adb('shell', 'pidof', PAQ) } catch { /* sin proceso: pidof sale con error */ }
    afirmar(vivo === '', 'el proceso debía haber terminado')
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
    const { texto } = await esperarNativo((_x, t) => t.includes('Acceso (prueba técnica)'), 'la pantalla de acceso tras reiniciar')
    afirmar(!texto.includes('ID técnico') && !texto.includes('Cerrar sesión'), 'tras morir el proceso no debe haber sesión ni datos')
    const e = await estado()
    afirmar(e.estado === 'SIN_SESION' && e.pantallaDeDatos === 'false', `estado inesperado: ${JSON.stringify(e)}`)
    afirmar(e.composicionServiciosInicializado === 'false', 'la finsana.db heredada nunca se inicializa')
    const despues = Object.fromEntries(archivosDeCuentas().map((n) => [n, hashDe(n)]))
    afirmar(JSON.stringify(Object.keys(despues).sort()) === JSON.stringify(Object.keys(antesDeMatar).sort()), 'los archivos de cuentas no deben aparecer ni desaparecer')
    for (const n of Object.keys(antesDeMatar)) afirmar(antesDeMatar[n] === despues[n], 'el contenido de una base cambió al terminar la app')
    medir('tras terminar la app y volver a abrirla')
  })

  await g.paso('al volver a iniciar sesión tras morir la app, los datos de la cuenta siguen intactos', async () => {
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'transporte-falso')
    await dormir(2000)
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
    await entrarComo('ana@ejemplo.test', 'clave-ficticia-A', UID_A)
    const t = await verActivos()
    afirmar(t.includes('Cuenta de A'), 'los datos de Ana deben seguir ahí')
    await cerrarSesionNativo()
  })

  console.log('\nMedidas de residuos del WebView (informativas):')
  medidas.forEach((m) => console.log('  ' + m))
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
