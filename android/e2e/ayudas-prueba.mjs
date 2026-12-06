// Ayudas COMPARTIDAS de los guiones de interfaz de la variante `prueba` (emulador, Supabase SIMULADO; sin red real ni credenciales reales):
// pantallas nativas con uiautomator, WebView con CDP, estado de la sesión por el gancho de autopruebas y medición de archivos.
// `sesion-prueba.mjs` conserva su propia copia de estas funciones (no se tocó); los guiones nuevos importan este módulo.
import { createHash } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import path from 'node:path'
import { Pagina, afirmar, dormir } from './cdp.mjs'

export const PAQ = 'com.finsana.app.prueba'
const PUERTO = Number(process.env.PUERTO_CDP_PRUEBA ?? 9223)
const ADB = process.env.ADB ?? path.join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe')
const DISPOSITIVO = process.env.DISPOSITIVO ?? 'emulator-5554'
const DEPURAR = process.env.DEPURAR_E2E === '1'

/** adb con LÍMITE de tiempo por llamada: un uiautomator o un adb colgado no debe bloquear todo el guion. */
export function adb(...args) {
  if (DEPURAR) console.log('      [adb] ' + args.join(' ').slice(0, 110))
  return execFileSync(ADB, ['-s', DISPOSITIVO, ...args], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, timeout: 45000 }).trim()
}

export const sha = (t) => createHash('sha256').update(t).digest('hex')
export const huellaCorta = (uid) => sha(uid).slice(0, 8)
export const archivoDe = (uid) => `finsana-${sha(uid)}.db`

/** UID de las cuentas con sufijo numérico del Supabase simulado (ver TransporteFalso.kt): `ana<n>` -> 1<n>, `beto<n>` -> 2<n>. */
export const uidDeSimulado = (prefijo, n) => 'cccccccc-0000-4000-8000-' + (prefijo === 'ana' ? '1' : '2') + String(n).padStart(11, '0')

