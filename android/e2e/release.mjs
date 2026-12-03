// Prueba de humo del APK RELEASE instalado en el emulador: se maneja SOLO con accesibilidad (uiautomator + toques), porque la versión release
// no es depurable (no hay CDP). Comprueba que arranca, que NO es depurable, que funciona sin red y que conserva los datos del build anterior
// (misma firma). Requiere que la app tenga datos (por ejemplo, tras `node e2e/respaldo.mjs`: el activo «Caja E2E»).
// Uso: node e2e/release.mjs [carpeta-de-capturas]
import { execFileSync } from 'node:child_process'
import { writeFileSync } from 'node:fs'
import path from 'node:path'
import { Guion, PAQUETE, adb, afirmar, centroNativo, dormir, pulsarNativo } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('APK release (sin depuración, sin red)')

async function esperarNativo(texto, intentos = 60) {
  for (let i = 0; i < intentos; i++) {
    if (centroNativo(texto)) return
    await dormir(400)
  }
  throw new Error(`No apareció «${texto}» en pantalla`)
}

/** Alto de la pantalla en px. */
const altoDePantalla = () => Number([...adb('shell', 'wm', 'size').matchAll(/(\d+)x(\d+)/g)].pop()[2])

/**
 * Centro de un elemento nativo con ese texto SOLO si se ve de verdad: lo que queda fuera de la pantalla aparece en el árbol con altura cero (o bajo la barra
 * inferior). Devuelve `null` si no está a la vista.
 */
function centroVisible(texto) {
  try {
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui-finsana.xml')
    const xml = adb('shell', 'cat', '/sdcard/ui-finsana.xml')
    const nodos = [...xml.matchAll(/<node[^>]*text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/g)]
    const m = nodos.find((x) => x[1] === texto && Number(x[5]) - Number(x[3]) >= 20 && (Number(x[3]) + Number(x[5])) / 2 < altoDePantalla() * 0.82)
    return m ? [Math.round((Number(m[2]) + Number(m[4])) / 2), Math.round((Number(m[3]) + Number(m[5])) / 2)] : null
  } catch {
    return null // uiautomator falla a veces mientras la pantalla anima: quien llama reintenta
  }
}

/** Desplaza la pantalla hacia abajo hasta que el elemento se vea (las donas de «Mis cuentas» dejan las pestañas y la lista por debajo). */
async function buscarDesplazando(texto, intentos = 14) {
  const alto = altoDePantalla()
  for (let i = 0; i < intentos; i++) {
    const c = centroVisible(texto)
    if (c) return c
    await dormir(500)
    if (i > 0) adb('shell', 'input', 'swipe', '540', String(Math.round(alto * 0.7)), '540', String(Math.round(alto * 0.4)), '400')
    await dormir(700)
  }
  throw new Error(`No apareció a la vista «${texto}» tras desplazar`)
}

async function pulsarDesplazando(texto) {
  const c = await buscarDesplazando(texto)
  adb('shell', 'input', 'tap', String(c[0]), String(c[1]))
}

try {
  await g.paso('el paquete instalado NO es depurable y no pide permisos', async () => {
    const info = adb('shell', 'dumpsys', 'package', PAQUETE)
    const flags = info.split('\n').find((l) => /^\s*flags=/.test(l)) ?? ''
    afirmar(!/DEBUGGABLE/.test(flags), `la app instalada es depurable: ${flags}`)
    const permisos = info.split('\n').filter((l) => /android\.permission\./.test(l) && /granted=/.test(l) && !/protectionLevel/.test(l))
    afirmar(!permisos.some((l) => /INTERNET|STORAGE|NETWORK/.test(l)), `permisos inesperados: ${permisos.join(' | ')}`)
  })

  await g.paso('sin red: apaga Wi-Fi y datos móviles y arranca la app', async () => {
    adb('shell', 'svc', 'wifi', 'disable')
    adb('shell', 'svc', 'data', 'disable')
    adb('shell', 'am', 'force-stop', PAQUETE)
    adb('shell', 'am', 'start', '-n', `${PAQUETE}/${PAQUETE}.MainActivity`)
    await esperarNativo('Inicio')
    await esperarNativo('Mis cuentas')
  })

  await g.paso('no hay puerto de depuración de la WebView (CDP) abierto', async () => {
    await dormir(1500)
    // El puerto lleva el número de proceso: se mira solo el de ESTA app (en el emulador puede haber otras apps depurables en marcha).
    const pid = adb('shell', 'pidof', PAQUETE).trim().split(/\s+/)[0]
    afirmar(/^\d+$/.test(pid), 'la app debía estar en ejecución para comprobar su puerto')
    const sockets = adb('shell', 'cat', '/proc/net/unix')
    afirmar(!new RegExp(`webview_devtools_remote_${pid}(?!\\d)`).test(sockets), 'la WebView expone depuración en la versión release')
  })

  await g.paso('conserva los datos del build anterior (misma firma): Patrimonio → Activos y reserva muestra «Caja E2E»', async () => {
    await pulsarNativo('Mis cuentas')
    await pulsarDesplazando('Activos y reserva')
    await buscarDesplazando('Caja E2E (Líquido)')
    afirmar(centroNativo('1,500.25') !== null, 'debía verse el valor 1,500.25')
  })

  await g.paso('la pantalla de Respaldo está disponible y advierte que el archivo no está cifrado', async () => {
    await pulsarNativo('Más')
    await pulsarNativo('Respaldo')
    await esperarNativo('Respaldo y restauración')
    await esperarNativo('Exportar respaldo')
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui-finsana.xml')
    const xml = adb('shell', 'cat', '/sdcard/ui-finsana.xml')
    afirmar(xml.includes('NO está cifrado'), 'falta la advertencia de que el archivo no está cifrado')
  })

  await g.paso('captura de pantalla', async () => {
    const adbRuta = process.env.ADB ?? path.join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe')
    const png = execFileSync(adbRuta, ['-s', process.env.DISPOSITIVO ?? 'emulator-5554', 'exec-out', 'screencap', '-p'], { maxBuffer: 64 * 1024 * 1024 })
    writeFileSync(path.join(salida, 'release-respaldo.png'), png)
  })
} finally {
  const ok = g.resumen()
  try {
    adb('shell', 'svc', 'wifi', 'enable')
    adb('shell', 'svc', 'data', 'enable')
  } catch { /* el emulador puede no estar disponible */ }
  process.exit(ok ? 0 : 1)
}
