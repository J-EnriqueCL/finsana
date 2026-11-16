// Respaldo y restauración en la interfaz real, con los SELECTORES DE ARCHIVO REALES del sistema (DocumentsUI) en el emulador.
// Datos ficticios; parte de `pm clear`. Deja archivos de prueba en /sdcard/Download (los borra al empezar y al terminar).
// Uso: node e2e/respaldo.mjs
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, pulsarNativo, reiniciarApp } from './cdp.mjs'

const g = new Guion('Respaldo y restauración (interfaz real + selectores del sistema, emulador)')
let p
const DESCARGAS = '/sdcard/Download'
const tmp = mkdtempSync(path.join(os.tmpdir(), 'finsana-e2e-'))

const limpiarDescargas = () => adb('shell', `rm -f ${DESCARGAS}/finsana-respaldo-*.finsana ${DESCARGAS}/basura.finsana ${DESCARGAS}/danado.finsana`)

async function irAPatrimonio(pestana) {
  for (let i = 0; i < 60; i++) { // tras una recarga la página tarda en volver a tener el menú
    try { if (await p.e2e('existe', 'Patrimonio')) break } catch { /* recargando */ }
    await dormir(250)
  }
  await p.e2e('click', 'Patrimonio')
  await p.esperarTexto('Aquí registras tus saldos')
  await p.e2e('click', pestana)
}

async function irARespaldo() {
  await p.e2e('click', 'Respaldo')
  await p.esperarTexto('Respaldo y restauración')
}

/** Abre el selector del sistema desde «Elegir archivo de respaldo…» y toca el archivo `nombre`. */
async function elegirArchivo(nombre) {
  await p.e2e('click', 'Elegir archivo de respaldo…')
  await pulsarNativo(nombre)
}

async function textoDeActivos() {
  await irAPatrimonio('Activos y reserva')
  await dormir(500)
  return p.e2e('texto')
}

