// Alcance E, primera tanda, en el EMULADOR con la app PERSONAL (build de depuración; parte de `pm clear`): la dona «¿A dónde fue tu dinero este mes?», el «siguiente
// paso» de Inicio, las explicaciones sencillas («¿Qué significa?», «¿Por qué me dicen esto?»), las secciones técnicas plegadas del análisis, el botón flotante
// compacto con letra normal y con letra grande, los objetivos táctiles de 44px, las filas de movimientos y el acceso a «Mi perfil». Solo OBSERVA la interfaz real
// (el análisis es real). Uso: node e2e/alcance-e.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const g = new Guion('Alcance E, primera tanda: dona, siguiente paso, explicaciones, plegados, botón compacto y objetivos táctiles (app personal, interfaz real, emulador)')
const SALIDA = process.argv[2] ?? '.'
let p

const pedir = (metodo, url, cuerpo = null) =>
  p.evaluar(`new Promise((resolver) => {
    const puente = window.finsanaNativo
    const id = 'e2e' + Math.random().toString(36).slice(2, 10)
    const previo = puente.onmessage
    const cortar = setTimeout(() => { puente.onmessage = previo; resolver({ estado: 'timeout' }) }, 15000)
    puente.onmessage = (e) => {
      try {
        const s = JSON.parse(e.data)
        if (s.id === id) { clearTimeout(cortar); puente.onmessage = previo; resolver({ estado: s.estado, cuerpo: s.cuerpo }); return }
      } catch { /* no es nuestra */ }
      if (previo) previo(e)
    }
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify(url)}, cuerpo: ${JSON.stringify(cuerpo === null ? null : JSON.stringify(cuerpo))} }))
  })`)
const api = async (metodo, url, cuerpo = null) => {
  const r = await pedir(metodo, '/api/v1' + url, cuerpo)
  afirmar(r.estado >= 200 && r.estado < 300, `${metodo} ${url} respondió ${r.estado}: ${r.cuerpo}`)
  return r.cuerpo ? JSON.parse(r.cuerpo) : null
}
const irA = async (hash, esperado) => {
  await p.evaluar(`location.hash = ${JSON.stringify(hash)}`)
  if (esperado) await p.esperarTexto(esperado, 20000)
  await dormir(500)
}
const texto = async () => p.e2e('texto')
const esperarElemento = async (selector, ms = 15000) => {
  for (let i = 0; i < ms / 250 && !(await p.evaluar(`!!document.querySelector(${JSON.stringify(selector)})`)); i++) await dormir(250)
  afirmar(await p.evaluar(`!!document.querySelector(${JSON.stringify(selector)})`), `debía existir ${selector}`)
}
/** Los objetivos táctiles visibles que miden menos de 44px de alto. Una casilla o un radio DENTRO de una etiqueta de 44px cuenta como bien (se toca la etiqueta). */
const pequenos = () =>
  p.evaluar(`(() => {
    const vis = (e) => !!(e && (e.offsetWidth || e.offsetHeight || e.getClientRects().length))
    const nom = (e) => (e.getAttribute('aria-label') || e.textContent || e.value || e.tagName).replace(/\\s+/g, ' ').trim().slice(0, 40)
    return [...document.querySelectorAll('button, a, input:not([type=hidden]), select, textarea, summary')]
      .filter(vis)
      .filter((e) => {
        const area = (e.matches('input[type=checkbox], input[type=radio]') && e.closest('label')) || e
        return area.getBoundingClientRect().height < 43.5
      })
      .map((e) => nom(e) + ' ' + Math.round(e.getBoundingClientRect().height))
  })()`)

