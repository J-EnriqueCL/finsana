// Respaldo en la variante `prueba` (docs/plan-rediseño-visual.md §13) en el EMULADOR, con Supabase SIMULADO y los selectores de archivo REALES del
// sistema: sin segundo acceso, con «Volver», exportar, restaurar con confirmación, cancelar, y restaurar en OTRA cuenta sin cambiar de dueño la base.
// Cuentas NUEVAS en cada ejecución (no se borra ninguna base). Los archivos que exporta se borran de Descargas al terminar.
// Uso: node e2e/respaldo-prueba.mjs [carpeta-de-capturas]
import { Guion, afirmar, dormir, pulsarNativo as pulsarSistema } from './cdp.mjs'
import { S, adb, cerrarPagina, cerrarSesionNativo, conectarPrueba, dump, esperarNativo, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, textos, uidDeSimulado, esperarCuentaAbierta, hayCuentaAbierta , completarPrimerUso } from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const DESCARGAS = '/sdcard/Download'
const NOMBRE = /^finsana-respaldo-\d{8}-\d{4}( \(\d+\))?\.finsana$/
const g = new Guion('Respaldo en la variante prueba (interfaz real, selectores del sistema, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const cuenta = (prefijo, k) => ({ correo: `${prefijo}${n + 75 + k}@ejemplo.test`, clave: 'clave-ficticia-' + (prefijo === 'ana' ? 'A' : 'B'), uid: uidDeSimulado(prefijo, n + 75 + k) })
const ANA = cuenta('ana', 0)
const BETO = cuenta('beto', 0)
const p = () => S.p
const enDescargas = () => adb('shell', `ls ${DESCARGAS}`).split(/\r?\n/).map((x) => x.trim()).filter((x) => NOMBRE.test(x))
const previos = new Set(enDescargas())
let archivo = ''

const captura = async (nombre) => { if (!SALIDA) return; await dormir(500); await p().captura(`${SALIDA}/${nombre}.png`) }
const pedir = (metodo, url, cuerpo = null) =>
  p().evaluar(`new Promise((resolver) => {
    const puente = window.finsanaNativo, id = 'e2e' + Math.random().toString(36).slice(2, 10), previo = puente.onmessage
    const cortar = setTimeout(() => { puente.onmessage = previo; resolver({ estado: 'timeout' }) }, 15000)
    puente.onmessage = (e) => { const s = JSON.parse(e.data); if (s.id === id) { clearTimeout(cortar); puente.onmessage = previo; resolver({ estado: s.estado, cuerpo: s.cuerpo }) } else if (previo) previo(e) }
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify('/api/v1' + url)}, cuerpo: ${JSON.stringify(cuerpo === null ? null : JSON.stringify(cuerpo))} }))
  })`)
const activos = async () => { const r = await pedir('GET', '/activos'); afirmar(r.estado === 200, 'GET /activos ' + r.estado); return JSON.parse(r.cuerpo).map((a) => a.nombre).sort().join(', ') }
const nuevoActivo = async (nombre) => { const r = await pedir('POST', '/activos', { nombre, tipo: 'LIQUIDO', valor: '500.00' }); afirmar(r.estado === 201, `crear activo ${r.estado}: ${r.cuerpo}`) }
const sinAccesoWeb = async () => {
  const h = await p().evaluar("({ clave: !!document.querySelector('input[type=password]'), texto: document.body.innerText })")
  afirmar(!h.clave && !h.texto.includes('Iniciar sesión') && !h.texto.includes('Crear una cuenta'), 'apareció el acceso web: ' + h.texto.slice(0, 200))
}
const sigueDentro = () => afirmar(hayCuentaAbierta(dump()), 'la pantalla de datos debía seguir abierta, sin pedir acceso')

async function entrar(c, primeraVez) {
  await iniciarSesionPorLaPantalla(c.correo, c.clave)
  const { texto } = await esperarCuentaAbierta('la pantalla de datos', 30000)
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(c.uid)}`), 'el ID técnico debe ser el de esta cuenta')
  S.p = await conectarPrueba()
  if (primeraVez) {
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
    await completarPrimerUso(p())
  }
  await p().esperarTexto('Registrar movimiento', 20000)
}
async function salir() { cerrarPagina(); await cerrarSesionNativo() }
async function irARespaldo() {
  await p().e2e('click', 'Más')
  await p().esperarTexto('Herramientas que usas de vez en cuando')
  await p().e2e('clickContiene', 'Respaldo')
  await p().esperarTexto('Respaldo y restauración')
}
async function restaurar(nombre) {
  await p().e2e('click', 'Elegir archivo de respaldo…')
  await pulsarSistema(nombre)
  await p().esperarTexto('El respaldo es válido', 30000)
}

try {
  await g.paso('Ana (cuenta nueva) tiene un activo; «Más» ofrece «Respaldo» y se abre sin pedir acceso, con «Volver» arriba y el aviso de otra cuenta', async () => {
    await prepararTransporteSimulado()
    await entrar(ANA, true)
    await nuevoActivo('Caja Ana')
    await irARespaldo()
    await sinAccesoWeb()
    sigueDentro()
    const t = await p().e2e('texto')
    afirmar(t.includes('NO está cifrado') && t.includes('aunque venga de otra cuenta'), 'faltan las advertencias')
    await captura('respaldo-prueba')
    await p().e2e('click', 'Volver')
    await p().esperarTexto('Herramientas que usas de vez en cuando')
    afirmar((await p().evaluar('location.hash')) === '#/mas', '«Volver» debía regresar a «Más»')
  })

  await g.paso('cancelar el selector del sistema no pide acceso ni cambia nada', async () => {
    await irARespaldo()
    await p().e2e('click', 'Exportar respaldo')
    await esperarNativo((x) => x.includes('documentsui'), 'el selector del sistema', 20000)
    for (let i = 0; i < 4 && dump().includes('documentsui'); i++) { adb('shell', 'input', 'keyevent', '4'); await dormir(1200) }
    await p().esperarTexto('Estado', 20000)
    await sinAccesoWeb()
    sigueDentro()
    afirmar((await activos()) === 'Caja Ana', 'los datos no debían cambiar')
  })

  await g.paso('exportar guarda un archivo verificado y la sesión sigue abierta', async () => {
    const antes = new Set(enDescargas())
    await p().e2e('click', 'Exportar respaldo')
    await pulsarSistema('SAVE')
    await p().esperarTexto('Respaldo guardado y verificado', 30000)
    const nuevos = enDescargas().filter((f) => !antes.has(f))
    afirmar(nuevos.length === 1, 'se esperaba un archivo nuevo: ' + JSON.stringify(nuevos))
    archivo = nuevos[0]
    await sinAccesoWeb()
    sigueDentro()
  })

  await g.paso('restaurar: valida sin tocar nada, confirma con el diálogo nativo y deja los datos del archivo', async () => {
    await nuevoActivo('Temporal')
    await restaurar(archivo)
    afirmar((await activos()) === 'Caja Ana, Temporal', 'validar no debe cambiar nada')
    await p().clickSinEsperar('Reemplazar mis datos con este respaldo')
    await pulsarSistema('Aceptar')
    await p().esperarTexto('Datos restaurados', 30000)
    afirmar((await activos()) === 'Caja Ana', 'tras restaurar: ' + (await activos()))
    await p().e2e('click', 'Recargar')
    await dormir(2500)
    // El archivo trae el perfil (el cuestionario es obligatorio antes de poder exportar): al recargar no se exige nada y se sigue en «Respaldo».
    await p().esperarTexto('Respaldo y restauración', 30000)
    afirmar(!(await p().e2e('texto')).includes('Vamos a ajustar FinSana a tu manera'), 'con el perfil restaurado no se vuelve a pedir el cuestionario')
    await sinAccesoWeb()
    sigueDentro()
    afirmar((await activos()) === 'Caja Ana', 'los datos restaurados siguen tras recargar')
  })

  await g.paso('Beto (otra cuenta) restaura el archivo de Ana: se le advierte; la base sigue siendo suya y la de Ana no cambia', async () => {
    await salir()
    await entrar(BETO, true)
    await nuevoActivo('Caja Beto')
    await irARespaldo()
    await restaurar(archivo)
    afirmar((await p().e2e('texto')).includes('aunque venga de otra cuenta'), 'falta la advertencia de otra cuenta')
    await captura('respaldo-prueba-otra-cuenta')
    await p().clickSinEsperar('Reemplazar mis datos con este respaldo')
    await pulsarSistema('Aceptar')
    await p().esperarTexto('Datos restaurados', 30000)
    afirmar((await activos()) === 'Caja Ana', 'Beto debía quedar con los datos del archivo')
    await salir()
    await entrar(BETO, false) // ya tiene perfil; reabrir exige que la marca de propiedad de su base siga siendo la suya
    afirmar((await activos()) === 'Caja Ana', 'Beto conserva lo restaurado')
    await salir()
    await entrar(ANA, false)
    afirmar((await activos()) === 'Caja Ana', 'los datos de Ana no debían cambiar')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { for (const f of enDescargas().filter((x) => !previos.has(x))) adb('shell', `rm -f "${DESCARGAS}/${f}"`) } catch { /* emulador no disponible */ }
  try { await cerrarSesionNativo() } catch { /* sin sesión abierta */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
