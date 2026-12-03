// Restaura un respaldo v3 REAL (generado por la versión anterior de la app) con la app actual (esquema 5), sobre una base que ya tiene
// un perfil guardado. Usa el selector de archivos real y documenta el contenido de la base (leída con node:sqlite) antes y después.
// Uso: node e2e/restaurar-v3.mjs <ruta-del-respaldo-v3.finsana> [carpeta-de-capturas]
import { execFileSync } from 'node:child_process'
import { mkdtempSync, writeFileSync } from 'node:fs'
import { DatabaseSync } from 'node:sqlite'
import os from 'node:os'
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, pulsarNativo, reiniciarApp } from './cdp.mjs'

const origen = process.argv[2]
const salida = process.argv[3] ?? '.'
if (!origen) throw new Error('Falta la ruta del respaldo v3')
const NOMBRE = 'respaldo-v3-previo.finsana'
const DESCARGAS = '/sdcard/Download'
const ADB = process.env.ADB ?? path.join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe')
const DISP = process.env.DISPOSITIVO ?? 'emulator-5554'
const tmp = mkdtempSync(path.join(os.tmpdir(), 'finsana-v3-'))
const g = new Guion('Restaurar un respaldo v3 real sobre una base con perfil (emulador)')
let p

const TABLAS = ['usuario', 'deuda', 'activo', 'pasivo', 'registro_mensual', 'saldo_periodo', 'movimiento', 'analisis_financiero', 'recomendacion', 'perfil_financiero', 'uso_sugerencia']

/** Copia la base de la app (con su WAL) y cuenta las filas de cada tabla. */
function fotografia(etiqueta) {
  const dir = mkdtempSync(path.join(tmp, etiqueta + '-'))
  for (const ext of ['', '-wal', '-shm']) {
    try {
      const bytes = execFileSync(ADB, ['-s', DISP, 'exec-out', 'run-as', 'com.finsana.app', 'cat', `databases/finsana.db${ext}`], { maxBuffer: 64 * 1024 * 1024 })
      if (bytes.length) writeFileSync(path.join(dir, `finsana.db${ext}`), bytes)
    } catch { /* sin -wal o -shm */ }
  }
  const bd = new DatabaseSync(path.join(dir, 'finsana.db'), { readOnly: true })
  const conteos = Object.fromEntries(TABLAS.map((t) => [t, bd.prepare(`SELECT count(*) AS n FROM ${t}`).get().n]))
  const detalle = {
    version: bd.prepare('PRAGMA user_version').get().user_version,
    deudas: bd.prepare('SELECT nombre, saldo_actual FROM deuda ORDER BY id').all().map((r) => `${r.nombre} (${r.saldo_actual})`),
    activos: bd.prepare('SELECT nombre, valor, es_reserva_emergencia AS reserva FROM activo ORDER BY id').all().map((r) => `${r.nombre} ${r.valor}${r.reserva ? ' [reserva]' : ''}`),
    pasivos: bd.prepare('SELECT nombre, monto FROM pasivo ORDER BY id').all().map((r) => `${r.nombre} ${r.monto}`),
    periodos: bd.prepare('SELECT periodo, estado FROM registro_mensual ORDER BY periodo').all().map((r) => `${r.periodo} ${r.estado}`),
    analisis: bd.prepare('SELECT periodo, salud_puntaje, salud_nivel, riesgo_nivel FROM analisis_financiero ORDER BY id').all().map((r) => `${r.periodo} salud=${r.salud_puntaje} ${r.salud_nivel} riesgo=${r.riesgo_nivel}`),
    perfil: bd.prepare('SELECT enfoque, vista, explicacion, mod_deudas, mod_reserva, mod_inversiones, mod_analisis FROM perfil_financiero').all().map((r) => JSON.stringify(r)),
    usuarios: bd.prepare('SELECT id, nombre FROM usuario').all().map((r) => `${r.id}:${r.nombre}`),
  }
  bd.close()
  console.log(`\n[${etiqueta}] ${JSON.stringify({ conteos, detalle }, null, 1)}`)
  return { conteos, detalle }
}

