// La fecha en las preguntas ESCRITAS, en el EMULADOR, variante `prueba` (Supabase y proxy SIMULADOS) y datos FICTICIOS: pregunta sin fecha (botones de mes dentro
// de la respuesta; el PRIMERO debe verse entero sin desplazar), elegir un mes, «Corregir», «en AAAA», «en el AAAA» y «para AAAA» (fuera de la lista, sin atajos
// para seguir) y «marzo del AAAA» y «el mes que entra» (proyección con «Entendí»).
// Cuenta NUEVA en cada ejecución (no se borra nada). Deja la escala de letra en 1.0 y detiene la app al terminar (con ello se retira el transporte simulado).
// Requiere instalada la variante `prueba` compilada con configuración FICTICIA de Supabase. Uso: node e2e/fecha-prueba.mjs [carpeta-de-capturas]   (variable ESCALA)
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  PAQ, S, adb, cerrarPagina, cerrarSesionNativo, completarPrimerUso, conectarPrueba, dump, esperarCuentaAbierta, hayCuentaAbierta, iniciarSesionPorLaPantalla,
  esperarNativo, uidDeSimulado,
} from './ayudas-prueba.mjs'

// Solo emulador: se comprueba ANTES de tocar nada.
const DISPOSITIVO = process.env.DISPOSITIVO ?? 'emulator-5554'
if (!DISPOSITIVO.startsWith('emulator-') || adb('shell', 'getprop', 'ro.kernel.qemu') !== '1') {
  console.error(`Este guion solo corre en un emulador (DISPOSITIVO=${DISPOSITIVO}).`)
  process.exit(2)
}

const SALIDA = process.argv[2] ?? null
const ESCALA = process.env.ESCALA ?? '1.0'
const g = new Guion(`La fecha en las preguntas escritas (variante prueba, Supabase y proxy simulados, datos ficticios, emulador, letra ${ESCALA})`)
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 137}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 137) }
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
const ANIO = Number(hoy.slice(0, 4)) + 1

async function mesCerrado(d, alimentacion) {
  const m = mesRelativo(d)
  const mov = (tipo, monto, categoria) => api('POST', '/movimientos', { tipo, monto, fecha: `${m.iso}-10`, categoria }, 201)
  await mov('INGRESO', '20000', 'SALARIO')
  await mov('GASTO', '8000', 'VIVIENDA')
  await mov('GASTO', alimentacion, 'ALIMENTACION')
  await api('POST', `/periodos/${m.iso}/cerrar`, null, 200)
}

const respuestas = () => js("document.querySelectorAll('.chat-respuesta').length")
const ADVERTENCIA = 'Es una estimación con tu historial: no es un análisis ni una garantía.'
const PIDE_FECHA = '¿Para qué mes es?'
const AYUDA = 'Para indicar dinero, escribe «pesos» o $'
const FUERA = 'Solo puedo ayudarte con lo que está en la lista:'
const tiene = (t, ...partes) => { for (const s of partes) afirmar(t.includes(s), `falta «${s}» en: ${t}`) }
const sinVeredicto = (t) => { afirmar(!/gasto (no )?cabría(:| solo| sin)/.test(t) && !t.toLowerCase().includes('puedes viajar'), 'no debía haber veredicto: ' + t) }

/** La última respuesta, sin tocar el desplazamiento: qué dice y qué se lee ENTERO entre la barra de arriba y la entrada. */
const ultima = () => js(`(() => {
  const u = [...document.querySelectorAll('.chat-respuesta')].at(-1)
  const arriba = Math.max(0, document.querySelector('.barra')?.getBoundingClientRect().bottom ?? 0)
  const abajo = document.querySelector('.chat-abajo').getBoundingClientRect().top
  const caja = (e) => { if (!e) return null; const c = e.getBoundingClientRect(); return { entero: c.top >= arriba - 1 && c.bottom <= abajo + 1, top: Math.round(c.top), bottom: Math.round(c.bottom), alto: Math.round(c.height), izq: c.left, der: c.right } }
  const meses = [...u.querySelectorAll('[data-elegir-mes] button')]
  return {
    texto: u.innerText, aviso: u.dataset.aviso ?? null, clase: u.className, arriba: Math.round(arriba), abajo: Math.round(abajo), ancho: window.innerWidth,
    titular: caja(u.querySelector('.chat-principal')),
    advertencia: caja([...u.querySelectorAll(':scope > p')].find((p) => p.textContent === ${JSON.stringify(ADVERTENCIA)})),
    costo: caja(u.querySelector('[data-indicar-costo]')),
    meses: meses.map((b) => ({ texto: b.textContent, ...caja(b) })),
    entendido: u.querySelector('[data-entendido]')?.innerText ?? null,
    corregir: caja(u.querySelector('[data-corregir]')),
  }
})()`)

