// «¿Cabe un gasto?» (herramienta viabilidad_gasto) en el EMULADOR, variante `prueba` (Supabase y proxy SIMULADOS) y datos FICTICIOS: desde el modo guiado, sin
// saldos, con historial insuficiente y con historial suficiente (petición del costo y los tres veredictos), sin consultar al servicio; y una pregunta escrita
// con la propuesta del proxy simulado. En cada respuesta comprueba, SIN desplazar a mano, que el titular (y la advertencia, si hay proyección) se leen.
// Cuenta NUEVA en cada ejecución (no se borra nada). Deja la escala de letra en 1.0. Uso: node e2e/viabilidad-prueba.mjs [carpeta-de-capturas]   (variable ESCALA)
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  S, adb, cerrarPagina, cerrarSesionNativo, completarPrimerUso, conectarPrueba, dump, esperarCuentaAbierta, hayCuentaAbierta, iniciarSesionPorLaPantalla,
  prepararTransporteSimulado, uidDeSimulado,
} from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const ESCALA = process.env.ESCALA ?? '1.0'
const g = new Guion(`¿Cabe un gasto? (variante prueba, Supabase simulado, datos ficticios, emulador, letra ${ESCALA})`)
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 91}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 91) }
const p = () => S.p
const captura = async (nombre) => { if (!SALIDA) return; await dormir(500); await p().captura(`${SALIDA}/${nombre}-${ESCALA}.png`) }
const js = (e) => p().evaluar(e)
const sinDesborde = async (donde) => { const d = await js('document.documentElement.scrollWidth - window.innerWidth'); afirmar(d <= 0, `${donde}: desborda ${d}px`) }

const pedir = (metodo, url, cuerpo = null) =>
  js(`new Promise((resolver) => {
    const puente = window.finsanaNativo, id = 'e2e' + Math.random().toString(36).slice(2, 10), previo = puente.onmessage
    const cortar = setTimeout(() => { puente.onmessage = previo; resolver({ estado: 'timeout' }) }, 15000)
    puente.onmessage = (e) => { const s = JSON.parse(e.data); if (s.id === id) { clearTimeout(cortar); puente.onmessage = previo; resolver({ estado: s.estado, cuerpo: s.cuerpo }) } else if (previo) previo(e) }
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify('/api/v1' + url)}, cuerpo: ${JSON.stringify(cuerpo === null ? null : JSON.stringify(cuerpo))} }))
  })`)
const api = async (metodo, url, cuerpo, esperado) => { const r = await pedir(metodo, url, cuerpo); afirmar(r.estado === esperado, `${metodo} ${url}: ${r.estado} ${r.cuerpo}`); return r.cuerpo ? JSON.parse(r.cuerpo) : null }

// ---- fechas: la de negocio del EMULADOR (America/Mazatlan) ----
const hoy = new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Mazatlan', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date(Number(adb('shell', 'date', '+%s').trim()) * 1000))
const NOMBRES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre']
const mesRelativo = (d) => { const [a, m] = hoy.split('-').map(Number); const t = a * 12 + (m - 1) + d; return { iso: `${Math.floor(t / 12)}-${String((t % 12) + 1).padStart(2, '0')}`, nombre: `${NOMBRES[t % 12]} de ${Math.floor(t / 12)}` } }
const SIGUIENTE = mesRelativo(1)

let deuda
/** Un mes ficticio completo (ingreso 20 000; vivienda 8 000, alimentación variable, ocio 1 000) y cerrado. */
async function mesCerrado(d, alimentacion) {
  const m = mesRelativo(d)
  const mov = (tipo, monto, categoria) => api('POST', '/movimientos', { tipo, monto, fecha: `${m.iso}-10`, categoria }, 201)
  await mov('INGRESO', '20000', 'SALARIO')
  await mov('GASTO', '8000', 'VIVIENDA')
  await mov('GASTO', alimentacion, 'ALIMENTACION')
  await mov('GASTO', '1000', 'ENTRETENIMIENTO')
  await api('POST', `/periodos/${m.iso}/cerrar`, null, 200)
}

