// Alcance E, verificación pendiente (docs/alcance-e.md §7.5 y §8.5): «Mis cuentas» con la letra del sistema al 150 %, en el EMULADOR, variante `prueba`
// (Supabase SIMULADO; sin red real ni credenciales reales). Cuenta NUEVA en cada ejecución: NO borra datos. Solo OBSERVA la interfaz real.
// Criterios (los ya documentados en §7.3 y §8.4): sin desbordamiento horizontal, el total del centro de cada dona en un solo renglón y dentro del hueco, y
// objetivos táctiles de al menos 44 px. «Dentro del hueco» se mide contra el círculo interior DIBUJADO (radio interior = 62 % del exterior, como en
// DonaDePorciones.tsx), no contra la caja `.dona-centro`, que ocupa todo el gráfico. Cambia la escala de letra del dispositivo y la restaura al terminar.
// El rótulo del centro tiene el mismo criterio de «dentro del hueco», renglón por renglón. Además, con letra normal (ESCALA <= 1) ni el total ni el rótulo deben
// llevar escala: quedan los tamaños base de §7.3. En las leyendas, ninguna palabra del nombre se parte y cada importe ocupa un renglón; con letra normal ninguna
// fila usa la disposición de dos renglones.
// Uso: node e2e/cuentas-letra-grande.mjs [carpeta-de-capturas]   (variable de entorno ESCALA, por omisión 1.5)
import path from 'node:path'
import { Guion, afirmar, dormir } from './cdp.mjs'
import { S, adb, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarInicio, esperarNativo, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado } from './ayudas-prueba.mjs'

const g = new Guion('Mis cuentas con letra grande del sistema (variante prueba, Supabase simulado, emulador)')
const SALIDA = process.argv[2] ?? '.'
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 70}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 70) }
const p = () => S.p
const escalaPrevia = adb('shell', 'settings', 'get', 'system', 'font_scale')
const ESCALA = process.env.ESCALA ?? '1.5'

