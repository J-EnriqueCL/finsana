// Alcance C5 en la interfaz real (emulador, datos ficticios; parte de `pm clear`): Movimientos (estado vacío, registro rápido con atajos de fecha, lista por día, filtros
// activos) y Mis cuentas (panorama de lo que tienes y lo que debes, e ingresos contra gastos por mes). Uso: node e2e/movimientos-cuentas-c5.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Movimientos y Mis cuentas, C5 (interfaz real, emulador)')
let p

const hoy = new Date().toLocaleDateString('en-CA', { timeZone: 'America/Mazatlan' })
const [A, M, D] = hoy.split('-').map(Number)
const ayer = new Date(Date.UTC(A, M - 1, D - 1)).toISOString().slice(0, 10)
const mismoMes = ayer.slice(0, 7) === hoy.slice(0, 7)
const mesPrevio15 = new Date(Date.UTC(A, M - 2, 15)).toISOString().slice(0, 10)
const ANCHOS = [320, 360, 412]
const desborde = () => p.evaluar('document.documentElement.scrollWidth - window.innerWidth')
const arriba = (sel) => p.evaluar(`(() => { const e = document.querySelector(${JSON.stringify(sel)}); return e ? Math.round(e.getBoundingClientRect().top + window.scrollY) : -1 })()`)
const existe = (sel) => p.evaluar(`!!document.querySelector(${JSON.stringify(sel)})`)
const textoDe = (sel) => p.evaluar(`document.querySelector(${JSON.stringify(sel)})?.innerText ?? ''`)

async function conAncho(ancho, f) {
  await p.enviar('Emulation.setDeviceMetricsOverride', { width: ancho, height: 700, deviceScaleFactor: 2, mobile: true })
  await dormir(400)
  try {
    return await f()
  } finally {
    await p.enviar('Emulation.clearDeviceMetricsOverride')
  }
}
async function irA(pestana) {
  for (let i = 0; i < 60; i++) { try { if (await p.e2e('existe', pestana)) break } catch { /* recargando */ } await dormir(250) }
  await p.e2e('click', pestana)
}
async function esperarFilas(n) {
  for (let i = 0; i < 60 && (await p.e2e('filas')).length !== n; i++) await dormir(250)
  afirmar((await p.e2e('filas')).length === n, `se esperaban ${n} filas y hay ${(await p.e2e('filas')).length}`)
}
async function nuevoMovimiento({ tipo, monto, categoria, atajo, fecha }) {
  await p.e2e('click', 'Nuevo movimiento')
  await p.esperarCampo('Monto')
  if (atajo) await p.e2e('click', atajo)
  if (fecha) await p.e2e('llenar', 'Fecha', fecha)
  await p.e2e('elegir', 'Tipo', tipo)
  await p.e2e('llenar', 'Monto', monto)
  await p.e2e('elegir', 'Categoría', categoria)
  await p.e2e('click', 'Guardar')
  for (let i = 0; i < 60 && (await existe('form.tarjeta')); i++) await dormir(200)
}

