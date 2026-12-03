// Inicio rediseñado en la interfaz real (emulador, datos ficticios; parte de `pm clear`): estado vacío, hoja de registro rápido, resultado
// positivo y negativo, importes largos, desplazamiento horizontal en pantallas pequeñas, botón fijo, teclado, «Atrás» y modo oscuro.
// Uso: node e2e/inicio.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, pulsarNativo, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Inicio rediseñado (interfaz real, emulador)')
let p

// La fecha de negocio de la app es la de America/Mazatlan (no la del reloj UTC del emulador).
const hoy = new Date().toLocaleDateString('en-CA', { timeZone: 'America/Mazatlan' })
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

async function sinDesborde(contexto) {
  for (const ancho of ANCHOS) {
    const d = await conAncho(ancho, desborde)
    afirmar(d <= 0, `${contexto}: desplazamiento horizontal de ${d}px con ${ancho}px de ancho`)
  }
}

async function registrar({ tipo, monto, categoria }) {
  await p.e2e('click', 'Registrar movimiento')
  await p.esperarCampo('Monto')
  await p.e2e('elegir', 'Tipo', tipo)
  await p.e2e('llenar', 'Monto', monto)
  await p.e2e('elegir', 'Categoría', categoria)
  await p.e2e('click', 'Guardar')
  for (let i = 0; i < 60 && (await p.evaluar("!!document.querySelector('.hoja')")); i++) await dormir(200)
}

