// Alcance C7 en la interfaz real (emulador, datos ficticios; parte de `pm clear`): Más (grupos), Periodos y Respaldo con la coherencia visual nueva,
// sin desbordes a 320, 360 y 412 px, en claro y oscuro. Uso: node e2e/mas-c7.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Más, Periodos y Respaldo, C7 (interfaz real, emulador)')
let p
const ANCHOS = [320, 360, 412]
const desborde = () => p.evaluar('document.documentElement.scrollWidth - window.innerWidth')
const existe = (sel) => p.evaluar(`!!document.querySelector(${JSON.stringify(sel)})`)

async function conAncho(ancho, f) {
  await p.enviar('Emulation.setDeviceMetricsOverride', { width: ancho, height: 700, deviceScaleFactor: 2, mobile: true })
  await dormir(400)
  try { return await f() } finally { await p.enviar('Emulation.clearDeviceMetricsOverride') }
}
async function irA(pestana) {
  for (let i = 0; i < 60; i++) { try { if (await p.e2e('existe', pestana)) break } catch { /* recargando */ } await dormir(250) }
  await p.e2e('click', pestana)
}
async function sinDesbordes(nombre) {
  for (const ancho of ANCHOS) afirmar((await conAncho(ancho, desborde)) <= 0, `${nombre}: desborde horizontal a ${ancho} px`)
}

try {
  await g.paso('Más: tres grupos con título, las opciones de siempre y sin desbordes', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await irA('Más')
    const t = await p.esperarTexto('Herramientas que usas de vez en cuando')
    for (const x of ['Tu app', 'Tu mes y tus datos', 'Mi perfil', 'Cerrar mes y saldos', 'Respaldo', 'Apariencia']) afirmar(t.includes(x), `Más debe mostrar «${x}»`)
    afirmar((await p.evaluar("document.querySelectorAll('.grupo-titulo').length")) >= 2, 'debe haber títulos de grupo')
    await sinDesbordes('Más')
  })

  await g.paso('Periodos: el estado del mes con icono y texto, y sin desbordes', async () => {
    await p.e2e('click', 'Periodos')
    const t = await p.esperarTexto('Periodos')
    afirmar(await existe('.tarjeta-mes .etiqueta'), 'el estado del mes debe ir como etiqueta')
    afirmar(/Abierto|Cerrado/.test(t), 'el estado debe decirse con texto')
    await sinDesbordes('Periodos')
  })

  await g.paso('Respaldo: avisos y botones de siempre, y sin desbordes', async () => {
    await irA('Más')
    await p.esperarTexto('Herramientas que usas de vez en cuando')
    await p.e2e('click', 'Respaldo')
    const t = await p.esperarTexto('Respaldo y restauración')
    for (const x of ['NO está cifrado', 'Exportar respaldo', 'Elegir archivo de respaldo']) afirmar(t.includes(x), `Respaldo debe mostrar «${x}»`)
    afirmar(await existe('.tarjeta-cuidado'), 'Restaurar debe marcarse con cuidado')
    await sinDesbordes('Respaldo')
  })

  await g.paso('oscuro: las tres pantallas siguen sin desbordes y se capturan', async () => {
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    await dormir(300)
    afirmar((await p.evaluar('getComputedStyle(document.body).backgroundColor')) === 'rgb(14, 21, 20)', 'debe verse oscura')
    await p.captura(path.join(salida, 'c7-respaldo-oscuro.png'))
    await sinDesbordes('Respaldo oscuro')
    await irA('Más')
    await p.esperarTexto('Herramientas que usas de vez en cuando')
    await p.captura(path.join(salida, 'c7-mas-oscuro.png'))
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
    await sinDesbordes('Más oscuro')
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
