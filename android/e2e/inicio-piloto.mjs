// Piloto del alcance C en la interfaz real (emulador, datos ficticios; parte de `pm clear`): Inicio con jerarquía, tendencia de los últimos meses con
// su tabla de cifras, sin estado de salud cuando no hay análisis, sin desbordes, y la elección de apariencia (sistema, claro, oscuro) con los colores
// de las gráficas siguiendo al tema. Uso: node e2e/inicio-piloto.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, pulsarNativo, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Inicio, piloto del alcance C (interfaz real, emulador)')
let p

const hoy = new Date().toLocaleDateString('en-CA', { timeZone: 'America/Mazatlan' })
const [A, M] = hoy.split('-').map(Number)
const fechaDeHaceMeses = (n) => new Date(Date.UTC(A, M - 1 - n, 15)).toISOString().slice(0, 10)
const ANCHOS = [320, 360, 412]
const desborde = () => p.evaluar('document.documentElement.scrollWidth - window.innerWidth')

async function conAncho(ancho, f) {
  await p.enviar('Emulation.setDeviceMetricsOverride', { width: ancho, height: 700, deviceScaleFactor: 2, mobile: true })
  await dormir(400)
  try {
    return await f()
  } finally {
    await p.enviar('Emulation.clearDeviceMetricsOverride')
  }
}

async function registrar({ tipo, monto, categoria, fecha }) {
  await p.e2e('click', 'Registrar movimiento')
  await p.esperarCampo('Monto')
  await p.e2e('elegir', 'Tipo', tipo)
  await p.e2e('llenar', 'Monto', monto)
  if (fecha) await p.e2e('llenar', 'Fecha', fecha)
  await p.e2e('elegir', 'Categoría', categoria)
  await p.e2e('click', 'Guardar')
  for (let i = 0; i < 60 && (await p.evaluar("!!document.querySelector('.hoja')")); i++) await dormir(200)
}

const fondo = () => p.evaluar('getComputedStyle(document.body).backgroundColor')
const temaAttr = () => p.evaluar("document.documentElement.getAttribute('data-tema')")
async function elegirTema(valor) {
  await p.evaluar(`document.querySelector('input[name=tema][value=${valor}]').click(); 1`)
  await dormir(400)
}
const arriba = (sel) => p.evaluar(`(() => { const e = document.querySelector(${JSON.stringify(sel)}); return e ? Math.round(e.getBoundingClientRect().top + window.scrollY) : -1 })()`)

