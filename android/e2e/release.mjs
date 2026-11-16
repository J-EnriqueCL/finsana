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
    const sockets = adb('shell', 'cat', '/proc/net/unix')
    afirmar(!/webview_devtools_remote/.test(sockets), 'la WebView expone depuración en la versión release')
  })

  await g.paso('conserva los datos del build anterior (misma firma): Patrimonio → Activos y reserva muestra «Caja E2E»', async () => {
    await pulsarNativo('Mis cuentas')
    await esperarNativo('Activos y reserva')
    await pulsarNativo('Activos y reserva')
    await esperarNativo('Caja E2E (Líquido)')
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
