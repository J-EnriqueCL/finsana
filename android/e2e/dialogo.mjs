// Comprueba que window.confirm abre un diálogo NATIVO y que sus botones devuelven true/false a la página.
import { adb, afirmar, conectar, dormir, Guion, reiniciarApp } from './cdp.mjs'

const g = new Guion('Diálogo nativo de confirmación (emulador)')
let p

/** Busca un botón por texto en la jerarquía de UI del dispositivo y devuelve su centro. */
function centroDe(texto) {
  adb('shell', 'uiautomator', 'dump', '/sdcard/ui-finsana.xml')
  const xml = adb('shell', 'cat', '/sdcard/ui-finsana.xml')
  adb('shell', 'rm', '/sdcard/ui-finsana.xml')
  const m = [...xml.matchAll(/<node[^>]*text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/g)].find((x) => x[1] === texto)
  if (!m) return null
  return [Math.round((Number(m[2]) + Number(m[4])) / 2), Math.round((Number(m[3]) + Number(m[5])) / 2)]
}

async function dispararYPulsar(boton) {
  await p.evaluar(`window.__r = undefined; setTimeout(() => { window.__r = window.confirm('¿Eliminar el activo «Prueba»?') }, 0); 1`)
  let c = null
  for (let i = 0; i < 40 && !c; i++) {
    await dormir(250)
    c = centroDe(boton)
  }
  afirmar(c, `no apareció el botón nativo «${boton}»`)
  adb('shell', 'input', 'tap', String(c[0]), String(c[1]))
  for (let i = 0; i < 40; i++) {
    await dormir(250)
    const r = await p.evaluar('window.__r')
    if (r !== undefined) return r
  }
  throw new Error('confirm() no devolvió ningún valor')
}

try {
  await g.paso('abre la app', async () => {
    reiniciarApp({ limpiarDatos: false })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
  })
  await g.paso('«Aceptar» del diálogo nativo hace que confirm() devuelva true', async () => {
    afirmar((await dispararYPulsar('Aceptar')) === true, 'confirm() no devolvió true')
  })
  await g.paso('«Cancelar» del diálogo nativo hace que confirm() devuelva false', async () => {
    afirmar((await dispararYPulsar('Cancelar')) === false, 'confirm() no devolvió false')
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
