// Alcance E, segunda tanda (P4), en el EMULADOR con la app PERSONAL (build de depuración; parte de `pm clear`): «Lo que tienes» en Mis cuentas es una dona por TIPO de
// activo (de la lista de activos, no de los saldos declarados), con su leyenda ordenada, interacción táctil, alternativa en texto con las cifras y colores que siguen
// al tema; «Lo que debes» tiene su propia dona (P5, alcance-e-p5); la dona se actualiza al guardar un activo; sin desborde ni objetivos táctiles chicos. Solo OBSERVA la interfaz real.
// Uso: node e2e/alcance-e-p4.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const g = new Guion('Alcance E, P4: dona de activos por tipo en Mis cuentas (app personal, interfaz real, emulador)')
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
const esperarElemento = async (selector, ms = 15000) => {
  for (let i = 0; i < ms / 250 && !(await p.evaluar(`!!document.querySelector(${JSON.stringify(selector)})`)); i++) await dormir(250)
  afirmar(await p.evaluar(`!!document.querySelector(${JSON.stringify(selector)})`), `debía existir ${selector}`)
}
const texto = () => p.e2e('texto')
const claro = { LIQUIDO: 'rgb(77, 124, 15)', INVERSION: 'rgb(29, 78, 216)', INMUEBLE: 'rgb(126, 34, 206)', VEHICULO: 'rgb(194, 65, 12)', OTRO: 'rgb(71, 85, 105)' }