try {
  let antes
  await g.paso('base con perfil (esquema actual) y un dato propio que debe desaparecer', async () => {
    adb('shell', `rm -f ${DESCARGAS}/${NOMBRE}`)
    execFileSync(ADB, ['-s', DISP, 'push', origen, `${DESCARGAS}/${NOMBRE}`])
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await p.e2e('click', 'Mis cuentas')
    await p.e2e('click', 'Activos y reserva')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarCampo('Nombre')
    await p.e2e('llenar', 'Nombre', 'Dato propio')
    await p.e2e('elegir', 'Tipo', 'LIQUIDO')
    await p.e2e('llenar', 'Valor', '777')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Dato propio')
    await p.e2e('click', 'Más')
    await p.esperarTexto('Mi perfil')
    await p.e2e('clickContiene', 'Mi perfil')
    await p.esperarCampo('Enfoque')
    await p.e2e('elegir', 'Enfoque', 'AHORRO')
    await p.e2e('marcar', 'Sencilla', true)
    await p.e2e('marcar', 'Inversiones', true)
    await p.e2e('click', 'Guardar perfil')
    await p.esperarTexto('Perfil guardado.')
    antes = fotografia('ANTES')
    afirmar(antes.conteos.perfil_financiero === 1 && antes.detalle.version === 5, 'debía haber un perfil en un esquema 5')
  })

  await g.paso('al elegir el archivo v3, ANTES de confirmar, la pantalla avisa que el perfil actual se quitará', async () => {
    await p.e2e('click', 'Volver')
    await p.e2e('clickContiene', 'Respaldo')
    await p.esperarTexto('Respaldo y restauración')
    await p.e2e('click', 'Elegir archivo de respaldo…')
    await pulsarNativo(NOMBRE)
    const t = await p.esperarTexto('El respaldo es válido', 30000)
    console.log('\n[PANTALLA DE VALIDACIÓN]\n' + t.slice(t.indexOf('El respaldo es válido'), t.indexOf('El respaldo es válido') + 900))
    afirmar(t.includes('datos v3'), 'debe mostrar que el respaldo es de datos v3')
    afirmar(t.includes('Este respaldo no incluye tu perfil. Al restaurarlo, se quitará tu perfil actual.'), 'falta el aviso de que el perfil se quitará')
    afirmar(!t.includes('Este respaldo reemplazará tus datos actuales.'), 'no debe mostrar el texto de «sin perfil» si hay perfil')
    afirmar(t.indexOf('se quitará tu perfil actual') < t.indexOf('Reemplazar mis datos con este respaldo'), 'el aviso debe estar ANTES del botón de confirmar')
    const ahora = fotografia('SIN CAMBIOS TRAS VALIDAR')
    afirmar(JSON.stringify(ahora) === JSON.stringify(antes), 'validar no debe cambiar nada')
    await p.captura(path.join(salida, 'v3-validacion.png'))
  })

  let despues
  await g.paso('confirmar (diálogo nativo) restaura todo', async () => {
    await p.clickSinEsperar('Reemplazar mis datos con este respaldo')
    await pulsarNativo('Aceptar')
    await p.esperarTexto('Datos restaurados', 30000)
    despues = fotografia('DESPUÉS')
  })

  await g.paso('comprobación: datos del respaldo completos, perfil quitado, esquema 5, comportamiento actual', async () => {
    const c = despues.conteos
    afirmar(despues.detalle.version === 5, 'la base debe seguir en el esquema 5')
    afirmar(c.perfil_financiero === 0, 'el perfil debía quitarse')
    afirmar(!despues.detalle.activos.some((a) => a.startsWith('Dato propio')), 'el dato propio debía desaparecer')
    afirmar(c.deuda === 1 && c.activo === 2 && c.pasivo === 1 && c.movimiento === 4 && c.registro_mensual >= 2 && c.saldo_periodo === 1 && c.analisis_financiero === 1 && c.recomendacion >= 1, 'faltan datos del respaldo')
    await p.e2e('click', 'Recargar')
    await dormir(2500)
    await p.esperarTexto('Respaldo y restauración', 30000)
    await p.e2e('click', 'Más')
    await p.esperarTexto('Mi perfil')
    let t = await p.e2e('texto')
    afirmar(t.includes('Análisis de mi situación') && !t.includes('No disponible'), 'sin perfil el análisis debe estar disponible')
    await p.e2e('clickContiene', 'Mi perfil')
    await p.esperarTexto('Todavía no has guardado un perfil')
    await p.captura(path.join(salida, 'v3-despues-sin-perfil.png'))
  })
  await g.paso('sin perfil guardado, el mismo respaldo v3 avisa solo que reemplazará los datos actuales', async () => {
    await p.e2e('click', 'Más')
    await p.esperarTexto('Mi perfil')
    await p.e2e('clickContiene', 'Respaldo')
    await p.esperarTexto('Respaldo y restauración')
    await p.e2e('click', 'Elegir archivo de respaldo…')
    await pulsarNativo(NOMBRE)
    const t = await p.esperarTexto('El respaldo es válido', 30000)
    afirmar(t.includes('Este respaldo reemplazará tus datos actuales.'), 'falta el aviso para quien no tiene perfil')
    afirmar(!t.includes('se quitará tu perfil'), 'no debe hablar de quitar un perfil que no existe')
    await p.captura(path.join(salida, 'v3-validacion-sin-perfil.png'))
    await p.e2e('click', 'Cancelar')
  })
} finally {
  try { adb('shell', `rm -f ${DESCARGAS}/${NOMBRE}`) } catch { /* emulador no disponible */ }
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