const MESES = (hoy) => {
  const [a, m] = hoy.split('-').map(Number)
  const f = (k) => {
    const d = new Date(Date.UTC(a, m - 1 - k, 1))
    return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}`
  }
  return { actual: f(0), M1: f(1), M2: f(2) }
}

let M
let idAnalisis
try {
  await g.paso('la app personal arranca de cero con un análisis REAL del mes anterior, un mes abierto sin cerrar y el mes en curso con muchas categorías', async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0')
    reiniciarApp({ limpiarDatos: true })
    await dormir(2500)
    p = await conectar()
    await p.esperarTexto('Registrar movimiento', 25000)
    const hoy = (await api('GET', '/contexto')).fechaNegocio
    M = MESES(hoy)
    const deuda = await api('POST', '/deudas', { nombre: 'Tarjeta', tipo: 'TARJETA_CREDITO', saldoActual: '4200.00', pagoMensual: '600.00', activa: true })
    // M1: cerrado y analizado
    for (const [tipo, monto, dia, categoria] of [['INGRESO', '18000.00', '01', 'SALARIO'], ['GASTO', '5200.00', '02', 'VIVIENDA'], ['GASTO', '3100.00', '04', 'ALIMENTACION'], ['GASTO', '900.00', '08', 'SERVICIOS']]) {
      await api('POST', '/movimientos', { tipo, monto, fecha: `${M.M1}-${dia}`, categoria })
    }
    // M2: con movimientos pero sin cerrar (un mes pasado abierto)
    await api('POST', '/movimientos', { tipo: 'INGRESO', monto: '9000.00', fecha: `${M.M2}-03`, categoria: 'SALARIO' })
    await api('POST', '/movimientos', { tipo: 'GASTO', monto: '2000.00', fecha: `${M.M2}-05`, categoria: 'VIVIENDA' })
    // mes en curso: 8 categorías de gasto + pago de deuda (obliga a «Otras»)
    await api('POST', '/movimientos', { tipo: 'INGRESO', monto: '18000.00', fecha: hoy, categoria: 'SALARIO' })
    for (const [monto, categoria] of [['4800.00', 'VIVIENDA'], ['2100.00', 'ALIMENTACION'], ['650.00', 'TRANSPORTE'], ['400.00', 'SERVICIOS'], ['300.00', 'SALUD'], ['200.00', 'EDUCACION'], ['900.00', 'ENTRETENIMIENTO'], ['50.00', 'OTROS_GASTOS']]) {
      await api('POST', '/movimientos', { tipo: 'GASTO', monto, fecha: hoy, categoria })
    }
    await api('POST', '/movimientos', { tipo: 'PAGO_DEUDA', monto: '1200.00', fecha: hoy, deudaId: deuda.id })
    const req = await api('GET', `/periodos/${M.M1}/requisitos-analisis`)
    await api('PUT', `/periodos/${M.M1}/saldos`, {
      fechaSaldo: req.fechaSaldoEsperada, procedencia: 'DECLARADO_USUARIO', activosTotales: '108500.00', activosLiquidos: '6500.00', inversiones: '12000.00',
      reservaEmergencia: '3000.00', saldoDeudas: '42200.00', pasivosRegistrados: '0.00', cuotasPrevistas: '2450.00', gastoEsencialEstimado: '9000.00',
    })
    await api('POST', `/periodos/${M.M1}/cerrar`)
    idAnalisis = (await api('POST', `/periodos/${M.M1}/analisis`)).id
    await irA('#/mas', 'Más') // Inicio se vuelve a montar con los datos ya guardados
    await irA('#/', 'Registrar movimiento')
  })

  await g.paso('Inicio, mes en curso: «Siguiente paso» = seguir registrando; la dona reparte las salidas con 5 porciones con nombre + «Otras», pagos de deuda aparte y sin ingresos', async () => {
    await esperarElemento('[data-paso]')
    afirmar((await p.evaluar("document.querySelector('[data-paso]').dataset.paso")) === 'SEGUIR_REGISTRANDO', 'el paso debe ser seguir registrando')
    afirmar((await texto()).includes('Siguiente paso'), 'debe decir «Siguiente paso»')
    await esperarElemento('.dona .recharts-wrapper svg')
    const t = await texto()
    afirmar(t.includes('¿A dónde fue tu dinero este mes?'), 'falta el título de la dona')
    afirmar(t.includes('Los ingresos no aparecen aquí'), 'debe aclarar que los ingresos no entran')
    const filas = await p.evaluar("[...document.querySelectorAll('.dona-leyenda button')].map((b) => [b.dataset.porcion, b.textContent.replace(/\\s+/g, ' ').trim()])")
    afirmar(filas.length === 6, `debían ser 5 porciones con nombre y «Otras»: ${JSON.stringify(filas)}`)
    afirmar(filas[filas.length - 1][0] === 'OTRAS', '«Otras» debe ir al final')
    afirmar(filas.some(([k]) => k === 'PAGOS_DE_DEUDA'), 'los pagos de deuda deben ser una porción aparte')
    afirmar(!filas.some(([k]) => k === 'SALARIO'), 'los ingresos no deben estar en la dona')
    const pct = filas.map(([, x]) => Number((x.match(/(\d+) %\s*$/) ?? [])[1] ?? NaN))
    afirmar(pct.every((n) => Number.isInteger(n)) && pct.reduce((a, b) => a + b, 0) === 100, `los porcentajes deben sumar 100: ${pct}`)
    const importes = await p.evaluar("[...document.querySelectorAll('.dona-importe')].map((e) => Number(e.textContent.replace(/,/g, '')))")
    afirmar(importes.slice(0, 5).every((v, i, a) => i === 0 || a[i - 1] >= v), `la leyenda debe ir de mayor a menor: ${importes}`)
    afirmar(Math.abs(importes.reduce((a, b) => a + b, 0) - 10600) < 0.005, `las porciones deben sumar las salidas del mes (10 600.00): ${importes}`)
    const centro = await p.evaluar("document.querySelector('.dona-centro').textContent")
    afirmar(centro.includes('10,600.00'), `el centro debe mostrar el total de salidas: ${centro}`)
    const etiqueta = await p.evaluar("document.querySelector('.dona-grafico').getAttribute('aria-label')")
    afirmar(etiqueta.includes('Vivienda 4,800.00') && etiqueta.includes('Pagos de deuda 1,200.00') && etiqueta.includes('Otras'), 'la alternativa en texto debe llevar las cifras: ' + etiqueta)
    await p.captura(path.join(SALIDA, 'e-inicio-dona.png'))
  })

  await g.paso('interacción táctil: tocar una fila resalta esa porción y muestra su detalle; «Otras» dice qué incluye; volver a tocar la suelta; tocar la porción dibujada también', async () => {
    await p.evaluar("document.querySelector('.dona-leyenda button[data-porcion=VIVIENDA]').scrollIntoView({ block: 'center' })")
    await p.evaluar("document.querySelector('.dona-leyenda button[data-porcion=VIVIENDA]').click()")
    await dormir(300)
    afirmar((await p.evaluar("document.querySelector('.dona-leyenda button[data-porcion=VIVIENDA]').getAttribute('aria-pressed')")) === 'true', 'la fila tocada debe quedar marcada')
    afirmar((await p.evaluar('document.querySelector("[data-dona-detalle]").textContent')).includes('Vivienda: 4,800.00'), 'el detalle debe nombrar la porción')
    await p.evaluar("document.querySelector('.dona-leyenda button[data-porcion=OTRAS]').click()")
    await dormir(300)
    const d = await p.evaluar('document.querySelector("[data-dona-detalle]").textContent')
    afirmar(d.includes('Otras:') && d.includes('Incluye') && d.includes('Salud'), 'Otras debe decir qué incluye: ' + d)
    afirmar((await p.evaluar("document.querySelectorAll('.dona-leyenda button[aria-pressed=true]').length")) === 1, 'solo una porción a la vez')
    await p.evaluar("document.querySelector('.dona-leyenda button[data-porcion=OTRAS]').click()")
    await dormir(300)
    afirmar((await p.evaluar("document.querySelectorAll('.dona-leyenda button[aria-pressed=true]').length")) === 0, 'volver a tocar debe soltar la porción')
    // tocar la porción dibujada (el sector de la dona)
    await p.evaluar("document.querySelector('.dona .recharts-pie-sector').dispatchEvent(new MouseEvent('click', { bubbles: true }))")
    await dormir(400)
    afirmar((await p.evaluar("document.querySelectorAll('.dona-leyenda button[aria-pressed=true]').length")) === 1, 'tocar el sector debe elegir una porción')
    await p.captura(path.join(SALIDA, 'e-dona-elegida.png'))
  })

  await g.paso('«Ver detalle del mes»: ya no hay la gráfica de barras que mezclaba ingresos y gastos; la tabla por categoría (con ingresos) sigue; «¿Qué es la tasa de excedente?» a un toque', async () => {
    await p.evaluar("document.querySelector('.detalles summary').click()")
    await p.esperarTexto('Por categoría', 20000)
    afirmar(!(await p.evaluar("!!document.querySelector('.detalles .recharts-wrapper')")), 'no debe haber gráfica de barras en el detalle')
    afirmar((await p.evaluar("document.querySelectorAll('.detalles table.tabla tbody tr').length")) >= 9, 'la tabla por categoría debe seguir completa')
    afirmar((await texto()).includes('Salario'), 'los ingresos siguen en la tabla')
    afirmar(!(await texto()).includes('La tasa es el porcentaje de tus ingresos registrados'), 'la nota fija se reemplazó por la explicación a un toque')
    await p.evaluar("document.querySelector('.detalles [data-explicacion=tasaExcedente] summary').click()")
    await dormir(300)
    afirmar((await texto()).includes('porcentaje de tus ingresos registrados que queda después de las salidas del mes'), 'la explicación debe abrirse')
  })

  await g.paso('el botón flotante es compacto, con margen, y no choca con la barra: con letra normal y con letra grande (150 %)', async () => {
    for (const escala of ['1.0', '1.5']) {
      adb('shell', 'settings', 'put', 'system', 'font_scale', escala)
      reiniciarApp({ limpiarDatos: false })
      await dormir(2500)
      p.cerrar()
      p = await conectar()
      await p.esperarTexto('Registrar movimiento', 25000)
      await esperarElemento('.dona .recharts-wrapper svg')
      const m = await p.evaluar(`(() => {
        window.scrollTo(0, document.body.scrollHeight)
        const r = (s) => document.querySelector(s).getBoundingClientRect()
        const b = r('.boton-fijo .registrar'), menu = r('.menu')
        const hijos = [...document.querySelectorAll('.inicio > :not(.boton-fijo)')]
        const ultimo = hijos[hijos.length - 1].getBoundingClientRect()
        return { ancho: b.width, alto: b.height, abajo: b.bottom, menuArriba: menu.top, libre: b.top - ultimo.bottom, pantalla: window.innerWidth, rem: parseFloat(getComputedStyle(document.documentElement).fontSize) }
      })()`)
      afirmar(m.ancho < m.pantalla * 0.7, `el botón debe ser compacto (${Math.round(m.ancho)}px de ${m.pantalla}px) con letra ${escala}`)
      afirmar(m.abajo <= m.menuArriba + 0.5, `con letra ${escala} el botón (${m.abajo}) no debe invadir la barra (${m.menuArriba})`)
      afirmar(m.libre >= 0, `con letra ${escala} el botón no debe tapar el final del contenido (${m.libre}px)`)
      if (escala === '1.5') {
        afirmar(m.rem > 16, `con letra grande el rem debe crecer (${m.rem}px)`)
        await p.captura(path.join(SALIDA, 'e-letra-grande.png'))
      }
    }
    adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0')
    reiniciarApp({ limpiarDatos: false })
    await dormir(2500)
    p.cerrar()
    p = await conectar()
    await p.esperarTexto('Registrar movimiento', 25000)
  })

  await g.paso('«Mi perfil» en la barra superior: icono con nombre (ya no «Yo») y lleva a Mi perfil', async () => {
    const t = await p.evaluar("document.querySelector('.barra .usuario').textContent.trim()")
    afirmar(t === 'Mi perfil', `la barra debe decir «Mi perfil», no ${JSON.stringify(t)}`)
    afirmar(await p.evaluar("!!document.querySelector('.barra .usuario a.perfil-enlace svg.icono')"), 'debe llevar su icono')
    await p.evaluar("document.querySelector('.barra .usuario a').click()")
    await p.esperarTexto('Tu perfil solo cambia', 20000)
    afirmar((await p.evaluar('location.hash')) === '#/mi-perfil', 'debe ir a #/mi-perfil')
    await irA('#/', 'Registrar movimiento')
  })

  await g.paso('objetivos táctiles: nada que se toque mide menos de 44px en Inicio, Movimientos, Mis cuentas, Análisis y Más', async () => {
    const malos = {}
    for (const [hash, esperado] of [['#/', 'Registrar movimiento'], ['#/movimientos', 'Movimientos'], ['#/patrimonio', 'Mis cuentas'], ['#/analisis', 'Análisis'], ['#/mas', 'Más']]) {
      await irA(hash, esperado)
      await dormir(800)
      if (hash === '#/') {
        await p.evaluar("document.querySelector('.detalles summary').click()")
        await dormir(800)
      }
      malos[hash] = await pequenos()
    }
    const todos = Object.entries(malos).filter(([, v]) => v.length > 0)
    afirmar(todos.length === 0, 'hay objetivos de menos de 44px: ' + JSON.stringify(todos))
  })

  await g.paso('filas de movimientos: «Pago de deuda» no se repite y cada gasto lleva el color de SU categoría (el mismo de la dona)', async () => {
    await irA('#/movimientos', 'Movimientos')
    await esperarElemento('.fila-movimiento')
    const t = await texto()
    afirmar(!/Pago de deuda\s*·?\s*Pago de deuda|19\/\d\d\/20\d\d · Pago de deuda/.test(t) && !t.match(/Pago de deuda[^\n]{0,30}Pago de deuda/), 'el título no debe repetirse en el detalle')
    const colores = await p.evaluar(`[...document.querySelectorAll('.fila-movimiento')].map((f) => ({ t: f.querySelector('.fila-titulo').textContent.trim(), c: f.querySelector('.fila-icono').style.getPropertyValue('--cat'), ing: f.querySelector('.fila-icono').classList.contains('ingreso') }))`)
    const de = (n) => colores.find((x) => x.t === n)
    afirmar(de('Vivienda')?.c === 'var(--c-vivienda)', 'Vivienda: ' + JSON.stringify(de('Vivienda')))
    afirmar(de('Pago de deuda')?.c === 'var(--c-deuda)', 'Pago de deuda: ' + JSON.stringify(de('Pago de deuda')))
    afirmar(de('Salario')?.ing === true, 'los ingresos siguen en verde')
    const distintos = new Set(colores.filter((x) => !x.ing).map((x) => x.c))
    afirmar(distintos.size >= 5, 'las categorías deben tener colores distintos: ' + [...distintos])
    afirmar(await p.evaluar("(() => { const c = document.querySelector('.fila-icono.cat'); return getComputedStyle(c).color !== getComputedStyle(document.querySelector('.fila-icono.ingreso')).color })()"), 'el color del icono debe salir de la categoría')
    await p.captura(path.join(SALIDA, 'e-movimientos.png'))
  })

  await g.paso('mes pasado abierto: «Cierra {mes} para poder analizarlo»; mes cerrado con análisis: «Revisa tu análisis»; el aviso de guardado aparece y se quita solo', async () => {
    await irA('#/', 'Registrar movimiento')
    // el selector de mes cambia el estado, no la ruta: se usa el campo real
    await p.evaluar(`(() => { const i = document.querySelector('input[type=month]'); Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(i, ${JSON.stringify(M.M2)}); i.dispatchEvent(new Event('input', { bubbles: true })); i.dispatchEvent(new Event('change', { bubbles: true })) })()`)
    await esperarElemento('[data-paso=CERRAR_MES]')
    afirmar((await texto()).includes('para poder analizarlo'), 'debe invitar a cerrar el mes')
    afirmar(await p.evaluar("document.querySelector('[data-paso] a').getAttribute('href').includes('/analizar?mes=" + M.M2 + "')"), 'el paso lleva al asistente del mes')
    await p.evaluar(`(() => { const i = document.querySelector('input[type=month]'); Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(i, ${JSON.stringify(M.M1)}); i.dispatchEvent(new Event('input', { bubbles: true })); i.dispatchEvent(new Event('change', { bubbles: true })) })()`)
    await esperarElemento('[data-paso=VER_ANALISIS]')
    afirmar(await p.evaluar(`document.querySelector('[data-paso] a').getAttribute('href').endsWith('/analisis/${idAnalisis}')`), 'el paso lleva al análisis guardado')
    afirmar(!(await texto()).match(/ahorra|invierte|deberías|te recomendamos/i), 'el paso no inventa recomendaciones')
    // volver al mes en curso y guardar un movimiento: aviso contextual + la dona se actualiza
    await p.evaluar(`(() => { const i = document.querySelector('input[type=month]'); Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(i, ${JSON.stringify(M.actual)}); i.dispatchEvent(new Event('input', { bubbles: true })); i.dispatchEvent(new Event('change', { bubbles: true })) })()`)
    await esperarElemento('.dona .recharts-wrapper svg')
    await p.e2e('click', 'Registrar movimiento')
    await p.esperarTexto('Nuevo movimiento', 15000).catch(() => {})
    await p.e2e('llenar', 'Monto', '123.45')
    await p.e2e('elegir', 'Categoría', 'TRANSPORTE')
    await p.e2e('click', 'Guardar')
    await esperarElemento('[data-guardado]')
    afirmar((await texto()).includes('Listo, guardamos tu movimiento'), 'debe haber el aviso contextual')
    for (let i = 0; i < 40 && (await p.evaluar("!!document.querySelector('[data-guardado]')")); i++) await dormir(250)
    afirmar(!(await p.evaluar("!!document.querySelector('[data-guardado]')")), 'el aviso debe quitarse solo')
    const centro = await p.evaluar("document.querySelector('.dona-centro').textContent")
    afirmar(centro.includes('10,723.45'), 'la dona debe incluir el movimiento nuevo (10 723.45): ' + centro)
  })

  await g.paso('Análisis: el título es «Análisis» (ya no «difuso»); el detalle trae las secciones técnicas PLEGADAS con resumen de dos líneas, y todo sigue a un toque', async () => {
    await irA('#/analisis', 'Análisis')
    afirmar((await p.evaluar("document.querySelector('h1').textContent.trim()")) === 'Análisis', 'el h1 debe ser «Análisis»')
    afirmar(!(await texto()).includes('Análisis difuso'), 'no debe quedar «Análisis difuso»')
    await irA(`#/analisis/${idAnalisis}`, 'Recomendaciones')
    const hay = await p.evaluar(`[...document.querySelectorAll('details.seccion-tecnica')].map((d) => ({ t: d.dataset.seccionTecnica, abierta: d.open, lineas: d.querySelectorAll('summary small').length, h2: d.querySelector('summary h2')?.textContent }))`)
    afirmar(hay.length === 3, 'deben ser 3 secciones técnicas plegables: ' + JSON.stringify(hay))
    afirmar(hay.every((x) => !x.abierta && x.lineas === 2 && x.h2 === x.t), 'cerradas, con h2 y dos líneas de resumen: ' + JSON.stringify(hay))
    const t = await texto()
    afirmar(t.includes('Los 3 valores con los que el motor calculó tu salud y tu riesgo.'), 'resumen de indicadores')
    afirmar(!t.includes('Universo del modelo'), 'el contenido plegado no se ve hasta abrirlo')
    await p.captura(path.join(SALIDA, 'e-analisis-plegado.png'))
    await p.evaluar("document.querySelector('details.seccion-tecnica[data-seccion-tecnica=\"Indicadores que entraron al motor\"] summary').click()")
    await dormir(400)
    afirmar((await texto()).includes('Universo del modelo'), 'al abrirla se ve el contenido completo')
    afirmar(await p.evaluar("!!document.querySelector('[data-explicacion=tasaExcedente], [data-explicacion=cargaDeuda]')"), '«¿Qué significa?» en cada indicador')
    afirmar(await p.evaluar("!!document.querySelector('.medidor [data-explicacion=salud]') && !!document.querySelector('.medidor [data-explicacion=riesgo]')"), '«¿Qué significa?» en salud y riesgo')
    const rec = await p.evaluar("document.querySelectorAll('li.recomendacion [data-explicacion=por-que]').length")
    afirmar(rec > 0, 'las recomendaciones deben llevar «¿Por qué me dicen esto?»')
    await p.evaluar("document.querySelector('li.recomendacion [data-explicacion=por-que] summary').click()")
    await dormir(300)
    const porque = await p.evaluar("document.querySelector('li.recomendacion [data-explicacion=por-que] .explicacion-cuerpo').textContent")
    afirmar(porque.includes('Esta recomendación sale de las reglas del análisis aplicadas a los datos de tu mes'), 'texto del porqué: ' + porque)
    afirmar(!(await p.evaluar("!!document.querySelector('li.recomendacion code')")), 'ya no se muestran claves técnicas')
    afirmar(!/a\.m\.\.|p\.m\.\./.test(await texto()), 'no debe haber «a.m..» (doble punto)')
  })

  await g.paso('la exportación y la lectura siguen libres: el análisis guardado y las listas se leen sin derecho; los datos no cambiaron', async () => {
    afirmar((await api('GET', `/analisis/${idAnalisis}`)).id === idAnalisis, 'el análisis guardado se lee')
    afirmar((await api('GET', '/movimientos?mes=' + M.actual + '&pagina=0&tamano=50')).elementos.length >= 11, 'los movimientos se leen')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0') } catch { /* nada */ }
  try { p?.cerrar() } catch { /* ya cerrada */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