try {
  await g.paso('la app personal arranca de cero con activos de los cinco tipos (uno marcado como reserva) y una deuda', async () => {
    reiniciarApp({ limpiarDatos: true })
    await dormir(2500)
    p = await conectar()
    await p.esperarTexto('Registrar movimiento', 25000)
    const caja = await api('POST', '/activos', { nombre: 'Cuenta de nómina', tipo: 'LIQUIDO', valor: '6500.00' })
    await api('PUT', `/activos/${caja.id}/reserva-emergencia`, { esReserva: true })
    await api('POST', '/activos', { nombre: 'Fondo', tipo: 'INVERSION', valor: '12000.00' })
    await api('POST', '/activos', { nombre: 'Departamento', tipo: 'INMUEBLE', valor: '1500000.00' })
    await api('POST', '/activos', { nombre: 'Auto', tipo: 'VEHICULO', valor: '90000.00' })
    await api('POST', '/activos', { nombre: 'Colección', tipo: 'OTRO', valor: '2500.00' })
    await api('POST', '/deudas', { nombre: 'Tarjeta', tipo: 'TARJETA_CREDITO', saldoActual: '4200.00', pagoMensual: '600.00', activa: true })
    await irA('#/mas', 'Más')
    await irA('#/patrimonio', 'Tu panorama de hoy')
  })

  await g.paso('«Lo que tienes» es una dona por tipo de activo, con el total al centro y SIN las barras de activos; «Lo que debes» (P5) ya es otra dona', async () => {
    await esperarElemento('.dona[data-dona=activos] .recharts-wrapper svg')
    afirmar(!(await p.evaluar("!!document.querySelector('ul.barras.activos')")), 'no deben quedar las barras de activos')
    afirmar(await p.evaluar("!!document.querySelector('.dona[data-dona=deudas]') && !document.querySelector('ul.barras.pasivos')"), '«Lo que debes» debe ser su propia dona (P5), sin barras')
    const centro = await p.evaluar("document.querySelector('.dona-centro').textContent")
    afirmar(centro.includes('Todo lo que tienes') && centro.includes('1,611,000.00'), 'el centro debe traer el total (1 611 000.00): ' + centro)
    afirmar((await texto()).includes('marcados como reserva de emergencia'), 'la nota de la reserva debe seguir')
    afirmar(await p.evaluar("(() => { const t = document.querySelector('.dona-centro strong'); return t.getClientRects().length === 1 && t.scrollWidth <= t.parentElement.clientWidth + 1 })()"), 'el total del centro no debe partirse ni salirse del hueco')
    await p.captura(path.join(SALIDA, 'p4-cuentas-dona.png'))
  })

  await g.paso('la leyenda: un renglón por tipo con nombre, importe y porcentaje, de mayor a menor, sumando 100 % y el total exacto; la alternativa en texto lleva las cifras', async () => {
    const filas = await p.evaluar("[...document.querySelectorAll('.dona[data-dona=activos] .dona-leyenda button')].map((b) => ({ k: b.dataset.porcion, n: b.children[1].textContent, i: b.children[2].textContent, p: b.children[3].textContent }))")
    afirmar(JSON.stringify(filas.map((f) => f.k)) === JSON.stringify(['INMUEBLE', 'VEHICULO', 'INVERSION', 'LIQUIDO', 'OTRO']), 'orden de mayor a menor: ' + JSON.stringify(filas.map((f) => f.k)))
    afirmar(filas.map((f) => f.n).join('|') === 'Inmuebles|Vehículos|Inversiones|Dinero|Otros bienes', 'nombres sencillos: ' + filas.map((f) => f.n))
    const importes = filas.map((f) => Number(f.i.replace(/,/g, '')))
    afirmar(Math.abs(importes.reduce((a, b) => a + b, 0) - 1611000) < 0.005, 'las porciones deben sumar lo que tienes: ' + importes)
    const pct = filas.map((f) => (f.p.startsWith('<') ? 0 : Number(f.p.replace(/[^\d]/g, ''))))
    afirmar(pct.reduce((a, b) => a + b, 0) === 100, 'los porcentajes deben sumar 100: ' + pct)
    afirmar(filas.every((f) => /\d/.test(f.i) && /%/.test(f.p)), 'cada renglón lleva importe y porcentaje en texto')
    const etiqueta = await p.evaluar("document.querySelector('.dona[data-dona=activos] .dona-grafico').getAttribute('aria-label')")
    afirmar(etiqueta.includes('Inmuebles 1,500,000.00 (93 %)') && etiqueta.includes('Dinero 6,500.00 (<1 %)'), 'la alternativa en texto debe llevar las cifras: ' + etiqueta)
    afirmar(etiqueta.startsWith('Todo lo que tienes 1,611,000.00, repartidas así:'), 'encabezado de la alternativa: ' + etiqueta)
  })

  await g.paso('interacción táctil: tocar una fila resalta el tipo y muestra su detalle; volver a tocar la suelta; tocar la porción dibujada también', async () => {
    await p.evaluar("document.querySelector('.dona[data-dona=activos] button[data-porcion=VEHICULO]').scrollIntoView({ block: 'center' })")
    await p.evaluar("document.querySelector('.dona[data-dona=activos] button[data-porcion=VEHICULO]').click()")
    await dormir(300)
    afirmar((await p.evaluar("document.querySelector('.dona[data-dona=activos] button[data-porcion=VEHICULO]').getAttribute('aria-pressed')")) === 'true', 'la fila tocada debe quedar marcada')
    const d = await p.evaluar('document.querySelector(".dona[data-dona=activos] [data-dona-detalle]").textContent')
    afirmar(d.includes('Vehículos: 90,000.00') && d.includes('de lo que tienes'), 'el detalle debe nombrar el tipo: ' + d)
    await p.evaluar("document.querySelector('.dona[data-dona=activos] button[data-porcion=VEHICULO]').click()")
    await dormir(300)
    afirmar((await p.evaluar("document.querySelectorAll('.dona[data-dona=activos] button[aria-pressed=true]').length")) === 0, 'volver a tocar debe soltar')
    await p.evaluar("document.querySelector('.dona[data-dona=activos] .recharts-pie-sector').dispatchEvent(new MouseEvent('click', { bubbles: true }))")
    await dormir(400)
    afirmar((await p.evaluar("document.querySelectorAll('.dona[data-dona=activos] button[aria-pressed=true]').length")) === 1, 'tocar el sector debe elegir un tipo')
    await p.captura(path.join(SALIDA, 'p4-dona-elegida.png'))
  })

  await g.paso('colores coherentes con la dona de salidas: cada tipo con su tono de la misma paleta, que cambia con el tema (claro y oscuro) y sin animaciones', async () => {
    const colores = await p.evaluar("Object.fromEntries([...document.querySelectorAll('.dona[data-dona=activos] button')].map((b) => [b.dataset.porcion, getComputedStyle(b.querySelector('.dona-muestra')).backgroundColor]))")
    for (const [tipo, rgb] of Object.entries(claro)) afirmar(colores[tipo] === rgb, `el color de ${tipo} debe ser ${rgb}, es ${colores[tipo]}`)
    afirmar(new Set(Object.values(colores)).size === 5, 'cinco colores distintos')
    afirmar(await p.evaluar("[...document.querySelectorAll('.dona[data-dona=activos] .recharts-pie-sector')].every((s) => !s.closest('.recharts-pie')?.querySelector('animate'))"), 'sin animaciones')
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    await dormir(600)
    const oscuro = await p.evaluar("Object.fromEntries([...document.querySelectorAll('.dona[data-dona=activos] button')].map((b) => [b.dataset.porcion, getComputedStyle(b.querySelector('.dona-muestra')).backgroundColor]))")
    afirmar(Object.keys(claro).every((t) => oscuro[t] !== colores[t]), 'los colores deben seguir al tema: ' + JSON.stringify(oscuro))
    afirmar((await p.evaluar('getComputedStyle(document.body).backgroundColor')) === 'rgb(14, 21, 20)', 'Mis cuentas debe verse oscura')
    await p.captura(path.join(SALIDA, 'p4-cuentas-oscuro.png'))
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
    await dormir(300)
  })

  await g.paso('al guardar un activo nuevo la dona se actualiza (total y porciones) y un tipo nuevo aparece', async () => {
    await irA('#/patrimonio', 'Tu panorama de hoy')
    await esperarElemento('.dona[data-dona=activos] .recharts-wrapper svg')
    await p.e2e('click', 'Activos y reserva')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarTexto('Nuevo activo')
    await p.e2e('llenar', 'Nombre', 'Efectivo')
    await p.e2e('elegir', 'Tipo', 'LIQUIDO')
    await p.e2e('llenar', 'Valor', '1000')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Efectivo')
    for (let i = 0; i < 60 && !(await p.evaluar("document.querySelector('.dona-centro').textContent")).includes('1,612,000.00'); i++) await dormir(250)
    afirmar((await p.evaluar("document.querySelector('.dona-centro').textContent")).includes('1,612,000.00'), 'el total de la dona debe subir a 1 612 000.00')
    afirmar((await p.evaluar("document.querySelector('.dona[data-dona=activos] button[data-porcion=LIQUIDO] .dona-importe').textContent")) === '7,500.00', 'Dinero debe sumar 7 500.00')
  })

  await g.paso('un total enorme no se parte ni se sale del hueco de la dona: el número se achica', async () => {
    await api('POST', '/activos', { nombre: 'Terreno', tipo: 'INMUEBLE', valor: '99999999999.99' })
    await irA('#/mas', 'Más')
    await irA('#/patrimonio', 'Tu panorama de hoy')
    await esperarElemento('.dona[data-dona=activos] .recharts-wrapper svg')
    const m = await p.evaluar(`(() => {
      const raiz = document.querySelector('.dona[data-dona=activos]')
      const t = raiz.querySelector('.dona-centro strong')
      const rango = document.createRange()
      rango.selectNodeContents(t)
      const r = rango.getBoundingClientRect()
      // el hueco DIBUJADO: radio interior = 62 % del exterior (DonaDePorciones.tsx); la caja .dona-centro ocupa todo el gráfico y no sirve
      const s = [...raiz.querySelectorAll('.recharts-pie-sector path')].map((x) => x.getBoundingClientRect())
      const izq = Math.min(...s.map((x) => x.left)), der = Math.max(...s.map((x) => x.right)), arr = Math.min(...s.map((x) => x.top)), aba = Math.max(...s.map((x) => x.bottom))
      const cx = (izq + der) / 2, cy = (arr + aba) / 2, radio = 0.62 * Math.max(der - izq, aba - arr) / 2
      const alto = parseFloat(getComputedStyle(t).fontSize) * 0.7, medio = (r.top + r.bottom) / 2
      const lejos = Math.hypot(Math.max(Math.abs(r.left - cx), Math.abs(r.right - cx)), Math.max(Math.abs(medio - alto / 2 - cy), Math.abs(medio + alto / 2 - cy)))
      return { texto: t.textContent, clase: t.className, renglones: rango.getClientRects().length, sobra: Math.round(lejos - radio), cabe: lejos <= radio }
    })()`)
    afirmar(m.texto === '100,001,611,999.99' && m.clase === 'tam-3', 'debe usar el tamaño más chico: ' + JSON.stringify(m))
    afirmar(m.renglones === 1 && m.cabe, 'el total debe quedar en un renglón dentro de la dona: ' + JSON.stringify(m))
    await p.captura(path.join(SALIDA, 'p4-total-enorme.png'))
  })

  await g.paso('Mis cuentas no desborda con 320, 360 y 412 px y ningún objetivo táctil mide menos de 44px', async () => {
    for (const ancho of [320, 360, 412]) {
      await p.enviar('Emulation.setDeviceMetricsOverride', { width: ancho, height: 800, deviceScaleFactor: 2, mobile: true })
      await dormir(500)
      const d = await p.evaluar('document.documentElement.scrollWidth - window.innerWidth')
      afirmar(d <= 0, `desplazamiento horizontal de ${d}px con ${ancho}px`)
    }
    await p.enviar('Emulation.clearDeviceMetricsOverride')
    await dormir(500)
    const chicos = await p.evaluar(`(() => {
      const vis = (e) => !!(e && (e.offsetWidth || e.offsetHeight || e.getClientRects().length))
      const nom = (e) => (e.getAttribute('aria-label') || e.textContent || e.value || e.tagName).replace(/\\s+/g, ' ').trim().slice(0, 40)
      return [...document.querySelectorAll('button, a, input:not([type=hidden]), select, textarea, summary')].filter(vis)
        .filter((e) => ((e.matches('input[type=checkbox], input[type=radio]') && e.closest('label')) || e).getBoundingClientRect().height < 43.5)
        .map((e) => nom(e) + ' ' + Math.round(e.getBoundingClientRect().height))
    })()`)
    afirmar(chicos.length === 0, 'objetivos de menos de 44px: ' + JSON.stringify(chicos))
  })

  await g.paso('la lectura y la exportación siguen libres: los activos y la posición se leen sin derecho; la dona solo dibuja lo que ya existe', async () => {
    afirmar((await api('GET', '/activos')).length === 7, 'los siete activos se leen')
    afirmar(!(await p.evaluar("document.body.innerText")).includes('DERECHO_REQUERIDO'), 'ninguna pantalla pide derecho para ver sus activos')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { p?.cerrar() } catch { /* ya cerrada */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