try {
  await g.paso('sin movimientos: estado vacío, sin tendencia ni estado de salud', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    const t = await p.esperarTexto('Aún no registraste nada en')
    afirmar(!t.includes('Últimos meses') && !t.includes('Tu último análisis'), 'sin movimientos no debe haber tendencia ni salud')
    afirmar(!(await p.evaluar("!!document.querySelector('.grafica-tendencia')")), 'sin datos no se dibuja la gráfica')
  })

  await g.paso('un solo mes con movimientos: no hay tendencia que comparar; la cifra clave sigue siendo lo primero', async () => {
    await registrar({ tipo: 'INGRESO', monto: '8000', categoria: 'SALARIO' })
    const t = await p.esperarTexto('Resultado del mes')
    afirmar(!t.includes('Últimos meses'), 'con un solo mes no debe mostrar tendencia')
    afirmar(!t.includes('Tu último análisis'), 'sin análisis guardado no debe mostrar el estado de salud')
    afirmar((await arriba('.hero')) < (await arriba('.mini-tarjetas')), 'la cifra clave debe ir antes que ingresos y salidas')
  })

  await g.paso('con dos meses: aparece «Últimos meses» con la gráfica, la tabla de cifras exactas y el orden jerárquico', async () => {
    await registrar({ tipo: 'INGRESO', monto: '5000', categoria: 'SALARIO', fecha: fechaDeHaceMeses(1) })
    await registrar({ tipo: 'GASTO', monto: '1250.50', categoria: 'VIVIENDA', fecha: fechaDeHaceMeses(1) })
    const t = await p.esperarTexto('Últimos meses', 20000)
    afirmar(t.includes('Ver cifras'), 'la gráfica debe tener su tabla de cifras')
    for (let i = 0; i < 40 && !(await p.evaluar("!!document.querySelector('.grafica-tendencia svg')")); i++) await dormir(250)
    afirmar(await p.evaluar("!!document.querySelector('.grafica-tendencia svg')"), 'la gráfica debe dibujarse')
    afirmar(await p.evaluar("document.querySelector('.grafica-tendencia').getAttribute('role') === 'img'"), 'la gráfica debe tener alternativa accesible')
    await p.evaluar("document.querySelector('[data-tabla=tendencia] summary').click(); 1")
    await dormir(300)
    const tabla = await p.evaluar("document.querySelector('[data-tabla=tendencia] table').innerText")
    afirmar(tabla.includes('5,000.00') && tabla.includes('1,250.50') && tabla.includes('3,749.50'), 'la tabla debe traer las cifras del mes anterior tal como las entrega la capa de datos: ' + tabla)
    afirmar(tabla.includes('8,000.00'), 'la tabla debe traer el mes actual: ' + tabla)
    const [h, tend, rec] = [await arriba('.hero'), await arriba('.tendencia'), await arriba('.recientes')]
    afirmar(h < tend && tend < rec, `orden esperado: cifra clave, tendencia, recientes (${h}, ${tend}, ${rec})`)
    await p.captura(path.join(salida, 'piloto-tendencia-claro.png'))
  })

  await g.paso('sin desplazamiento horizontal con 320, 360 y 412 px, con la tendencia a la vista', async () => {
    for (const ancho of ANCHOS) {
      const d = await conAncho(ancho, desborde)
      afirmar(d <= 0, `desplazamiento horizontal de ${d}px con ${ancho}px de ancho`)
    }
  })

  await g.paso('«Más» ofrece la apariencia; «Oscuro» y «Claro» se aplican al instante y la gráfica cambia de colores con el tema', async () => {
    const claro = await fondo()
    const muestraClaro = await p.evaluar("getComputedStyle(document.querySelector('.grafica-tendencia .muestra')).backgroundColor")
    await p.e2e('click', 'Más')
    const t = await p.esperarTexto('Apariencia')
    afirmar(t.includes('Igual que el teléfono') && t.includes('Claro') && t.includes('Oscuro'), 'faltan las tres opciones')
    afirmar(t.includes('Cerrar mes y saldos'), '«Más» conserva lo anterior')
    await elegirTema('oscuro')
    afirmar((await temaAttr()) === 'oscuro', 'el atributo data-tema debe ser oscuro')
    const oscuro = await fondo()
    afirmar(oscuro !== claro && oscuro === 'rgb(14, 21, 20)', `el fondo oscuro debe aplicarse sin recargar (${claro} -> ${oscuro})`)
    await p.captura(path.join(salida, 'piloto-mas-oscuro.png'))
    await p.e2e('click', 'Inicio')
    await p.esperarTexto('Últimos meses')
    for (let i = 0; i < 20 && !(await p.evaluar("!!document.querySelector('.grafica-tendencia .muestra')")); i++) await dormir(250)
    const muestraOscuro = await p.evaluar("getComputedStyle(document.querySelector('.grafica-tendencia .muestra')).backgroundColor")
    afirmar(muestraOscuro !== muestraClaro, `los colores de la gráfica deben seguir al tema (${muestraClaro} -> ${muestraOscuro})`)
    afirmar((await temaAttr()) === 'oscuro', 'la elección debe seguir vigente al navegar')
    await p.captura(path.join(salida, 'piloto-tendencia-oscuro.png'))
    await p.e2e('click', 'Más')
    await p.esperarTexto('Apariencia')
    await elegirTema('claro')
    afirmar((await temaAttr()) === 'claro' && (await fondo()) === claro, 'claro debe devolver el fondo claro')
    await elegirTema('sistema')
    afirmar((await temaAttr()) === null, '«Igual que el teléfono» debe quitar el atributo')
  })

  await g.paso('«Igual que el teléfono» sigue al sistema: con el sistema oscuro la app es oscura y con el claro, clara', async () => {
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    await dormir(400)
    afirmar((await fondo()) === 'rgb(14, 21, 20)', 'con el sistema oscuro debe verse oscura')
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
    await dormir(400)
    afirmar((await fondo()) === 'rgb(245, 247, 246)', 'con el sistema claro debe verse clara')
    await elegirTema('oscuro')
    afirmar((await fondo()) === 'rgb(14, 21, 20)', 'la elección manual manda sobre el sistema claro')
    await elegirTema('sistema')
  })

  await g.paso('la apariencia PERSISTE al cerrar la app del todo y volver a abrirla (una palabra en las preferencias de la app; el almacenamiento del navegador sigue apagado)', async () => {
    const palabra = () => (adb('shell', 'run-as', 'com.finsana.app', 'cat', 'shared_prefs/apariencia.xml').match(/<string name="tema">([^<]*)<\/string>/) ?? [])[1]
    const dom = await p.evaluar("(() => { try { localStorage.setItem('x','1'); return true } catch { return false } })()")
    afirmar(dom === false, 'el almacenamiento del navegador debe seguir apagado')
    await p.e2e('click', 'Más')
    await p.esperarTexto('Apariencia')
    await elegirTema('oscuro')
    afirmar(!(await p.evaluar("!!document.querySelector('[data-tema-sin-guardar]')")), 'ya no debe avisar de que no se guarda')
    afirmar(palabra() === 'oscuro', 'la app debe guardar «oscuro»')
    const prefs = adb('shell', 'run-as', 'com.finsana.app', 'cat', 'shared_prefs/apariencia.xml')
    afirmar([...prefs.matchAll(/<(string|int|long|boolean|float|set)\b/g)].length === 1, 'las preferencias deben tener UNA sola entrada: ' + prefs)
    for (const valor of ['oscuro', 'claro', 'sistema']) {
      await elegirTema(valor)
      afirmar(palabra() === valor, `debe guardar «${valor}»`)
      p.cerrar()
      reiniciarApp({ limpiarDatos: false })
      p = await conectar()
      await p.esperarTexto('Registrar movimiento')
      const inicial = await p.evaluar('window.finsanaTemaInicial')
      const attr = await temaAttr()
      afirmar(inicial === valor, `la palabra inicial debe ser «${valor}»: ${inicial}`)
      afirmar(attr === (valor === 'sistema' ? null : valor), `debe abrir con el tema «${valor}»: ${attr}`)
      if (valor === 'oscuro') afirmar((await fondo()) === 'rgb(14, 21, 20)', 'debe abrir oscura')
      if (valor === 'claro') afirmar((await fondo()) === 'rgb(245, 247, 246)', 'debe abrir clara')
      await p.e2e('click', 'Más')
      await p.esperarTexto('Apariencia')
      afirmar(await p.evaluar(`document.querySelector('input[name=tema][value=${valor}]').checked`), `la opción «${valor}» debe verse elegida`)
    }
    await elegirTema('sistema')
  })

  void adb
  void pulsarNativo
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