try {
  await g.paso('estado vacío: mensaje útil, botón principal y navegación de 4 pestañas', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    const t = await p.esperarTexto('Aún no registraste nada en')
    afirmar(!/Saldo|Te quedó/.test(t), 'no debe llamarse «saldo» ni «te quedó»')
    const nav = await p.evaluar("[...document.querySelectorAll('.menu a')].map(a => a.textContent.trim())")
    afirmar(JSON.stringify(nav) === JSON.stringify(['Inicio', 'Movimientos', 'Mis cuentas', 'Más']), `navegación inesperada: ${JSON.stringify(nav)}`)
    await sinDesborde('estado vacío')
    await p.captura(path.join(salida, 'inicio-vacio.png'))
  })

  await g.paso('registro rápido: la hoja abre con la fecha de hoy, permite cambiarla y «Atrás» la cierra sin salir de la app', async () => {
    await pulsarNativo('Registrar movimiento') // toque REAL: un clic sintético no cuenta como gesto y «Atrás» saltaría la entrada de historial
    await p.esperarCampo('Monto')
    afirmar((await p.e2e('valor', 'Fecha')) === hoy, `la fecha por omisión debe ser hoy (${hoy})`)
    afirmar((await p.e2e('texto')).includes('Es la de hoy'), 'debe explicar que la fecha es la de hoy y que se puede cambiar')
    await p.e2e('llenar', 'Fecha', '2026-01-15')
    const t = await p.esperarTexto('Usar la fecha de hoy')
    afirmar(t.includes('Movimiento de otra fecha'), 'debe avisar que es de otra fecha')
    await p.e2e('click', 'Usar la fecha de hoy')
    afirmar((await p.e2e('valor', 'Fecha')) === hoy, 'el botón debe volver a hoy')
    await p.captura(path.join(salida, 'inicio-hoja.png'))
    adb('shell', 'input', 'keyevent', '4') // Atrás
    for (let i = 0; i < 30 && (await p.evaluar("!!document.querySelector('.hoja')")); i++) await dormir(200)
    afirmar(!(await p.evaluar("!!document.querySelector('.hoja')")), '«Atrás» debía cerrar la hoja')
    afirmar(adb('shell', 'pidof', 'com.finsana.app') !== '', '«Atrás» no debe cerrar la app')
  })

  await g.paso('un ingreso: tarjeta «Resultado del mes» con «Hasta ahora», ingresos, salidas y recientes', async () => {
    await registrar({ tipo: 'INGRESO', monto: '15000.10', categoria: 'SALARIO' })
    await p.esperarTexto('Resultado del mes')
    const t = await p.esperarTexto('Movimientos recientes') // la lista llega después del resumen
    for (const frase of ['15,000.10', 'Hasta ahora', 'Ingresos menos gastos y pagos de deuda registrados', 'Salidas', 'Gastos y pagos de deuda', 'Movimientos recientes', 'Ver todos']) {
      afirmar(t.includes(frase), `falta «${frase}»`)
    }
    afirmar(!t.includes('Tus salidas superan'), 'con resultado positivo no debe avisar de salidas mayores')
    await sinDesborde('con un ingreso')
    await p.captura(path.join(salida, 'inicio-positivo.png'))
  })

  await g.paso('resultado negativo: aviso con texto e icono, no solo color, y sin presentarlo como dinero disponible', async () => {
    await registrar({ tipo: 'GASTO', monto: '20000.55', categoria: 'VIVIENDA' })
    const t = await p.esperarTexto('Tus salidas superan tus ingresos registrados')
    afirmar(t.includes('5,000.45'), 'el resultado negativo debe mostrar 5,000.45')
    afirmar(await p.evaluar("!!document.querySelector('.hero.negativo .hero-aviso svg')"), 'el aviso debe llevar icono')
    afirmar(!/disponible/i.test(t), 'no debe presentarse como dinero disponible')
    await p.captura(path.join(salida, 'inicio-negativo.png'))
  })

  await g.paso('importes enormes no desbordan en pantallas de 320, 360 y 412 px', async () => {
    await registrar({ tipo: 'INGRESO', monto: '999999999999.99', categoria: 'NEGOCIO' })
    await p.esperarTexto('999,999,999,999.99')
    await registrar({ tipo: 'GASTO', monto: '123456789012.34', categoria: 'ENTRETENIMIENTO' })
    await p.esperarTexto('123,456,789,012.34')
    await sinDesborde('importes largos')
    await conAncho(320, () => p.captura(path.join(salida, 'inicio-largos-320.png')))
  })

  await g.paso('el botón fijo no tapa la navegación ni lo último de la página', async () => {
    const m = await p.evaluar(`(() => {
      window.scrollTo(0, document.body.scrollHeight)
      const r = (s) => document.querySelector(s).getBoundingClientRect()
      const boton = r('.boton-fijo .registrar'), menu = r('.menu'), ultimo = r('.inicio > :nth-last-child(3)')
      return { botonAbajo: boton.bottom, menuArriba: menu.top, botonArriba: boton.top, ultimoAbajo: ultimo.bottom }
    })()`)
    afirmar(m.botonAbajo <= m.menuArriba + 0.5, `el botón (${m.botonAbajo}) invade la navegación (${m.menuArriba})`)
    await dormir(300)
    const libre = await p.evaluar(`(() => {
      const hijos = [...document.querySelectorAll('.inicio > :not(.boton-fijo)')]
      const ultimo = hijos[hijos.length - 1].getBoundingClientRect()
      return document.querySelector('.boton-fijo .registrar').getBoundingClientRect().top - ultimo.bottom
    })()`)
    afirmar(libre >= 0, `el botón tapa el final del contenido por ${-libre}px`)
  })

  await g.paso('detalle plegado: se abre bajo demanda con desglose, categorías y cierre', async () => {
    await p.evaluar("document.querySelector('.detalles summary').click()")
    const t = await p.esperarTexto('Cierre y análisis')
    for (const frase of ['Gastos de consumo', 'Pagos de deuda reales', 'Tasa de excedente', 'Por categoría']) afirmar(t.includes(frase), `falta «${frase}»`)
    await p.esperarTexto('Entretenimiento')
    for (let i = 0; i < 50 && !(await p.evaluar("!!document.querySelector('.recharts-wrapper svg')")); i++) await dormir(200) // el fragmento de la gráfica se descarga al abrir
    afirmar(await p.evaluar("!!document.querySelector('.recharts-wrapper svg')"), 'la gráfica debía cargarse al abrir el detalle')
    await sinDesborde('detalle abierto')
    await p.evaluar("document.querySelector('.detalles summary').click()")
  })

  await g.paso('teclado: con el campo Monto enfocado, el campo y los botones siguen alcanzables dentro de la hoja', async () => {
    adb('shell', 'settings', 'put', 'secure', 'show_ime_with_hard_keyboard', '1')
    await pulsarNativo('Registrar movimiento')
    await p.esperarCampo('Monto')
    await p.evaluar("window.scrollTo(0,0); document.querySelector('.hoja input[inputmode=decimal]').focus()")
    await dormir(1500)
    const ime = adb('shell', 'dumpsys', 'input_method')
    console.log(`      teclado visible: ${/mInputShown=true/.test(ime)}`)
    const m = await p.evaluar(`(() => {
      const h = document.querySelector('.hoja'), campo = document.querySelector('.hoja input[inputmode=decimal]').getBoundingClientRect()
      h.scrollTop = h.scrollHeight
      const boton = [...h.querySelectorAll('button')].find((b) => b.textContent.trim() === 'Guardar').getBoundingClientRect()
      return { alto: window.innerHeight, hoja: h.getBoundingClientRect().height, campoArriba: campo.top, campoAbajo: campo.bottom, botonAbajo: boton.bottom }
    })()`)
    afirmar(m.hoja <= m.alto + 1, `la hoja (${m.hoja}) es más alta que la vista visible (${m.alto})`)
    afirmar(m.campoArriba >= 0 && m.campoAbajo <= m.alto, `el campo Monto queda fuera de la vista: ${JSON.stringify(m)}`)
    afirmar(m.botonAbajo <= m.alto + 1, `el botón Guardar queda fuera de la vista: ${JSON.stringify(m)}`)
    await p.captura(path.join(salida, 'inicio-teclado.png'))
    adb('shell', 'input', 'keyevent', '4') // cierra el teclado
    await dormir(500)
    adb('shell', 'input', 'keyevent', '4') // cierra la hoja
    for (let i = 0; i < 30 && (await p.evaluar("!!document.querySelector('.hoja')")); i++) await dormir(200)
  })

  await g.paso('«Más» agrupa las funciones y conserva las rutas anteriores; «Mis cuentas» aclara que no hay bancos', async () => {
    await p.e2e('click', 'Más')
    const t = await p.esperarTexto('Cerrar mes y saldos')
    afirmar(t.includes('Análisis de mi situación') && t.includes('Respaldo'), 'faltan opciones en Más')
    afirmar(await p.evaluar("document.querySelector('.menu a.activo').textContent.trim() === 'Más'"), '«Más» debe verse activa')
    await p.e2e('clickContiene', 'Cerrar mes y saldos')
    await p.esperarTexto('Declarar saldos del periodo')
    afirmar(await p.evaluar("document.querySelector('.menu a.activo').textContent.trim() === 'Más'"), '«Más» sigue activa en las pantallas que agrupa')
    await p.e2e('click', 'Mis cuentas')
    const c = await p.esperarTexto('no se conecta con bancos')
    afirmar(c.includes('activos, deudas y otros pasivos'), 'debe decir qué muestra')
  })

  await g.paso('modo oscuro: Inicio se ve completo', async () => {
    await p.e2e('click', 'Inicio')
    await p.esperarTexto('Resultado del mes')
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    await dormir(500)
    await p.captura(path.join(salida, 'inicio-oscuro.png'))
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
