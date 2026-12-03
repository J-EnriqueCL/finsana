// Alcance E, tercera tanda (P5), en el EMULADOR con la app PERSONAL (build de depuración; parte de `pm clear`): «Lo que debes» en Mis cuentas es una dona por TIPO de deuda
// (solo deudas activas) más «Otros pasivos» como porción aparte, con su leyenda ordenada, interacción táctil, alternativa en texto con las cifras y colores que siguen al tema
// y que no repiten los de «Lo que tienes». Con una sola porción se dibuja igual; con muchos tipos aparece «Otras» sin esconder «Otros pasivos». Solo OBSERVA la interfaz real.
// Uso: node e2e/alcance-e-p5.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const g = new Guion('Alcance E, P5: dona de deudas por tipo en Mis cuentas (app personal, interfaz real, emulador)')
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
/** Sale y vuelve a entrar a Mis cuentas: el panorama se monta de nuevo con los datos ya guardados. */
const verCuentas = async () => {
  await irA('#/mas', 'Más')
  await irA('#/patrimonio', 'Tu panorama de hoy')
}
const esperarElemento = async (selector, ms = 15000) => {
  for (let i = 0; i < ms / 250 && !(await p.evaluar(`!!document.querySelector(${JSON.stringify(selector)})`)); i++) await dormir(250)
  afirmar(await p.evaluar(`!!document.querySelector(${JSON.stringify(selector)})`), `debía existir ${selector}`)
}
const texto = () => p.e2e('texto')
const D = '.dona[data-dona=deudas]'
const leyenda = () =>
  p.evaluar(`[...document.querySelectorAll('${D} .dona-leyenda button')].map((b) => ({ k: b.dataset.porcion, n: b.children[1].textContent, i: b.children[2].textContent, p: b.children[3].textContent }))`)
const colores = (donaSel) =>
  p.evaluar(`Object.fromEntries([...document.querySelectorAll('${donaSel} button')].map((b) => [b.dataset.porcion, getComputedStyle(b.querySelector('.dona-muestra')).backgroundColor]))`)
const numero = (t) => Number(t.replace(/,/g, ''))
const claro = { HIPOTECARIA: 'rgb(161, 98, 7)', VEHICULAR: 'rgb(21, 128, 61)', TARJETA_CREDITO: 'rgb(192, 38, 211)', OTROS_PASIVOS: 'rgb(67, 56, 202)' }