try {
  await g.paso('prepara datos ficticios: un activo y un pasivo (partiendo de datos vacíos)', async () => {
    limpiarDescargas()
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await irAPatrimonio('Activos y reserva')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarCampo('Nombre')
    await p.e2e('llenar', 'Nombre', 'Caja E2E')
    await p.e2e('elegir', 'Tipo', 'LIQUIDO')
    await p.e2e('llenar', 'Valor', '1500.25')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Caja E2E')
    await p.e2e('click', 'Otros pasivos')
    await p.e2e('click', 'Nuevo pasivo')
    await p.esperarCampo('Nombre')
    await p.e2e('llenar', 'Nombre', 'Préstamo E2E')
    await p.e2e('llenar', 'Monto', '300')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Préstamo E2E')
  })

  let archivo = ''
  await g.paso('Exportar: el selector «guardar» del sistema guarda un archivo verificado y se advierte que no está cifrado', async () => {
    await irARespaldo()
    const t = await p.e2e('texto')
    afirmar(t.includes('NO está cifrado'), 'la pantalla debe advertir que el archivo no está cifrado')
    await p.e2e('click', 'Exportar respaldo')
    await pulsarNativo('SAVE')
    const fin = await p.esperarTexto('Respaldo guardado y verificado', 30000)
    afirmar(fin.includes('NO está cifrado'), 'el mensaje final repite la advertencia')
    const lista = adb('shell', `ls ${DESCARGAS}`).split(/\s+/).filter((f) => /^finsana-respaldo-\d{8}-\d{4}\.finsana$/.test(f))
    afirmar(lista.length === 1, `se esperaba exactamente un archivo de respaldo en Descargas y hay: ${JSON.stringify(lista)}`)
    archivo = lista[0]
    const cabecera = adb('shell', `head -c 160 ${DESCARGAS}/${archivo}`)
    afirmar(cabecera.startsWith('{"formato":"finsana-respaldo"'), `encabezado inesperado: ${cabecera}`)
  })

  await g.paso('cambia los datos después de respaldar: quita «Caja E2E» y agrega «Temporal»', async () => {
    await irAPatrimonio('Activos y reserva')
    await p.esperarTexto('Caja E2E') // el clic diferido no avisa si el botón aún no existe
    await p.clickSinEsperar('Eliminar')
    await pulsarNativo('Aceptar') // window.confirm nativo (DialogosWeb)
    await p.esperarSinTexto('Caja E2E')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarCampo('Nombre')
    await p.e2e('llenar', 'Nombre', 'Temporal')
    await p.e2e('elegir', 'Tipo', 'OTRO')
    await p.e2e('llenar', 'Valor', '10')
    await p.e2e('click', 'Guardar')
    const t = await p.esperarTexto('Temporal')
    afirmar(!t.includes('Caja E2E'), '«Caja E2E» debía haberse eliminado')
  })

  await g.paso('Restaurar: elige el archivo en el selector del sistema; se valida y NO cambia nada hasta confirmar', async () => {
    await irARespaldo()
    await elegirArchivo(archivo)
    const t = await p.esperarTexto('El respaldo es válido', 30000)
    afirmar(t.includes('Reemplazar mis datos con este respaldo') && t.includes('Ahora en la app') && t.includes('En el respaldo'), 'debe mostrar la comparación y el botón de reemplazo')
    afirmar(t.includes('datos v4'), 'debe indicar la versión de los datos')
    // Todavía no se tocó nada.
    const activos = await textoDeActivos()
    afirmar(activos.includes('Temporal') && !activos.includes('Caja E2E'), 'antes de confirmar los datos siguen como estaban')
  })

  await g.paso('«Cancelar» descarta lo validado sin tocar los datos', async () => {
    await irARespaldo()
    // La pantalla se reinicia al navegar: el estado nativo sigue VALIDADO y vuelve a mostrarse.
    const t = await p.esperarTexto('El respaldo es válido')
    afirmar(t.includes('Cancelar'), 'debe poder cancelarse')
    await p.e2e('click', 'Cancelar')
    await p.esperarSinTexto('El respaldo es válido')
    const activos = await textoDeActivos()
    afirmar(activos.includes('Temporal') && !activos.includes('Caja E2E'), 'cancelar no cambia los datos')
  })

  await g.paso('confirmar con el diálogo nativo reemplaza TODO: vuelve «Caja E2E» y desaparece «Temporal»', async () => {
    await irARespaldo()
    await elegirArchivo(archivo)
    await p.esperarTexto('El respaldo es válido', 30000)
    await p.clickSinEsperar('Reemplazar mis datos con este respaldo')
    await pulsarNativo('Aceptar') // window.confirm nativo (DialogosWeb)
    await p.esperarTexto('Datos restaurados', 30000)
    await p.e2e('click', 'Recargar')
    await dormir(2500) // la página se recarga (cancela el estado y hace location.reload)
    // La ruta (#/respaldo) se conserva al recargar; el estado del respaldo queda en blanco.
    await p.esperarTexto('Respaldo y restauración', 30000)
    afirmar(!(await p.e2e('texto')).includes('Datos restaurados'), 'tras recargar no debe repetirse el aviso de restauración')
    const activos = await textoDeActivos()
    afirmar(activos.includes('Caja E2E') && activos.includes('1,500.25') && !activos.includes('Temporal'), 'los datos deben ser exactamente los del respaldo')
    await p.e2e('click', 'Otros pasivos')
    await p.esperarTexto('Préstamo E2E')
  })

  await g.paso('un archivo que no es un respaldo se rechaza con un mensaje claro y no cambia nada', async () => {
    adb('shell', `echo "esto no es un respaldo" > ${DESCARGAS}/basura.finsana`)
    await irARespaldo()
    await elegirArchivo('basura.finsana')
    const t = await p.esperarTexto('No se cambió nada', 30000)
    afirmar(t.includes('no es un respaldo de FinSana'), `mensaje inesperado: ${t.slice(0, 300)}`)
    const activos = await textoDeActivos()
    afirmar(activos.includes('Caja E2E'), 'los datos siguen intactos')
  })

  await g.paso('un respaldo con un byte alterado se rechaza (la huella no coincide)', async () => {
    const local = path.join(tmp, 'original.finsana')
    execFileSync(process.env.ADB ?? path.join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe'), ['-s', process.env.DISPOSITIVO ?? 'emulator-5554', 'pull', `${DESCARGAS}/${archivo}`, local])
    const bytes = readFileSync(local)
    bytes[bytes.length - 40] ^= 0x01
    const alterado = path.join(tmp, 'danado.finsana')
    writeFileSync(alterado, bytes)
    execFileSync(process.env.ADB ?? path.join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe'), ['-s', process.env.DISPOSITIVO ?? 'emulator-5554', 'push', alterado, `${DESCARGAS}/danado.finsana`])
    await irARespaldo()
    await elegirArchivo('danado.finsana')
    const t = await p.esperarTexto('No se cambió nada', 30000)
    afirmar(t.includes('huella'), `mensaje inesperado: ${t.slice(0, 300)}`)
  })

  await g.paso('cerrar el selector sin elegir nada deja todo como estaba', async () => {
    await irARespaldo()
    await p.e2e('click', 'Elegir archivo de respaldo…')
    await dormir(1500)
    adb('shell', 'input', 'keyevent', '4') // atrás: cancela el selector
    const t = await p.esperarTexto('No se eligió ningún archivo', 30000)
    afirmar(t.includes('No se cambió nada'), 'debe decir que no se cambió nada')
  })

  await g.paso('los datos restaurados sobreviven a cerrar y volver a abrir la app', async () => {
    p.cerrar()
    reiniciarApp({ limpiarDatos: false })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    const activos = await textoDeActivos()
    afirmar(activos.includes('Caja E2E') && !activos.includes('Temporal'), 'tras reiniciar siguen los datos del respaldo')
  })
} finally {
  const ok = g.resumen()
  try { limpiarDescargas() } catch { /* el emulador puede no estar disponible */ }
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