try {
  await g.paso('sin datos: Movimientos explica el estado vacío y Mis cuentas, qué verás cuando registres algo', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await irA('Movimientos')
    const t = await p.esperarTexto('Aún no hay movimientos en')
    afirmar(t.includes('Nuevo movimiento'), 'debe invitar a registrar el primero')
    afirmar((await existe('[data-vacio=movimientos]')) && !(await existe('.filtros-activos')), 'estado vacío sin filtros activos')
    await irA('Mis cuentas')
    const c = await p.esperarTexto('Tu panorama de hoy')
    afirmar(c.includes('Cuando registres tus activos y deudas'), 'el panorama vacío debe explicar qué verás')
    afirmar(!(await existe('.tendencia')), 'sin movimientos no hay gráfica de ingresos contra gastos')
  })

  await g.paso('registro rápido: primero el monto, atajos «Hoy» y «Ayer», y «Usar la fecha de hoy» cuando la fecha es otra', async () => {
    await irA('Movimientos')
    await p.esperarTexto('Aún no hay movimientos en')
    await p.e2e('click', 'Nuevo movimiento')
    await p.esperarCampo('Monto')
    const [m, t, f] = [await arriba('form input[inputmode=decimal]'), await arriba('form select'), await arriba('form input[type=date]')]
    afirmar(m >= 0 && m < t && t < f, `orden esperado: monto, tipo, fecha (${m}, ${t}, ${f})`)
    afirmar((await p.evaluar("document.querySelector('.chip-fecha.activo').innerText.trim()")) === 'Hoy', '«Hoy» debe estar marcado al abrir')
    await p.e2e('click', 'Ayer')
    afirmar((await p.e2e('valor', 'Fecha')) === ayer, `«Ayer» debe poner ${ayer}`)
    afirmar((await p.evaluar("document.querySelector('.chip-fecha.activo').innerText.trim()")) === 'Ayer', '«Ayer» debe quedar marcado')
    await p.esperarTexto('Usar la fecha de hoy')
    await p.e2e('click', 'Hoy')
    afirmar((await p.e2e('valor', 'Fecha')) === hoy, '«Hoy» debe volver a la fecha de hoy')
    await p.e2e('click', 'Cancelar')
  })

  await g.paso('un ingreso de ayer y un gasto de hoy: la lista se agrupa por día, de lo más reciente a lo más antiguo', async () => {
    await nuevoMovimiento({ tipo: 'INGRESO', monto: '5000', categoria: 'SALARIO', atajo: 'Ayer' })
    await nuevoMovimiento({ tipo: 'GASTO', monto: '120.50', categoria: 'VIVIENDA' })
    await esperarFilas(mismoMes ? 2 : 1)
    const dias = await p.evaluar("[...document.querySelectorAll('.dia-cabecera')].map((e) => e.innerText.trim())")
    afirmar(dias.length === (mismoMes ? 2 : 1) && dias[0].startsWith('Hoy'), 'encabezados de día: ' + JSON.stringify(dias))
    if (mismoMes) afirmar(dias[1].startsWith('Ayer'), 'el segundo día debe ser «Ayer»: ' + JSON.stringify(dias))
    const filas = await p.e2e('filas')
    afirmar(filas[0].includes('120.50'), 'lo de hoy va primero: ' + JSON.stringify(filas))
    if (mismoMes) afirmar(filas[1].includes('5,000.00'), 'lo de ayer va después: ' + JSON.stringify(filas))
    afirmar(await p.evaluar("document.querySelectorAll('.fila-movimiento .fila-icono svg').length >= 1"), 'cada movimiento lleva icono además del signo')
    await p.captura(path.join(salida, 'c5-movimientos.png'))
  })

  await g.paso('un filtro muestra «Mostrando: …» con «Quitar filtros»; quitarlo devuelve toda la lista', async () => {
    await p.e2e('elegir', 'Tipo', 'GASTO')
    await esperarFilas(1)
    const f = await textoDe('.filtros-activos')
    afirmar(f.includes('Mostrando') && f.includes('Gasto') && f.includes('Quitar filtros'), 'filtros activos: ' + f)
    await p.e2e('click', 'Quitar filtros')
    await esperarFilas(mismoMes ? 2 : 1)
    afirmar(!(await existe('.filtros-activos')), 'sin filtro no debe haber aviso')
    await p.e2e('elegir', 'Tipo', 'PAGO_DEUDA')
    await p.esperarTexto('No hay movimientos con este filtro.')
    await p.e2e('click', 'Quitar filtros')
    await esperarFilas(mismoMes ? 2 : 1)
  })

  await g.paso('Movimientos no desborda con 320, 360 y 412 px', async () => {
    for (const ancho of ANCHOS) {
      const d = await conAncho(ancho, desborde)
      afirmar(d <= 0, `desplazamiento horizontal de ${d}px con ${ancho}px`)
    }
  })

  await g.paso('Mis cuentas: un activo y una deuda aparecen en el panorama al guardarlos, con las cifras de la capa de datos', async () => {
    await irA('Mis cuentas')
    await p.esperarTexto('Tu panorama de hoy')
    await p.e2e('click', 'Activos y reserva')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarTexto('Nuevo activo')
    await p.e2e('llenar', 'Nombre', 'Caja')
    await p.e2e('elegir', 'Tipo', 'LIQUIDO')
    await p.e2e('llenar', 'Valor', '9000')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Caja')
    // Alcance E (P4): «Lo que tienes» es una dona por tipo de activo; su total va al centro y cada porción lleva su cifra.
    for (let i = 0; i < 60 && !(await textoDe('.dona-centro')).includes('9,000.00'); i++) await dormir(250)
    afirmar((await textoDe('.dona-centro')).includes('9,000.00'), 'la dona debe mostrar 9,000.00 en lo que tienes')
    afirmar((await textoDe('.dona-leyenda')).includes('Dinero') && (await textoDe('.dona-leyenda')).includes('100 %'), 'la leyenda debe llevar nombre, importe y porcentaje')
    await p.e2e('click', 'Deudas')
    await p.e2e('click', 'Nueva deuda')
    await p.esperarTexto('Nueva deuda')
    await p.e2e('llenar', 'Nombre', 'Tarjeta')
    await p.e2e('llenar', 'Saldo actual', '2000')
    await p.e2e('llenar', 'Cuota mensual prevista', '100')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Tarjeta')
    // Alcance E (P5): «Lo que debes» es una dona por tipo de deuda; su total va al centro y cada porción lleva su cifra.
    for (let i = 0; i < 60 && !(await textoDe('.dona[data-dona=deudas] .dona-centro')).includes('2,000.00'); i++) await dormir(250)
    afirmar((await textoDe('.dona[data-dona=deudas] .dona-centro')).includes('2,000.00'), 'la dona de deudas debe mostrar 2,000.00 en lo que debes')
    afirmar((await textoDe('.panorama-cifra')).includes('7,000.00'), 'el patrimonio debe ser el que entrega la capa de datos (7,000.00): ' + (await textoDe('.panorama-cifra')))
    afirmar(await p.evaluar("(() => { const r = [...document.querySelectorAll('.dona-leyenda button')]; return r.length >= 2 && r.every((b) => /\\d/.test(b.innerText)) })()"), 'cada renglón de las leyendas lleva su cifra en texto')
    afirmar(!(await textoDe('.panorama')).toLowerCase().includes('otros bienes</'), 'no se inventan filas')
  })

  await g.paso('con dos meses de movimientos aparece «Ingresos contra gastos por mes» con su tabla de cifras', async () => {
    await irA('Movimientos')
    await p.esperarCampo('Mes')
    await nuevoMovimiento({ tipo: 'INGRESO', monto: '3000', categoria: 'SALARIO', fecha: mesPrevio15 })
    await irA('Mis cuentas')
    const t = await p.esperarTexto('Ingresos contra gastos por mes', 20000)
    afirmar(t.includes('Ver cifras'), 'la gráfica debe tener su tabla de cifras')
    for (let i = 0; i < 40 && !(await existe('.grafica-tendencia svg')); i++) await dormir(250)
    afirmar(await existe('.grafica-tendencia svg'), 'la gráfica debe dibujarse')
    await p.evaluar("document.querySelector('[data-tabla=tendencia] summary').click(); 1")
    await dormir(300)
    const tabla = await textoDe('[data-tabla=tendencia] table')
    afirmar(tabla.includes('3,000.00') && tabla.includes('5,000.00') || !mismoMes, 'la tabla debe traer las cifras de cada mes: ' + tabla)
    afirmar(tabla.includes('3,000.00'), 'la tabla debe traer el mes anterior: ' + tabla)
  })

  await g.paso('Mis cuentas no desborda con 320, 360 y 412 px y se ve completa en claro y en oscuro', async () => {
    for (const ancho of ANCHOS) {
      const d = await conAncho(ancho, desborde)
      afirmar(d <= 0, `desplazamiento horizontal de ${d}px con ${ancho}px`)
    }
    const claro = await p.evaluar("getComputedStyle(document.querySelector('.dona-muestra')).backgroundColor")
    await p.captura(path.join(salida, 'c5-cuentas-claro.png'))
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    await dormir(500)
    const oscuro = await p.evaluar("getComputedStyle(document.querySelector('.dona-muestra')).backgroundColor")
    afirmar(claro !== oscuro, `los colores de la dona deben seguir al tema (${claro} -> ${oscuro})`)
    afirmar((await p.evaluar('getComputedStyle(document.body).backgroundColor')) === 'rgb(14, 21, 20)', 'Mis cuentas debe verse oscura')
    await p.captura(path.join(salida, 'c5-cuentas-oscuro.png'))
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