try {
  await g.paso('la app personal arranca de cero con un activo, UNA deuda y sin pasivos: la dona de deudas con una sola porción se dibuja igual', async () => {
    reiniciarApp({ limpiarDatos: true })
    await dormir(2500)
    p = await conectar()
    await p.esperarTexto('Registrar movimiento', 25000)
    await api('POST', '/activos', { nombre: 'Cuenta', tipo: 'LIQUIDO', valor: '6500.00' })
    await api('POST', '/deudas', { nombre: 'Tarjeta', tipo: 'TARJETA_CREDITO', saldoActual: '4200.00', pagoMensual: '600.00', activa: true })
    await verCuentas()
    await esperarElemento(`${D} .recharts-wrapper svg`)
    const f = await leyenda()
    afirmar(f.length === 1 && f[0].k === 'TARJETA_CREDITO' && f[0].n === 'Tarjeta de crédito' && f[0].p === '100 %', 'una sola porción al 100 %: ' + JSON.stringify(f))
    afirmar((await p.evaluar(`document.querySelector('${D} .dona-centro').textContent`)).includes('4,200.00'), 'el centro debe traer 4,200.00')
    afirmar(!(await p.evaluar("!!document.querySelector('ul.barras.pasivos')")), 'ya no deben quedar las barras de «Lo que debes»')
    afirmar(await p.evaluar("!!document.querySelector('.dona[data-dona=activos]')"), 'la dona de activos (P4) debe seguir')
    await p.captura(path.join(SALIDA, 'p5-una-porcion.png'))
  })

  await g.paso('con tres tipos, una deuda INACTIVA y «Otros pasivos»: leyenda ordenada, sumando 100 y el total exacto; la inactiva no entra; la alternativa en texto lleva las cifras', async () => {
    await api('POST', '/deudas', { nombre: 'Tarjeta 2', tipo: 'TARJETA_CREDITO', saldoActual: '800.00', pagoMensual: '100.00', activa: true })
    await api('POST', '/deudas', { nombre: 'Auto', tipo: 'VEHICULAR', saldoActual: '38000.00', pagoMensual: '1850.00', activa: true })
    await api('POST', '/deudas', { nombre: 'Casa', tipo: 'HIPOTECARIA', saldoActual: '1200000.00', pagoMensual: '9000.00', activa: true })
    await api('POST', '/deudas', { nombre: 'Estudios viejos', tipo: 'EDUCATIVA', saldoActual: '9999.99', pagoMensual: '0.00', activa: false })
    await api('POST', '/pasivos', { nombre: 'Préstamo familiar', monto: '1000.00' })
    await api('POST', '/pasivos', { nombre: 'Apartado', monto: '2000.00' })
    await verCuentas()
    await esperarElemento(`${D} .recharts-wrapper svg`)
    const f = await leyenda()
    afirmar(JSON.stringify(f.map((x) => x.k)) === JSON.stringify(['HIPOTECARIA', 'VEHICULAR', 'TARJETA_CREDITO', 'OTROS_PASIVOS']), 'orden de mayor a menor: ' + JSON.stringify(f.map((x) => x.k)))
    afirmar(f.map((x) => x.n).join('|') === 'Hipotecaria|Vehicular|Tarjeta de crédito|Otros pasivos', 'nombres por tipo, sin nombres de deudas: ' + f.map((x) => x.n))
    afirmar(Math.abs(f.map((x) => numero(x.i)).reduce((a, b) => a + b, 0) - 1246000) < 0.005, 'las porciones deben sumar lo que debes (1 246 000.00)')
    afirmar(f.map((x) => (x.p.startsWith('<') ? 0 : numero(x.p.replace(/[^\d]/g, '')))).reduce((a, b) => a + b, 0) === 100, 'los porcentajes deben sumar 100: ' + f.map((x) => x.p))
    afirmar(f[3].p.includes('<1'), '«Otros pasivos» es menos del uno por ciento')
    const centro = await p.evaluar(`document.querySelector('${D} .dona-centro').textContent`)
    afirmar(centro.includes('Todo lo que debes') && centro.includes('1,246,000.00'), 'el total del centro: ' + centro)
    afirmar(!f.some((x) => x.k === 'EDUCATIVA'), 'la deuda inactiva no debe contarse')
    const etiqueta = await p.evaluar(`document.querySelector('${D} .dona-grafico').getAttribute('aria-label')`)
    afirmar(etiqueta.startsWith('Todo lo que debes 1,246,000.00, repartidas así:') && etiqueta.includes('Hipotecaria 1,200,000.00 (96 %)') && etiqueta.includes('Otros pasivos 3,000.00 (<1 %)'), 'alternativa en texto con cifras: ' + etiqueta)
    const dentro = await p.evaluar(`document.querySelector('${D}').innerText + ' ' + document.querySelector('${D} .dona-grafico').getAttribute('aria-label')`)
    afirmar(!/Préstamo familiar|Apartado|Estudios viejos|Casa|Auto\b|Tarjeta 2/.test(dentro), 'la dona no debe mostrar nombres de deudas ni de pasivos: ' + dentro)
    await p.captura(path.join(SALIDA, 'p5-cuentas-dona.png'))
  })

  await g.paso('interacción táctil: tocar una fila resalta el tipo y muestra «… de lo que debes»; volver a tocar la suelta; tocar la porción dibujada también', async () => {
    await p.evaluar(`document.querySelector('${D} button[data-porcion=VEHICULAR]').scrollIntoView({ block: 'center' })`)
    await p.evaluar(`document.querySelector('${D} button[data-porcion=VEHICULAR]').click()`)
    await dormir(300)
    afirmar((await p.evaluar(`document.querySelector('${D} button[data-porcion=VEHICULAR]').getAttribute('aria-pressed')`)) === 'true', 'la fila tocada debe quedar marcada')
    const d = await p.evaluar(`document.querySelector('${D} [data-dona-detalle]').textContent`)
    afirmar(d.includes('Vehicular: 38,000.00') && d.includes('de lo que debes'), 'el detalle debe nombrar el tipo: ' + d)
    await p.evaluar(`document.querySelector('${D} button[data-porcion=VEHICULAR]').click()`)
    await dormir(300)
    afirmar((await p.evaluar(`document.querySelectorAll('${D} button[aria-pressed=true]').length`)) === 0, 'volver a tocar debe soltar')
    await p.evaluar(`document.querySelector('${D} .recharts-pie-sector').dispatchEvent(new MouseEvent('click', { bubbles: true }))`)
    await dormir(400)
    afirmar((await p.evaluar(`document.querySelectorAll('${D} button[aria-pressed=true]').length`)) === 1, 'tocar el sector debe elegir un tipo')
    await p.captura(path.join(SALIDA, 'p5-dona-elegida.png'))
  })

  await g.paso('colores: cada tipo con su tono, que cambia con el tema; ninguno repite un color de «Lo que tienes» (van en la misma tarjeta); sin animaciones', async () => {
    const c = await colores(D)
    for (const [clave, rgb] of Object.entries(claro)) afirmar(c[clave] === rgb, `el color de ${clave} debe ser ${rgb}, es ${c[clave]}`)
    afirmar(new Set(Object.values(c)).size === Object.keys(c).length, 'colores distintos entre sí')
    const a = await colores('.dona[data-dona=activos]')
    afirmar(Object.values(c).every((x) => !Object.values(a).includes(x)), 'ningún color de deuda debe repetir uno de activos: ' + JSON.stringify({ c, a }))
    afirmar(await p.evaluar(`[...document.querySelectorAll('${D} .recharts-pie-sector')].every((s) => !s.closest('.recharts-pie')?.querySelector('animate'))`), 'sin animaciones')
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'dark' }] })
    await dormir(600)
    const oscuro = await colores(D)
    afirmar(Object.keys(c).every((k) => oscuro[k] !== c[k]), 'los colores deben seguir al tema: ' + JSON.stringify(oscuro))
    afirmar((await p.evaluar('getComputedStyle(document.body).backgroundColor')) === 'rgb(14, 21, 20)', 'Mis cuentas debe verse oscura')
    await p.captura(path.join(SALIDA, 'p5-cuentas-oscuro.png'))
    await p.enviar('Emulation.setEmulatedMedia', { features: [{ name: 'prefers-color-scheme', value: 'light' }] })
    await dormir(300)
  })

  await g.paso('con muchos tipos aparece «Otras» (que dice qué incluye) y «Otros pasivos» conserva su nombre aunque no sea de los mayores', async () => {
    await api('POST', '/deudas', { nombre: 'Personal', tipo: 'PRESTAMO_PERSONAL', saldoActual: '20000.00', pagoMensual: '900.00', activa: true })
    await api('POST', '/deudas', { nombre: 'Escuela', tipo: 'EDUCATIVA', saldoActual: '500.00', pagoMensual: '50.00', activa: true })
    await api('POST', '/deudas', { nombre: 'Varias', tipo: 'OTRA', saldoActual: '100.00', pagoMensual: '10.00', activa: true })
    await verCuentas()
    await esperarElemento(`${D} .recharts-wrapper svg`)
    const f = await leyenda()
    afirmar(JSON.stringify(f.map((x) => x.k)) === JSON.stringify(['HIPOTECARIA', 'VEHICULAR', 'PRESTAMO_PERSONAL', 'TARJETA_CREDITO', 'OTROS_PASIVOS', 'OTRAS']), 'cinco con nombre y «Otras» al final: ' + JSON.stringify(f.map((x) => x.k)))
    afirmar(f[4].k === 'OTROS_PASIVOS' && f[4].n === 'Otros pasivos', '«Otros pasivos» debe llevar su nombre')
    const c5 = await colores(D)
    afirmar(c5.PRESTAMO_PERSONAL === 'rgb(14, 116, 144)' && c5.OTRAS !== undefined && new Set(Object.values(c5)).size === Object.keys(c5).length, 'colores de los tipos nuevos, todos distintos: ' + JSON.stringify(c5))
    afirmar(f[5].i === '600.00', '«Otras» debe sumar 500.00 + 100.00: ' + f[5].i)
    afirmar(f.map((x) => (x.p.startsWith('<') ? 0 : numero(x.p.replace(/[^\d]/g, '')))).reduce((a, b) => a + b, 0) === 100, 'los porcentajes deben sumar 100: ' + f.map((x) => x.p))
    await p.evaluar(`document.querySelector('${D} button[data-porcion=OTRAS]').scrollIntoView({ block: 'center' })`)
    await p.evaluar(`document.querySelector('${D} button[data-porcion=OTRAS]').click()`)
    await dormir(300)
    const d = await p.evaluar(`document.querySelector('${D} [data-dona-detalle]').textContent`)
    afirmar(d.includes('Otras: 600.00') && d.includes('Incluye Educativa 500.00, Otras deudas 100.00') && !d.includes('Otros pasivos'), 'el detalle de «Otras»: ' + d)
    await p.evaluar(`document.querySelector('${D} button[data-porcion=OTRAS]').click()`)
    await p.captura(path.join(SALIDA, 'p5-otras.png'))
  })

  await g.paso('al guardar una deuda nueva desde la pantalla, la dona se actualiza (total y porciones)', async () => {
    await p.e2e('click', 'Deudas')
    await p.e2e('click', 'Nueva deuda')
    await p.esperarTexto('Nueva deuda')
    await p.e2e('llenar', 'Nombre', 'Tarjeta nueva')
    await p.e2e('llenar', 'Saldo actual', '1000')
    await p.e2e('llenar', 'Cuota mensual prevista', '50')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Tarjeta nueva')
    for (let i = 0; i < 60 && !(await p.evaluar(`document.querySelector('${D} .dona-centro').textContent`)).includes('1,267,600.00'); i++) await dormir(250)
    afirmar((await p.evaluar(`document.querySelector('${D} .dona-centro').textContent`)).includes('1,267,600.00'), 'el total de la dona debe subir a 1 267 600.00')
  })

  await g.paso('un total enorme no se parte ni se sale del hueco de la dona: el número se achica', async () => {
    await api('POST', '/deudas', { nombre: 'Terreno', tipo: 'HIPOTECARIA', saldoActual: '99999999999.99', pagoMensual: '0.00', activa: true })
    await verCuentas()
    await esperarElemento(`${D} .recharts-wrapper svg`)
    const m = await p.evaluar(`(() => {
      const raiz = document.querySelector('${D}')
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
    afirmar(m.texto === '100,001,267,599.99', 'el total enorme: ' + JSON.stringify(m))
    afirmar(m.clase === 'tam-3' && m.renglones === 1 && m.cabe, 'debe usar el tamaño más chico, en un renglón y dentro del hueco: ' + JSON.stringify(m))
    await p.captura(path.join(SALIDA, 'p5-total-enorme.png'))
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

  await g.paso('la lectura y la exportación siguen libres: deudas y pasivos se leen sin derecho; la dona solo dibuja lo que ya existe', async () => {
    afirmar((await api('GET', '/deudas')).length === 10, 'las diez deudas (una inactiva) se leen')
    afirmar((await api('GET', '/deudas?activa=true')).length === 9, 'las nueve activas se leen')
    afirmar((await api('GET', '/pasivos')).length === 2, 'los dos pasivos se leen')
    afirmar(!(await p.evaluar('document.body.innerText')).includes('DERECHO_REQUERIDO'), 'ninguna pantalla pide derecho para ver sus deudas')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { p?.cerrar() } catch { /* ya cerrada */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