async function esperarNueva(antes) {
  for (let i = 0; i < 150 && (await respuestas()) <= antes; i++) await dormir(200)
  afirmar((await respuestas()) === antes + 1, 'no llegó la respuesta')
  await dormir(700)
  await sinDesborde('respuesta')
  const r = await ultima()
  afirmar(r.titular.entero, 'la primera línea debía leerse sin desplazarse: ' + JSON.stringify(r.titular) + ' ' + r.texto)
  return r
}

/** Escribe y envía una pregunta; devuelve la respuesta nueva, comprobando que su primera línea se lee sin desplazar a mano. */
async function preguntar(texto) {
  const antes = await respuestas()
  await js(`(() => { const t = document.querySelector('#chat-texto'); Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(t, ${JSON.stringify(texto)}); t.dispatchEvent(new Event('input', { bubbles: true })) })()`)
  await js("document.querySelector('.chat-enviar').click()")
  return esperarNueva(antes)
}

/** Falta el mes: la pregunta y el PRIMER botón se ven enteros sin desplazar; los cuatro caben a lo ancho y son tocables. */
function pideElMes(r) {
  tiene(r.texto, PIDE_FECHA)
  sinVeredicto(r.texto)
  afirmar(!r.texto.includes('Disponible estimado') && !r.texto.includes('activos líquidos pasarían'), 'no debía calcular sin mes: ' + r.texto)
  afirmar(r.aviso === 'FALTA_FECHA' && r.clase.includes('chat-info'), 'aviso y tono: ' + r.aviso + ' ' + r.clase)
  console.log(`      visible entre ${r.arriba} y ${r.abajo}; botones: ` + r.meses.map((b) => `${b.texto} [${b.top}-${b.bottom}${b.entero ? ' entero' : ''}]`).join(' | '))
  afirmar(r.meses.length === 4, 'tres meses y «Otro mes…»: ' + JSON.stringify(r.meses))
  tiene(r.meses.map((b) => b.texto).join(' | '), `Este mes · ${mesRelativo(0).nombre}`, `El mes que entra · ${mesRelativo(1).nombre}`, `En 2 meses · ${mesRelativo(2).nombre}`, 'Otro mes…')
  afirmar(r.meses[0].entero, 'el PRIMER botón de mes debía verse completo sin desplazarse: ' + JSON.stringify(r.meses[0]))
  for (const b of r.meses) afirmar(b.alto >= 48 && b.izq >= 0 && b.der <= r.ancho, 'botón tocable y dentro del ancho: ' + JSON.stringify(b))
  tiene(r.entendido ?? '', 'Entendí:', 'Mes: falta')
  afirmar(/\$[\d,]+\.\d\d|Importe: /.test(r.entendido), '«Entendí» debía decir el importe: ' + r.entendido)
}

/** Tras un resultado se puede seguir; fuera de la lista o sin mes, no. */
const atajos = () => js("[...document.querySelectorAll('[data-chat] .chat-sugerencias .chip')].map((c) => c.textContent)")
const mensajesEscritos = async () => (await js('window.__env.slice()')).filter((x) => x === 'POST /api/v1/asistente/mensajes').length

/**
 * Como `prepararTransporteSimulado`, pero NO abre el acceso hasta que consta en el registro que el transporte simulado quedó instalado: en el primer arranque
 * tras instalar, una espera fija no basta y el acceso se abriría antes, con el transporte real. Sin esa línea no se escribe ninguna credencial.
 */