// ------------------------------------------------------------------------------------------------ uiautomator (pantallas nativas)
export function dump() {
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
export const nodos = (xml) => [...xml.matchAll(/<node ([^>]*?)\/?>/g)].map((m) => {
  const a = Object.fromEntries([...m[1].matchAll(/([\w-]+)="([^"]*)"/g)].map((x) => [x[1], x[2]]))
  const b = (a.bounds ?? '').match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/)
  return { ...a, cx: b ? (+b[1] + +b[3]) / 2 : 0, cy: b ? (+b[2] + +b[4]) / 2 : 0 }
})
export const textos = (xml) => nodos(xml).map((n) => n.text).filter(Boolean).join(' | ')
export const tocarNodo = (n) => adb('shell', 'input', 'tap', String(Math.round(n.cx)), String(Math.round(n.cy)))

export async function esperarNativo(pred, que, ms = 25000) {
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

export async function pulsarNativo(texto, ms = 20000) {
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

export async function iniciarSesionPorLaPantalla(correo, clave) {
  // Los campos y botones están deshabilitados mientras dura un cierre anterior (remoto o de Credential Manager): se espera a que se habiliten.
  const { xml } = await esperarNativo((x, t) => t.includes('Versión de prueba') && nodos(x).some((n) => n.class === 'android.widget.EditText' && n.enabled === 'true'), 'la pantalla de acceso con los campos habilitados', 30000)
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
  const boton = nodos(dump()).find((n) => n.text === 'Entrar' && n.class === 'android.widget.Button')
  afirmar(boton, 'no se encontró el botón «Entrar»')
  tocarNodo(boton)
}

// ------------------------------------------------------------------------------------------------ estado de la app (gancho de autopruebas; sin UID ni tokens)
export async function estado() {
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'estado')
  await dormir(1200)
  const t = adb('shell', 'run-as', PAQ, 'cat', 'files/estado-sesion.txt')
  return Object.fromEntries(t.split(/\r?\n/).map((l) => [l.slice(0, l.indexOf('=')), l.slice(l.indexOf('=') + 1)]))
}

/** NO abre el acceso hasta que consta en el registro que el transporte simulado quedó instalado: en un arranque en frío una espera fija no basta y el acceso se
 * abriría antes, con el transporte real. Sin esa línea el guion falla antes de escribir ninguna credencial. */
export async function prepararTransporteSimulado() {
  adb('shell', 'am', 'force-stop', PAQ)
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'transporte-falso')
  let instalado = false
  for (let i = 0; i < 60 && !instalado; i++) {
    await dormir(500)
    let pid = ''
    try { pid = adb('shell', 'pidof', PAQ).split(/\s+/)[0] } catch { /* aún no hay proceso */ }
    if (pid) instalado = adb('logcat', '-d', `--pid=${pid}`, '-s', 'FinSanaCuentas').includes('Transporte de Supabase simulado instalado')
  }
  afirmar(instalado, 'no consta que se instalara el transporte simulado')
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
  await esperarNativo((_x, t) => t.includes('Versión de prueba'), 'la pantalla de acceso')
}

// ------------------------------------------------------------------------------------------------ CDP hacia la variante prueba
export async function conectarPrueba(ms = 30000) {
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

/** La página actual (se reemplaza por una nueva en cada sesión). */
export const S = { p: undefined }
export const cerrarPagina = () => { try { S.p?.cerrar() } catch { /* ya cerrada */ } S.p = undefined }

/**
/**
 * V8 (rediseño): una cuenta sin perfil guardado debe completar el cuestionario. Lo completa con todo activado y vista detallada, que es lo más parecido a la
 * app «sin perfil» que prueban los demás guiones. Escribe UN perfil.
 */
export async function completarPrimerUso(pagina, ms = 20000) {
  await pagina.e2e('click', 'Empezar')
  for (let i = 1; i <= 6; i++) {
    await pagina.esperarTexto(`Pregunta ${i} de 6`, ms)
    if (i === 4) for (const m of ['Deudas', 'Reserva para emergencias', 'Inversiones', 'Análisis de mi situación']) await pagina.e2e('marcar', m, true)
    if (i === 5) await pagina.e2e('marcar', 'Detallada', true)
    await pagina.e2e('click', i === 6 ? 'Revisar' : 'Siguiente')
  }
  await pagina.esperarTexto('Revisión de tu configuración', ms)
  await pagina.e2e('click', 'Confirmar')
  await pagina.esperarTexto('Registrar movimiento', ms)
}

/** Espera Inicio; si la cuenta es nueva, antes completa el cuestionario obligatorio. */
export async function esperarInicio(pagina, ms = 15000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    let t = ''
    try { t = await pagina.e2e('texto') } catch { /* la página puede estar cargando */ }
    if (t.includes('Registrar movimiento')) return
    if (t.includes('Vamos a ajustar FinSana a tu manera')) return completarPrimerUso(pagina, ms)
    await dormir(150)
  }
  await pagina.esperarTexto('Registrar movimiento', 1000) // falla con el texto actual en el mensaje
}

export async function entrarComo(correo, clave, uid) {
  await iniciarSesionPorLaPantalla(correo, clave)
  const { texto } = await esperarCuentaAbierta('la pantalla de datos con su barra nativa', 30000)
  afirmar(texto.includes(correo), 'la barra nativa debe mostrar el correo')
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(uid)}`), `la barra debe mostrar el ID técnico ${huellaCorta(uid)} de la base de esa cuenta; vista: ${texto.slice(0, 200)}`)
  afirmar(!texto.includes(uid), 'la barra nunca debe mostrar el UID')
  S.p = await conectarPrueba()
  await esperarInicio(S.p)
}

/** Rediseño: la pantalla de datos tiene una cabecera nativa con «Cuenta»; el correo, el identificador técnico y «Cerrar sesión» están en su hoja. */
export const hayCuentaAbierta = (xml) => nodos(xml).some((n) => n.class === 'android.widget.Button' && n.text === 'Cuenta')
export async function abrirCuenta() {
  await pulsarNativo('Cuenta')
  return (await esperarNativo((_x, t) => t.includes('Cerrar sesión'), 'la hoja «Cuenta»', 15000)).texto
}
/** Espera la pantalla de datos, lee la hoja «Cuenta» y la cierra. */
export async function esperarCuentaAbierta(que = 'la pantalla de datos', ms = 30000) {
  await esperarNativo((x) => hayCuentaAbierta(x), que, ms)
  const texto = await abrirCuenta()
  await pulsarNativo('Volver')
  await esperarNativo((x, t) => hayCuentaAbierta(x) && !t.includes('Cerrar sesión'), 'cerrar la hoja «Cuenta»', 15000)
  return { texto }
}
export async function pulsarCerrarSesion() {
  await abrirCuenta()
  await pulsarNativo('Cerrar sesión')
}

export async function cerrarSesionNativo() {
  await pulsarCerrarSesion()
  const { texto } = await esperarNativo((_x, t) => t.includes('Versión de prueba') && !t.includes('ID técnico de la base'), 'volver a la pantalla de acceso', 30000)
  cerrarPagina()
  return texto
}

// ------------------------------------------------------------------------------------------------ archivos de las cuentas
export const archivosDeCuentas = () => adb('shell', 'run-as', PAQ, 'ls', 'databases').split(/\r?\n/).filter((n) => n.startsWith('finsana-'))
export const hashDe = (nombre) => adb('shell', 'run-as', PAQ, 'sha256sum', `databases/${nombre}`).split(/\s+/)[0]