const respuestas = () => js("document.querySelectorAll('.chat-respuesta').length")
const ultima = () => js("[...document.querySelectorAll('.chat-respuesta')].at(-1).innerText")
const escribir = (selector, valor) => js(`(() => { const e = document.querySelector(${JSON.stringify(selector)}); Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(e, ${JSON.stringify(valor)}); e.dispatchEvent(new Event('input', { bubbles: true })) })()`)
const ADVERTENCIA = 'Es una estimación con tu historial: no es un análisis ni una garantía.'
/** Sin tocar el desplazamiento: ¿se leen enteros, entre la barra de arriba y la entrada, el titular y (si la hay) la advertencia de la última respuesta? */
async function aLaVista() {
  const v = await js(`(() => {
    const r = [...document.querySelectorAll('.chat-respuesta')].at(-1)
    const arriba = Math.max(0, document.querySelector('.barra')?.getBoundingClientRect().bottom ?? 0)
    const abajo = document.querySelector('.chat-abajo').getBoundingClientRect().top
    const caja = (e) => { if (!e) return null; const c = e.getBoundingClientRect(); return { entero: c.top >= arriba - 1 && c.bottom <= abajo + 1, top: c.top, bottom: c.bottom } }
    return { arriba, abajo, titular: caja(r.querySelector('.chat-principal')), advertencia: caja([...r.querySelectorAll(':scope > p')].find((p) => p.textContent === ${JSON.stringify(ADVERTENCIA)})), boton: caja(r.querySelector('[data-indicar-costo]')) }
  })()`)
  console.log('      a la vista: ' + JSON.stringify(v))
  afirmar(v.titular.entero, 'el titular debía leerse sin desplazarse: ' + JSON.stringify(v))
  afirmar(v.advertencia === null || v.advertencia.entero, 'la advertencia debía leerse sin desplazarse: ' + JSON.stringify(v))
  return v
}
async function esperarRespuesta(antes) {
  for (let i = 0; i < 150 && (await respuestas()) <= antes; i++) await dormir(200)
  afirmar((await respuestas()) === antes + 1, 'no llegó la respuesta')
  await dormir(700)
  await sinDesborde('respuesta')
  await aLaVista()
  return ultima()
}
async function consultar() {
  const antes = await respuestas()
  await js("document.querySelector('.chat-consultar').click()")
  return esperarRespuesta(antes)
}
const escribirPregunta = (texto) => js(`(() => { const t = document.querySelector('#chat-texto'); Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(t, ${JSON.stringify(texto)}); t.dispatchEvent(new Event('input', { bubbles: true })) })()`)
async function abrirDesdeElPie() {
  await js("document.querySelector('[data-abrir-guiado]').click()")
  await p().esperarTexto('¿Qué quieres hacer?')
  await dormir(500)
}
const tiene = (t, ...partes) => { for (const s of partes) afirmar(t.includes(s), `falta «${s}» en: ${t}`) }
const sinVeredicto = (t) => { afirmar(!/gasto (no )?cabría(:| solo| sin)/.test(t) && !t.toLowerCase().includes('puedes viajar'), 'no debía haber veredicto: ' + t) }

