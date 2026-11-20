// Análisis, indicadores y recomendaciones en la interfaz real (motor difuso de producción en Kotlin, FCL del backend), sobre la app
// instalada en el emulador (datos ficticios; parte de `pm clear`). El mes de trabajo es el mes anterior al de la fecha del dispositivo.
// Uso: node e2e/analisis.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Análisis (interfaz real, emulador)')
let p

const [anio, mesHoy] = adb('shell', 'date', '+%Y-%m-%d').split('-').map(Number)
const anterior = mesHoy === 1 ? { a: anio - 1, m: 12 } : { a: anio, m: mesHoy - 1 }
const dos = (n) => String(n).padStart(2, '0')
const MES = `${anterior.a}-${dos(anterior.m)}`
const fecha = (dia) => `${MES}-${dos(dia)}`
const ULTIMO_DIA = fecha(new Date(Date.UTC(anterior.a, anterior.m, 0)).getUTCDate())

async function abrirMes(pestana, esperado) {
  await p.e2e('click', pestana)
  await p.esperarTexto(esperado)
  await p.e2e('llenar', 'Mes', MES)
}

async function nuevoMovimiento({ tipo, monto, dia, categoria }) {
  await p.e2e('click', 'Nuevo movimiento')
  await p.esperarTexto('Nuevo movimiento')
  await p.e2e('elegir', 'Tipo', tipo)
  await p.e2e('llenar', 'Monto', monto)
  await p.e2e('llenar', 'Fecha', fecha(dia))
  await p.e2e('elegir', 'Categoría', categoria)
  await p.e2e('click', 'Guardar')
}

async function esperarFilas(n) {
  for (let i = 0; i < 60 && (await p.e2e('filas')).length < n; i++) await dormir(250)
}