const pedir = (metodo, url, cuerpo = null) =>
  p().evaluar(`new Promise((resolver) => {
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
  await p().evaluar(`location.hash = ${JSON.stringify(hash)}`)
  await p().esperarTexto(esperado, 20000)
  await dormir(500)
}
const esperarElemento = async (selector, ms = 20000) => {
  for (let i = 0; i < ms / 250 && !(await p().evaluar(`!!document.querySelector(${JSON.stringify(selector)})`)); i++) await dormir(250)
  afirmar(await p().evaluar(`!!document.querySelector(${JSON.stringify(selector)})`), `debía existir ${selector}`)
}
/** Sale y vuelve a entrar a Mis cuentas: el panorama se monta de nuevo con los datos ya guardados. */
const verCuentas = async () => {
  await irA('#/mas', 'Más')
  await irA('#/patrimonio', 'Tu panorama de hoy')
  await esperarElemento('.dona[data-dona=activos] .recharts-wrapper svg')
  await esperarElemento('.dona[data-dona=deudas] .recharts-wrapper svg')
  await dormir(700)
}
const desborde = () => p().evaluar('document.documentElement.scrollWidth - window.innerWidth')
/** Mide el texto del total contra el hueco dibujado. `sobra` = cuántos px se mete en el anillo la esquina más alejada del texto (0 o menos = cabe). */
const centro = (dona) =>
  p().evaluar(`(() => {
    const raiz = document.querySelector('.dona[data-dona=${dona}]')
    const t = raiz.querySelector('.dona-centro strong')
    const rango = document.createRange()
    rango.selectNodeContents(t)
    const lineas = [...rango.getClientRects()]
    const r = rango.getBoundingClientRect()
    const sectores = [...raiz.querySelectorAll('.recharts-pie-sector path')].map((s) => s.getBoundingClientRect())
    const izq = Math.min(...sectores.map((s) => s.left)), der = Math.max(...sectores.map((s) => s.right))
    const arr = Math.min(...sectores.map((s) => s.top)), aba = Math.max(...sectores.map((s) => s.bottom))
    const cx = (izq + der) / 2, cy = (arr + aba) / 2
    const radio = 0.62 * Math.max(der - izq, aba - arr) / 2
    const alto = parseFloat(getComputedStyle(t).fontSize) * 0.7 // alto aproximado de las cifras
    const medio = (r.top + r.bottom) / 2
    const dx = Math.max(Math.abs(r.left - cx), Math.abs(r.right - cx))
    const dy = Math.max(Math.abs(medio - alto / 2 - cy), Math.abs(medio + alto / 2 - cy))
    // el rótulo, renglón por renglón, con el alto de sus letras ya escalado
    const s = raiz.querySelector('.dona-centro small')
    const rotulo = document.createRange()
    rotulo.selectNodeContents(s)
    const encogido = s.getBoundingClientRect().width / s.offsetWidth
    const altoDelRotulo = parseFloat(getComputedStyle(s).fontSize) * 0.7 * encogido
    const sobraRotulo = Math.max(...[...rotulo.getClientRects()].map((x) => {
      const y = (x.top + x.bottom) / 2
      return Math.hypot(Math.max(Math.abs(x.left - cx), Math.abs(x.right - cx)), Math.max(Math.abs(y - altoDelRotulo / 2 - cy), Math.abs(y + altoDelRotulo / 2 - cy))) - radio
    }))
    return { sobraDelRotulo: Math.round(sobraRotulo), escalaDelRotulo: s.style.transform, renglonesDelRotulo: rotulo.getClientRects().length, escalaAplicada: t.style.transform, texto: t.textContent, clase: t.className, letra: parseFloat(getComputedStyle(t).fontSize), renglones: lineas.length, ancho: Math.round(r.width), diametroDelHueco: Math.round(2 * radio), sobra: Math.round(Math.hypot(dx, dy) - radio) }
  })()`)
/** Cada fila de las leyendas: ¿alguna palabra del nombre partida?, renglones del nombre y del importe, y si se usó la disposición de dos renglones. */
const leyendas = () =>
  p().evaluar(`[...document.querySelectorAll('.dona-leyenda button')].map((b) => {
    const tops = (g) => new Set([...g.getClientRects()].map((x) => Math.round(x.top))).size
    const renglones = (e) => { const g = document.createRange(); g.selectNodeContents(e); return tops(g) }
    const nodo = b.children[1].firstChild
    let desde = 0
    let partida = false
    for (const palabra of nodo.textContent.split(' ')) {
      const g = document.createRange()
      g.setStart(nodo, desde)
      g.setEnd(nodo, desde + palabra.length)
      if (palabra && tops(g) > 1) partida = true
      desde += palabra.length + 1
    }
    return { k: b.dataset.porcion, partida, nombre: renglones(b.children[1]), importe: renglones(b.children[2]), enDos: b.classList.contains('en-dos-renglones'), alto: Math.round(b.getBoundingClientRect().height) }
  })`)
const objetivosChicos = () =>
  p().evaluar(`(() => {
    const vis = (e) => !!(e && (e.offsetWidth || e.offsetHeight || e.getClientRects().length))
    const nom = (e) => (e.getAttribute('aria-label') || e.textContent || e.value || e.tagName).replace(/\\s+/g, ' ').trim().slice(0, 40)
    return [...document.querySelectorAll('button, a, input:not([type=hidden]), select, textarea, summary')].filter(vis)
      .filter((e) => ((e.matches('input[type=checkbox], input[type=radio]') && e.closest('label')) || e).getBoundingClientRect().height < 43.5)
      .map((e) => nom(e) + ' ' + Math.round(e.getBoundingClientRect().height))
  })()`)

/** Aplica los tres criterios a la pantalla actual y devuelve lo medido; reúne TODOS los incumplimientos antes de fallar. */
async function comprobar(captura) {
  for (const k of ['activos', 'deudas']) {
    await p().evaluar(`document.querySelector('.dona[data-dona=${k}] .dona-grafico').scrollIntoView({ block: 'center' })`)
    await dormir(600)
    await p().captura(path.join(SALIDA, `${captura}-${k}.png`))
  }
  const medido = { desborde: await desborde(), activos: await centro('activos'), deudas: await centro('deudas'), chicos: await objetivosChicos(), leyenda: await leyendas() }
  console.log('      medido: ' + JSON.stringify(medido))
  console.log(`      leyenda: ${medido.leyenda.length} filas ; en dos renglones: ${medido.leyenda.filter((f) => f.enDos).map((f) => f.k).join(',') || 'ninguna'} ; alto máximo ${Math.max(...medido.leyenda.map((f) => f.alto))}px`)
  const mal = []
  if (medido.leyenda.length < 8) mal.push(`se esperaban al menos 8 filas de leyenda, hay ${medido.leyenda.length}`)
  for (const f of medido.leyenda) {
    if (f.partida) mal.push(`en la leyenda, ${f.k} tiene una palabra del nombre partida`)
    if (f.importe !== 1) mal.push(`en la leyenda, el importe de ${f.k} ocupa ${f.importe} renglones`)
    if (Number(ESCALA) <= 1 && f.enDos) mal.push(`con letra normal la fila ${f.k} no debía cambiar de disposición`)
  }
  if (medido.desborde > 0) mal.push(`desplazamiento horizontal de ${medido.desborde}px`)
  for (const k of ['activos', 'deudas']) {
    if (medido[k].renglones !== 1) mal.push(`el total de ${k} ocupa ${medido[k].renglones} renglones`)
    if (Number(ESCALA) <= 1 && medido[k].escalaAplicada) mal.push(`con letra normal el total de ${k} no debía escalarse (${medido[k].escalaAplicada})`)
    if (Number(ESCALA) <= 1 && medido[k].escalaDelRotulo) mal.push(`con letra normal el rótulo de ${k} no debía escalarse (${medido[k].escalaDelRotulo})`)
    if (medido[k].sobraDelRotulo > 0) mal.push(`el rótulo de ${k} se mete ${medido[k].sobraDelRotulo}px en el anillo`)
    if (medido[k].sobra > 0) mal.push(`el total de ${k} (${medido[k].ancho}px) se mete ${medido[k].sobra}px en el anillo (hueco de ${medido[k].diametroDelHueco}px)`)
  }
  if (medido.chicos.length) mal.push('objetivos de menos de 44px: ' + JSON.stringify(medido.chicos))
  afirmar(mal.length === 0, mal.join(' ; '))
}

try {
  await g.paso(`letra del sistema en escala ${ESCALA}: cuenta nueva, datos ficticios de varios tipos y las dos donas dibujadas`, async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', ESCALA)
    await prepararTransporteSimulado()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    const { texto } = await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'la pantalla de datos', 30000)
    afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(ANA.uid)}`), 'el ID técnico debe ser el de esta cuenta')
    S.p = await conectarPrueba()
    await esperarInicio(S.p)
    const raiz = await p().evaluar('parseFloat(getComputedStyle(document.documentElement).fontSize)')
    afirmar(Number(ESCALA) <= 1 || raiz > 16, `con letra grande la raíz debe crecer (${raiz}px)`)
    console.log(`      escala: ${ESCALA} ; raíz: ${raiz}px ; ancho: ${await p().evaluar('window.innerWidth')}px`)
    await api('POST', '/activos', { nombre: 'Cuenta', tipo: 'LIQUIDO', valor: '6500.00' })
    await api('POST', '/activos', { nombre: 'Fondo', tipo: 'INVERSION', valor: '25000.00' })
    await api('POST', '/activos', { nombre: 'Depa', tipo: 'INMUEBLE', valor: '1500000.00' })
    await api('POST', '/activos', { nombre: 'Coche', tipo: 'VEHICULO', valor: '80000.00' })
    await api('POST', '/activos', { nombre: 'Equipo', tipo: 'OTRO', valor: '500.00' })
    await api('POST', '/deudas', { nombre: 'Tarjeta', tipo: 'TARJETA_CREDITO', saldoActual: '4200.00', pagoMensual: '600.00', activa: true })
    await api('POST', '/deudas', { nombre: 'Auto', tipo: 'VEHICULAR', saldoActual: '38000.00', pagoMensual: '1850.00', activa: true })
    await api('POST', '/deudas', { nombre: 'Casa', tipo: 'HIPOTECARIA', saldoActual: '1200000.00', pagoMensual: '9000.00', activa: true })
    await api('POST', '/pasivos', { nombre: 'Apartado', monto: '2000.00' })
    await verCuentas()
  })

  await g.paso(`Mis cuentas en escala ${ESCALA} con importes corrientes: sin desborde, totales en un renglón dentro del hueco y objetivos de 44px`, async () => {
    await comprobar(`letra-${ESCALA}-cuentas`)
  }).catch(() => {})

  await g.paso(`Mis cuentas en escala ${ESCALA} con totales enormes (como en §7.3 y §8.2): los mismos criterios`, async () => {
    await api('POST', '/activos', { nombre: 'Enorme', tipo: 'INMUEBLE', valor: '99999999999.99' })
    await api('POST', '/deudas', { nombre: 'Terreno', tipo: 'HIPOTECARIA', saldoActual: '99999999999.99', pagoMensual: '0.00', activa: true })
    await verCuentas()
    await comprobar(`letra-${ESCALA}-enorme`)
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { await cerrarSesionNativo() } catch { /* sin sesión abierta */ }
  try { adb('shell', 'settings', 'put', 'system', 'font_scale', /^[0-9.]+$/.test(escalaPrevia) ? escalaPrevia : '1.0') } catch { /* nada */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