try {
  await g.paso('cuenta nueva: el chat vacío ofrece «¿Cabe un gasto el mes que entra?» y la entrada sigue a la vista', async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', ESCALA)
    await prepararTransporteSimulado()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    await esperarCuentaAbierta('la pantalla de datos', 30000)
    S.p = await conectarPrueba()
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
    await completarPrimerUso(p())
    await js("(() => { window.__env = []; const pu = window.finsanaNativo; const o = pu.postMessage.bind(pu); pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__env.push(s.metodo + ' ' + s.url) } catch {} return o(m) } })()")
    await js("location.hash = '#/chat'")
    await p().esperarTexto('¿Qué quieres probar?', 20000)
    await dormir(600)
    tiene(await p().e2e('texto'), '¿Cabe un gasto el mes que entra?', 'Simular un gasto', '¿Qué mes será en 3 meses?', 'Tus importes no salen de tu teléfono')
    const c = await js("(() => { const e = document.querySelector('#chat-texto').getBoundingClientRect(); const n = document.querySelector('nav.menu').getBoundingClientRect(); return { abajo: e.bottom, nav: n.top } })()")
    afirmar(c.abajo <= c.nav, 'la entrada no debe quedar tapada: ' + JSON.stringify(c))
    await sinDesborde('chat vacío')
    await captura('viab-chat-vacio')
  })

  await g.paso('sin saldos declarados: la sugerencia abre el formulario con el costo opcional y la respuesta pide los saldos', async () => {
    await p().e2e('click', '¿Cabe un gasto el mes que entra?')
    await p().esperarTexto('Costo (opcional)')
    afirmar((await js("document.querySelector('#guiado-meses').value")) === '1' && (await js("document.querySelector('#guiado-importe').value")) === '', 'formulario rellenado')
    await dormir(600)
    await sinDesborde('hoja')
    await captura('viab-hoja')
    const t = await consultar()
    tiene(t, `Para proyectar ${SIGUIENTE.nombre} necesito tus saldos`)
    sinVeredicto(t)
  })

  await g.paso('con saldos y UN solo mes cerrado: no hay veredicto, dice qué meses cerrar y no pide el costo', async () => {
    await api('POST', '/activos', { nombre: 'Cuenta ficticia', tipo: 'LIQUIDO', valor: '30000' }, 201)
    const reserva = await api('POST', '/activos', { nombre: 'Reserva ficticia', tipo: 'LIQUIDO', valor: '10000' }, 201)
    await api('PUT', `/activos/${reserva.id}/reserva-emergencia`, { esReserva: true }, 200)
    deuda = await api('POST', '/deudas', { nombre: 'Préstamo ficticio', tipo: 'PRESTAMO_PERSONAL', saldoActual: '12000', pagoMensual: '1000' }, 201)
    afirmar(deuda.id !== undefined, 'deuda')
    await mesCerrado(-1, '5000')
    await abrirDesdeElPie()
    await escribir('#guiado-importe', '5000')
    const t = await consultar()
    tiene(t, 'necesito al menos 3 meses seguidos cerrados y tienes 1', `Falta cerrar: ${mesRelativo(-3).nombre} y ${mesRelativo(-2).nombre}`, 'eso no indica si el gasto cabría')
    sinVeredicto(t)
    afirmar(!(await js("!!document.querySelector('[data-indicar-costo]')")), 'no debía pedir el costo')
    await captura('viab-insuficiente')
  })

  let antes
  await g.paso('con TRES meses cerrados y sin costo: informa lo disponible sin la reserva, la confianza, la fecha de saldos y pide el costo', async () => {
    await mesCerrado(-3, '4000')
    await mesCerrado(-2, '4500')
    antes = JSON.stringify([await api('GET', '/activos', null, 200), await api('GET', '/deudas', null, 200), await api('GET', '/movimientos', null, 200)])
    await abrirDesdeElPie()
    await escribir('#guiado-importe', '')
    const t = await consultar()
    // 40 000 líquidos - 10 000 de reserva + 2 meses de excedente (5 500 típico, 5 250 prudente).
    tiene(t, `Disponible estimado hasta ${SIGUIENTE.nombre}, sin tocar tu reserva: $40,500.00 en un escenario prudente y $41,000.00 en uno típico.`,
      '¿Cuánto calculas que costará?', `Confianza baja: 3 meses cerrados seguidos, de ${mesRelativo(-3).nombre} a ${mesRelativo(-1).nombre}`, 'Saldos del ', 'no es un análisis ni una garantía')
    sinVeredicto(t)
    tiene(t, ADVERTENCIA)
    // Sin mover nada: tras la respuesta, «Indicar el costo» queda a la vista, sobre la entrada.
    const v = await aLaVista()
    afirmar(v.boton !== null && v.boton.entero, '«Indicar el costo» debía verse: ' + JSON.stringify(v))
    await captura('viab-pide-costo')
  })

  await g.paso('«Indicar el costo» conserva el mes ya resuelto: cabe', async () => {
    const b = await js("(() => { const r = document.querySelector('[data-indicar-costo]').getBoundingClientRect(); return { alto: r.height } })()")
    afirmar(b.alto >= 44, 'botón tocable: ' + JSON.stringify(b))
    await js("document.querySelector('[data-indicar-costo]').click()")
    await p().esperarTexto('Costo (opcional)')
    const [anio, mes] = SIGUIENTE.iso.split('-').map(Number)
    afirmar((await js("document.querySelector('#guiado-anio').value")) === String(anio) && (await js("document.querySelector('#guiado-mes').value")) === String(mes), 'mes de calendario rellenado')
    await escribir('#guiado-importe', '10000')
    const t = await consultar()
    tiene(t, `Con tus datos, este gasto cabría: $10,000.00 en ${SIGUIENTE.nombre}, sin tocar tu reserva de emergencia.`, 'quedarían $30,500.00', 'Supuestos (6)')
    afirmar(!t.toLowerCase().includes('puedes viajar'), 'texto prohibido')
    await js("[...document.querySelectorAll('.chat-plegado')].at(-1).open = true")
    await sinDesborde('supuestos abiertos')
    tiene(await ultima(), 'Tu reserva de emergencia no se toca.', ADVERTENCIA)
    await captura('viab-cabe')
  })

  for (const [importe, nombre, frases] of [
    ['40800', 'viab-ajustes-tipico', ['cabría solo con ajustes', 'en el prudente faltarían $300.00']],
    ['42000', 'viab-ajustes-recorte', ['cabría solo con ajustes', 'En el escenario típico faltarían $1,000.00', 'estimado hasta ese mes: $2,000.00']],
    ['42000.01', 'viab-no-cabe-por-un-centavo', ['este gasto no cabría', 'faltarían $0.01']],
    ['50000', 'viab-no-cabe', ['este gasto no cabría sin tocar tu reserva de emergencia', 'Aun recortando la mitad del gasto no esencial estimado ($1,000.00), faltarían $8,000.00.']],
  ]) {
    await g.paso(`«Otro importe» sigue en «¿Cabe un gasto?»: ${importe} → ${nombre.slice(5)}`, async () => {
      await p().e2e('click', 'Otro importe')
      await p().esperarTexto('Costo (opcional)')
      await escribir('#guiado-importe', importe)
      tiene(await consultar(), ADVERTENCIA, ...frases)
      await captura(nombre)
    })
  }

  await g.paso('nada salió al servicio y consultar no cambió activos, deudas ni movimientos', async () => {
    const env = await js('window.__env.slice()')
    afirmar(env.some((x) => x === 'POST /api/v1/asistente/guiado'), 'debía usar el modo guiado')
    afirmar(!env.some((x) => x.includes('/asistente/mensajes')), 'no debía consultar al servicio: ' + JSON.stringify(env.filter((x) => x.includes('asistente'))))
    const despues = JSON.stringify([await api('GET', '/activos', null, 200), await api('GET', '/deudas', null, 200), await api('GET', '/movimientos', null, 200)])
    afirmar(despues === antes, 'los datos no debían cambiar')
  })

  await g.paso('pregunta ESCRITA «¿es posible viajar a Miami el mes que entra?»: con la propuesta del proxy simulado llega a la proyección y pide el costo', async () => {
    const consultas = await respuestas()
    await escribirPregunta('¿es posible viajar a Miami el mes que entra?')
    await js("document.querySelector('.chat-enviar').click()")
    const t = await esperarRespuesta(consultas)
    tiene(t, `Disponible estimado hasta ${SIGUIENTE.nombre}`, ADVERTENCIA, '¿Cuánto calculas que costará?')
    sinVeredicto(t)
    const v = await aLaVista()
    afirmar(v.boton !== null && v.boton.entero, '«Indicar el costo» debía verse: ' + JSON.stringify(v))
    await captura('viab-escrita')
    afirmar((await js('window.__env.slice()')).some((x) => x.includes('/asistente/mensajes')), 'la pregunta escrita va por el servicio')
  })

  await g.paso('«Cuenta» → «Cerrar sesión» vuelve al acceso', async () => {
    cerrarPagina()
    await cerrarSesionNativo()
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0') } catch { /* nada */ }
  try { if (hayCuentaAbierta(dump())) await cerrarSesionNativo() } catch { /* sin sesión */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