try {
  await g.paso('prepara el mes anterior: ingreso, gasto, saldos del último día y cierre', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await abrirMes('Movimientos', 'Nuevo movimiento')
    await nuevoMovimiento({ tipo: 'INGRESO', monto: '10000', dia: 1, categoria: 'SALARIO' })
    await esperarFilas(1)
    await nuevoMovimiento({ tipo: 'GASTO', monto: '4000', dia: 3, categoria: 'VIVIENDA' })
    await esperarFilas(2)
    await abrirMes('Periodos', 'Declarar saldos del periodo')
    await p.e2e('llenar', 'Fecha de los saldos', ULTIMO_DIA)
    await p.e2e('llenar', 'Activos totales', '10000')
    await p.e2e('llenar', 'Activos líquidos', '5000')
    await p.e2e('llenar', 'Inversiones', '2000')
    await p.e2e('llenar', 'Reserva de emergencia', '3000')
    await p.e2e('llenar', 'Saldo de deudas', '1000')
    await p.e2e('llenar', 'Otros pasivos', '0')
    await p.e2e('llenar', 'Cuotas mensuales previstas', '600')
    await p.e2e('llenar', 'Gasto esencial mensual estimado', '2000')
    await p.e2e('click', 'Guardar saldos')
    await p.esperarTexto('Saldos guardados')
    await p.e2e('aceptarConfirmaciones')
    await p.e2e('click', 'Cerrar mes')
    await p.esperarTexto('Reabrir mes')
  })

  await g.paso('Análisis: calcula el análisis del mes cerrado y muestra el detalle completo', async () => {
    await abrirMes('Análisis', 'Calcular el análisis de')
    await p.e2e('click', 'Calcular análisis')
    await p.esperarTexto('Reglas activadas del motor', 30000)
    // Alcance E: las secciones técnicas llegan plegadas (con resumen); para leer su contenido se abren, como lo haría la persona.
    afirmar(await p.evaluar("document.querySelectorAll('details.seccion-tecnica:not([open])').length === 3"), 'las tres secciones técnicas deben llegar plegadas')
    await p.evaluar("document.querySelectorAll('details.seccion-tecnica').forEach((d) => { d.open = true })")
    await dormir(300)
    const t = await p.e2e('texto')
    for (const parte of ['Recomendaciones', 'Indicadores que entraron al motor', 'Datos usados', 'Limitaciones']) {
      afirmar(t.includes(parte), `falta la sección «${parte}»`)
    }
    afirmar(t.includes('60.00') && t.includes('50.00'), 'la tasa de excedente (60.00) y su valor evaluado recortado (50.00) deben verse')
    afirmar(t.includes('6,000.00'), 'el excedente (6,000.00) debe verse')
    const orden = await p.evaluar("(() => { const y = (s) => { const e = document.querySelector(s); return e ? Math.round(e.getBoundingClientRect().top + window.scrollY) : -1 }; const h2 = (t) => { const e = [...document.querySelectorAll('h2')].find((x) => x.textContent.trim() === t); return e ? Math.round(e.getBoundingClientRect().top + window.scrollY) : -1 }; return [y('.conclusion'), y('.medidor'), y('.aviso-riesgo'), h2('Recomendaciones'), h2('Reglas activadas del motor'), y('.ficha-tecnica')] })()")
    afirmar(orden.every((n) => n >= 0) && orden.every((n, i) => i === 0 || n >= orden[i - 1]), 'orden: conclusión, indicadores, aviso del riesgo, recomendaciones, detalle, ficha: ' + JSON.stringify(orden))
    afirmar(t.includes('no es una probabilidad de impago ni una calificación crediticia') || t.includes('ni una calificación crediticia'), 'el aviso del riesgo debe seguir completo')
    afirmar(await p.evaluar("document.querySelectorAll('.medidor .etiqueta').length === 2"), 'cada indicador debe llevar su nivel en una etiqueta de texto')
    afirmar(await p.evaluar("document.querySelector('.conclusion h2').textContent.length > 5"), 'debe haber una conclusión en lenguaje llano')
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    await dormir(400)
    afirmar((await p.evaluar('getComputedStyle(document.body).backgroundColor')) === 'rgb(14, 21, 20)', 'el detalle debe verse en oscuro')
    await p.captura(path.join(salida, 'analisis-detalle-oscuro.png'))
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
    await dormir(300)
    await p.captura(path.join(salida, 'analisis-detalle-claro.png'))
    await p.captura(path.join(salida, 'analisis-detalle.png'))
  })

  await g.paso('el análisis aparece en el historial del mes y se puede abrir de nuevo', async () => {
    await p.e2e('click', 'Análisis')
    await p.esperarTexto('Historial de')
    await p.e2e('llenar', 'Mes', MES)
    await p.esperarTexto('Análisis #1')
    await p.e2e('clickContiene', 'Análisis #1')
    await p.esperarTexto('Reglas activadas del motor')
  })

  await g.paso('el análisis sigue ahí tras cerrar la app y volver a abrirla', async () => {
    p.cerrar()
    reiniciarApp({ limpiarDatos: false })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await abrirMes('Análisis', 'Historial de')
    await p.esperarTexto('Análisis #1')
    await p.e2e('clickContiene', 'Análisis #1')
    await p.esperarTexto('Reglas activadas del motor')
    await p.evaluar("document.querySelectorAll('details.seccion-tecnica').forEach((d) => { d.open = true })") // Alcance E: llegan plegadas
    await dormir(300)
    const t = await p.e2e('texto')
    afirmar(t.includes('Recomendaciones') && t.includes('60.00'), 'el detalle guardado debe conservarse íntegro')
  })

  await g.paso('un nuevo cálculo crea otro análisis (#2) y el historial conserva los dos', async () => {
    await abrirMes('Análisis', 'Calcular el análisis de')
    await p.e2e('click', 'Calcular análisis')
    await p.esperarTexto('Reglas activadas del motor', 30000)
    await p.e2e('click', 'Análisis')
    await p.esperarTexto('Historial de')
    await p.e2e('llenar', 'Mes', MES)
    const t = await p.esperarTexto('Análisis #2')
    afirmar(t.includes('Análisis #1'), 'el primer análisis debe seguir en el historial')
  })

  await g.paso('Inicio muestra el estado de salud del último análisis guardado (puntaje, nivel en texto, enlace) y no genera ninguno', async () => {
    await p.e2e('click', 'Inicio')
    await p.esperarTexto('Registrar movimiento')
    await p.esperarCampo('Mes')
    await p.e2e('llenar', 'Mes', MES)
    const t = await p.esperarTexto('Tu último análisis', 20000)
    afirmar(t.includes('Salud financiera') && t.includes('Riesgo financiero') && t.includes('/ 100'), 'debe mostrar salud y riesgo con su puntaje')
    afirmar(await p.evaluar("!!document.querySelector('.estado-salud a[href*=\"/analisis/\"]')"), 'debe enlazar al análisis completo')
    afirmar(await p.evaluar("document.querySelectorAll('.estado-salud .etiqueta').length === 2"), 'cada nivel debe ir con su etiqueta de texto')
    afirmar(!(await p.evaluar("!!document.querySelector('.estado-salud button')")), 'no debe ofrecer calcular un análisis desde aquí')
    const antes = await p.evaluar("document.querySelector('.estado-salud').innerText")
    await p.e2e('click', 'Más')
    await p.esperarTexto('Herramientas que usas de vez en cuando')
    await p.e2e('click', 'Inicio')
    await p.esperarCampo('Mes')
    await p.e2e('llenar', 'Mes', MES)
    await p.esperarTexto('Tu último análisis', 20000)
    afirmar((await p.evaluar("document.querySelector('.estado-salud').innerText")) === antes, 'ver Inicio no debe crear ni cambiar análisis')
    await p.e2e('clickContiene', 'Ver análisis')
    await p.esperarTexto('Reglas activadas del motor', 20000)
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