async function instalarTransporteSimulado() {
  adb('shell', 'am', 'force-stop', PAQ)
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'transporte-falso')
  let instalado = false
  for (let i = 0; i < 60 && !instalado; i++) {
    await dormir(500)
    let pid = ''
    try { pid = adb('shell', 'pidof', PAQ).split(/\s+/)[0] } catch { /* aún no hay proceso */ }
    if (pid) instalado = adb('logcat', '-d', `--pid=${pid}`, '-s', 'FinSanaCuentas').includes('Transporte de Supabase simulado instalado')
  }
  afirmar(instalado, 'no consta que se instalara el transporte simulado')
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
  await esperarNativo((_x, t) => t.includes('Versión de prueba'), 'la pantalla de acceso')
}

let antes
try {
  await g.paso('cuenta nueva con el transporte simulado y el chat abierto', async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', ESCALA)
    await instalarTransporteSimulado()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    await esperarCuentaAbierta('la pantalla de datos', 30000)
    S.p = await conectarPrueba()
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
    await completarPrimerUso(p())
    await js("(() => { window.__env = []; const pu = window.finsanaNativo; const o = pu.postMessage.bind(pu); pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__env.push(s.metodo + ' ' + s.url) } catch {} return o(m) } })()")
  })

  await g.paso('datos ficticios: activos y tres meses cerrados', async () => {
    await api('POST', '/activos', { nombre: 'Cuenta ficticia', tipo: 'LIQUIDO', valor: '30000' }, 201)
    const reserva = await api('POST', '/activos', { nombre: 'Reserva ficticia', tipo: 'LIQUIDO', valor: '10000' }, 201)
    await api('PUT', `/activos/${reserva.id}/reserva-emergencia`, { esReserva: true }, 200)
    await mesCerrado(-3, '4000')
    await mesCerrado(-2, '4500')
    await mesCerrado(-1, '5000')
    antes = JSON.stringify([await api('GET', '/activos', null, 200), await api('GET', '/movimientos', null, 200)])
    await js("location.hash = '#/chat'")
    await p().esperarTexto('¿Qué quieres probar?', 20000)
    await dormir(600)
    tiene(await p().e2e('texto'), AYUDA)
    await sinDesborde('chat vacío')
    await captura('fecha-chat-vacio')
  })

  await g.paso('«¿Es posible viajar a Miami?» (sin fecha): pide el mes con el primer botón completo a la vista', async () => {
    const r = await preguntar('¿Es posible viajar a Miami?')
    await captura('fecha-falta')
    pideElMes(r)
    tiene(r.entendido, 'Importe: no lo indicaste')
    afirmar(!(await js("!!document.querySelector('[data-ir-modo-guiado]')")), 'ya no hay botón suelto del modo guiado')
    afirmar((await atajos()).length === 0, 'sin atajos para seguir')
  })

  await g.paso('«¿Puedo gastar 10000 en un viaje?» (con importe y sin fecha): pide el mes y muestra el importe', async () => {
    const r = await preguntar('¿Puedo gastar 10000 en un viaje?')
    pideElMes(r)
    tiene(r.entendido, 'ver si cabe un gasto de $10,000.00')
  })

  await g.paso('«¿Qué pasa si gasto 5000?» → botón «En 2 meses»: calcula sin otra consulta, con «Entendí»', async () => {
    pideElMes(await preguntar('¿Qué pasa si gasto 5000?'))
    const enviadas = await mensajesEscritos()
    const antesDe = await respuestas()
    await js("document.querySelectorAll('[data-mes-elegido]')[document.querySelectorAll('[data-mes-elegido]').length - 1].click()")
    const r = await esperarNueva(antesDe)
    tiene(r.texto, `Si gastas $5,000.00 en ${mesRelativo(2).nombre}`)
    tiene(r.entendido, `Entendí: simular un gasto de $5,000.00 en ${mesRelativo(2).nombre}.`, 'Mes: lo elegiste tú.')
    afirmar(r.aviso === null && r.meses.length === 0, 'ya no se ofrecen meses')
    afirmar((await mensajesEscritos()) === enviadas, 'elegir el mes no debía consultar al servicio')
    console.log('      «Entendí»: ' + JSON.stringify(r.entendido) + '; «Corregir»: ' + JSON.stringify(r.corregir))
    afirmar(r.corregir !== null && r.corregir.alto >= 48, '«Corregir» tocable: ' + JSON.stringify(r.corregir))
    await captura('fecha-mes-elegido')
  })

  await g.paso('«Corregir» abre el modo guiado con la herramienta, el importe y el mes', async () => {
    await js("[...document.querySelectorAll('[data-corregir]')].at(-1).click()")
    await p().esperarTexto('¿Qué quieres hacer?')
    for (let i = 0; i < 50 && !(await js("!!document.querySelector('#guiado-anio')")); i++) await dormir(200)
    await dormir(500)
    const [anio, mes] = mesRelativo(2).iso.split('-').map(Number)
    const v = await js("({ importe: document.querySelector('#guiado-importe').value, mes: document.querySelector('#guiado-mes').value, anio: document.querySelector('#guiado-anio').value })")
    afirmar(v.importe === '5000' && v.mes === String(mes) && v.anio === String(anio), 'formulario rellenado: ' + JSON.stringify(v))
    await sinDesborde('hoja')
    await captura('fecha-corregir')
    await js("document.querySelector('.chat-cerrar').click()")
    await dormir(500)
  })

  // Si el año se enmascarara como importe, el proxy simulado no reconocería la pregunta (404) y no saldría «fuera de la lista».
  for (const [i, forma] of [`en ${ANIO}`, `en el ${ANIO}`, `para ${ANIO}`].entries()) {
    await g.paso(`«¿Puedo viajar ${forma}?»: fuera de la lista, el año no se toma por un importe`, async () => {
      const r = await preguntar(`¿Puedo viajar ${forma}?`)
      tiene(r.texto, FUERA)
      sinVeredicto(r.texto)
      afirmar(r.aviso === 'FUERA_DE_LISTA' && r.entendido === null, 'fuera de la lista, sin «Entendí»: ' + r.aviso)
      const a = await atajos()
      afirmar(a.length === 0, 'tras «fuera de la lista» no se ofrece seguir: ' + JSON.stringify(a))
      await captura(`fecha-anio-${i + 1}`)
    })
  }

  await g.paso(`«¿Puedo viajar en marzo del ${ANIO}?»: proyecta hasta marzo de ${ANIO} y pide el costo`, async () => {
    const r = await preguntar(`¿Puedo viajar en marzo del ${ANIO}?`)
    tiene(r.texto, `Disponible estimado hasta marzo de ${ANIO}`, ADVERTENCIA, '¿Cuánto calculas que costará?')
    sinVeredicto(r.texto)
    tiene(r.entendido ?? '', `Entendí: ver cuánto hay disponible para un gasto en marzo de ${ANIO}. Importe: no lo indicaste.`, `Mes: escribiste «marzo del ${ANIO}».`)
    afirmar(r.advertencia?.entero && r.costo?.entero, 'la advertencia y «Indicar el costo» debían verse sin desplazar: ' + JSON.stringify([r.advertencia, r.costo]))
    await captura('fecha-marzo-del')
  })

  await g.paso('«¿es posible viajar a Miami el mes que entra?»: sigue llegando a la proyección', async () => {
    const r = await preguntar('¿es posible viajar a Miami el mes que entra?')
    tiene(r.texto, `Disponible estimado hasta ${SIGUIENTE.nombre}`, ADVERTENCIA)
    sinVeredicto(r.texto)
    tiene(r.entendido ?? '', 'Importe: no lo indicaste.', 'Mes: escribiste «el mes que entra».')
    afirmar(r.costo?.entero, '«Indicar el costo» debía verse: ' + JSON.stringify(r.costo))
  })

  await g.paso('las preguntas fueron por el servicio (simulado) y no cambiaron los datos', async () => {
    const env = await js('window.__env.slice()')
    afirmar(env.filter((x) => x === 'POST /api/v1/asistente/mensajes').length === 8, 'debían ser 8 preguntas escritas: ' + JSON.stringify(env.filter((x) => x.includes('asistente'))))
    afirmar(JSON.stringify([await api('GET', '/activos', null, 200), await api('GET', '/movimientos', null, 200)]) === antes, 'los datos no debían cambiar')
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
  try { adb('shell', 'am', 'force-stop', PAQ) } catch { /* nada */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
