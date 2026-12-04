// Rediseño, ronda 2 (fases 3, 4 y 6; docs/plan-rediseño-visual.md) en el EMULADOR, variante `prueba` (Supabase SIMULADO): cuestionario obligatorio a pantalla
// completa, chat con la entrada fija y el modo guiado en una hoja, y «Mis cuentas» y «Mi perfil» con las explicaciones en «ⓘ». Cuenta NUEVA en cada ejecución
// (no se borra nada). Deja la escala de letra en 1.0. Uso: node e2e/rediseno-ronda2-prueba.mjs [carpeta-de-capturas]   (variable ESCALA, por omisión 1.0)
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  S, adb, cerrarPagina, cerrarSesionNativo, conectarPrueba, dump, esperarCuentaAbierta, hayCuentaAbierta, iniciarSesionPorLaPantalla, prepararTransporteSimulado,
  uidDeSimulado,
} from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const ESCALA = process.env.ESCALA ?? '1.0'
const g = new Guion(`Rediseño, ronda 2 (variante prueba, Supabase simulado, emulador, letra ${ESCALA})`)
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 75}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 75) }
const p = () => S.p
const captura = async (nombre) => { if (!SALIDA) return; await dormir(500); await p().captura(`${SALIDA}/${nombre}-${ESCALA}.png`) }
const texto = () => p().e2e('texto')
const js = (e) => p().evaluar(e)
const irA = async (hash, esperado) => { await js(`location.hash = ${JSON.stringify(hash)}`); await p().esperarTexto(esperado, 20000); await dormir(500) }
const desborde = () => js('document.documentElement.scrollWidth - window.innerWidth')
const sinDesborde = async (donde) => afirmar((await desborde()) <= 0, `${donde}: desborda ${await desborde()}px`)
const navVisible = () => js("(() => { const n = document.querySelector('nav.menu'); return !!n && n.getBoundingClientRect().height > 0 })()")
const caja = (selector) => js(`(() => { const e = document.querySelector(${JSON.stringify(selector)}); if (!e) return null; const r = e.getBoundingClientRect(); return { arriba: r.top, abajo: r.bottom, ancho: r.width, alto: r.height, vista: window.innerHeight } })()`)

/** Un toque REAL del dedo: la WebView solo deja que «Atrás» recorra las entradas de historial creadas tras un gesto de la persona. */
const tocar = async (selector) => {
  const m = await js(`(() => { const r = document.querySelector(${JSON.stringify(selector)}).getBoundingClientRect(); return { x: (r.left + r.width / 2) * devicePixelRatio, y: (r.top + r.height / 2) * devicePixelRatio } })()`)
  const web = /class="android\.webkit\.WebView"[^>]*bounds="\[(\d+),(\d+)\]/.exec(dump())
  afirmar(web, 'no se encontró la WebView')
  adb('shell', 'input', 'tap', String(Math.round(Number(web[1]) + m.x)), String(Math.round(Number(web[2]) + m.y)))
  await dormir(600)
}
const pedir = (metodo, url, cuerpo = null) =>
  js(`new Promise((resolver) => {
    const puente = window.finsanaNativo
    const id = 'e2e' + Math.random().toString(36).slice(2, 10)
    const previo = puente.onmessage
    const cortar = setTimeout(() => { puente.onmessage = previo; resolver({ estado: 'timeout' }) }, 15000)
    puente.onmessage = (e) => {
      try { const s = JSON.parse(e.data); if (s.id === id) { clearTimeout(cortar); puente.onmessage = previo; resolver({ estado: s.estado, cuerpo: s.cuerpo }); return } } catch { /* no es nuestra */ }
      if (previo) previo(e)
    }
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify(url)}, cuerpo: ${JSON.stringify(cuerpo === null ? null : JSON.stringify(cuerpo))} }))
  })`)
const crear = async (url, cuerpo) => { const r = await pedir('POST', '/api/v1' + url, cuerpo); afirmar(r.estado === 201, `${url}: ${r.estado} ${r.cuerpo}`) }
const instalar = () => js(`(() => { if (window.__env) return true; window.__env = []; const pu = window.finsanaNativo; const o = pu.postMessage.bind(pu); pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__env.push(s.metodo + ' ' + s.url) } catch {} return o(m) }; return true })()`)
const enviados = () => js('window.__env.slice()')

try {
  await g.paso('primer uso: cuestionario a pantalla completa, sin cabecera web ni navegación, y solo «Empezar»', async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', ESCALA)
    await prepararTransporteSimulado()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    await esperarCuentaAbierta('la pantalla de datos', 30000)
    S.p = await conectarPrueba()
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
    await instalar()
    afirmar(!(await navVisible()) && !(await js("!!document.querySelector('header.barra')")), 'no debe haber navegación ni cabecera web')
    afirmar((await js("[...document.querySelectorAll('.cuestionario button')].map((b) => b.innerText.trim()).join('|')")) === 'Empezar', 'solo «Empezar»')
    const b = await caja('.barra-accion')
    afirmar(b.abajo <= b.vista + 1, 'la acción principal debe caber: ' + JSON.stringify(b))
    await sinDesborde('bienvenida')
    await captura('r2-bienvenida')
  })

  await g.paso('preguntas: una barra de progreso, tocar una opción NO avanza, «Atrás» de 48px arriba y «Siguiente» fijo abajo', async () => {
    await p().e2e('click', 'Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await p().e2e('marcar', 'Principiante', true)
    await dormir(700)
    afirmar((await texto()).includes('Pregunta 1 de 6'), 'no debía avanzar solo')
    afirmar((await js("document.querySelectorAll('[role=progressbar]').length")) === 1 && !(await js("!!document.querySelector('.etapas')")), 'una sola barra de progreso')
    const atras = await caja('.cuestionario-arriba button')
    const barra = await caja('.barra-accion')
    afirmar(atras.alto >= 48 && atras.ancho >= 48, '«Atrás»: ' + JSON.stringify(atras))
    afirmar(Math.abs(barra.abajo - barra.vista) <= 2 || barra.abajo < barra.vista, 'la barra queda abajo: ' + JSON.stringify(barra))
    afirmar((await js("[...document.querySelectorAll('.cuestionario button')].every((b) => !/Cancelar|Configurar después/.test(b.innerText))")), 'sin salida')
    await sinDesborde('pregunta 1')
    await captura('r2-pregunta')
    for (let i = 1; i <= 6; i++) {
      await p().esperarTexto(`Pregunta ${i} de 6`)
      if (i === 4) { await sinDesborde('pregunta 4'); for (const m of ['Deudas', 'Reserva para emergencias', 'Inversiones', 'Análisis de mi situación']) await p().e2e('marcar', m, true) }
      await p().e2e('click', i === 6 ? 'Revisar' : 'Siguiente')
    }
  })

  await g.paso('revisión compacta: lápices de 48px, «valor neutro» una sola vez; confirmar entra a Inicio con la navegación', async () => {
    await p().esperarTexto('Revisión de tu configuración')
    const l = await js("[...document.querySelectorAll('.revision.compacta li > button')].map((b) => { const r = b.getBoundingClientRect(); return { alto: r.height, dentro: r.right <= document.documentElement.clientWidth + 0.5 } })")
    afirmar(l.length === 7 && l.every((x) => x.alto >= 48 && x.dentro), 'lápices: ' + JSON.stringify(l))
    afirmar((await js("document.querySelectorAll('[data-sin-elegir]').length")) <= 1, 'una sola vez')
    await sinDesborde('revisión')
    await captura('r2-revision')
    await p().e2e('click', 'Confirmar')
    await p().esperarTexto('Registrar movimiento', 20000)
    afirmar(await navVisible(), 'la navegación debe volver')
  })

  await g.paso('repetir desde «Más»: pantalla completa y «✕» cancela, de vuelta a «Más» con la navegación', async () => {
    await irA('#/mas', 'Personalizar mi app')
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto('Partimos de tu configuración actual')
    afirmar(!(await navVisible()), 'sin navegación mientras dura')
    afirmar(await p().e2e('existe', 'Cancelar'), '«✕» se llama «Cancelar»')
    await p().e2e('click', 'Cancelar')
    await p().esperarTexto('Herramientas que usas de vez en cuando', 20000)
    afirmar(await navVisible(), 'la navegación debe volver')
  })

  await g.paso('chat vacío: privacidad, qué sabe hacer, sugerencias, y la entrada abajo sin tapar la navegación', async () => {
    await irA('#/chat', '¿Qué quieres probar?')
    const t = await texto()
    for (const s of ['Tus importes no salen de tu teléfono', 'no es asesoría financiera personalizada', 'Simular un gasto', '¿Qué mes será en 3 meses?', 'Modo guiado']) afirmar(t.includes(s), 'falta: ' + s)
    const abajo = await caja('.chat-abajo')
    const nav = await caja('nav.menu')
    afirmar(abajo.abajo <= nav.arriba + 2 && abajo.abajo >= nav.arriba - 40, `la entrada debe quedar sobre la navegación: ${JSON.stringify(abajo)} / ${JSON.stringify(nav)}`)
    await sinDesborde('chat vacío')
    await captura('r2-chat-vacio')
  })

  await g.paso('una sugerencia abre el modo guiado ya rellenado; consultar responde sin gastar consultas', async () => {
    await js('window.__env.length = 0')
    await p().e2e('click', '¿Qué mes será en 3 meses?')
    await p().esperarTexto('¿Qué quieres hacer?')
    afirmar((await js("document.querySelector('#guiado-meses').value")) === '3', 'meses rellenados')
    afirmar((await js("document.querySelector('.tarjeta-eleccion[aria-pressed=true]').innerText")).length > 0, 'una opción elegida')
    await dormir(600)
    await sinDesborde('hoja guiada')
    await captura('r2-chat-guiado')
    await js("document.querySelector('.chat-consultar').click()")
    for (let i = 0; i < 80 && !(await js("!!document.querySelector('.chat-respuesta')")); i++) await dormir(250)
    afirmar(await js("!!document.querySelector('.chat-respuesta .chat-principal') && !!document.querySelector('.chat-respuesta .chat-descargo')"), 'respuesta ordenada')
    afirmar(!(await js("!!document.querySelector('[role=dialog]')")), 'la hoja debía cerrarse')
    const env = await enviados()
    afirmar(!env.some((x) => x.includes('/asistente/mensajes')), 'el modo guiado no consulta al servicio: ' + JSON.stringify(env))
    await dormir(600)
    afirmar((await js('location.hash')) === '#/chat', 'sigue en el chat')
    afirmar((await texto()).includes('Otro mes'), 'ofrece seguir')
    await captura('r2-chat-respuesta')
  })

  await g.paso('«Atrás» del sistema cierra la hoja y deja el chat y la conversación', async () => {
    await tocar('[data-abrir-guiado]')
    await p().esperarTexto('¿Qué quieres hacer?')
    adb('shell', 'input', 'keyevent', '4')
    await dormir(1200)
    afirmar(!(await js("!!document.querySelector('[role=dialog]')")), 'la hoja cerrada')
    afirmar((await js('location.hash')) === '#/chat' && (await js("!!document.querySelector('.chat-respuesta')")), 'la conversación sigue')
  })

  await g.paso('con el teclado abierto, la caja de texto queda a la vista', async () => {
    const alto = await js('window.innerHeight')
    await tocar('#chat-texto')
    await dormir(2000)
    const abierto = adb('shell', 'dumpsys', 'input_method').includes('mInputShown=true')
    const d = await js("(() => { const r = document.querySelector('#chat-texto').getBoundingClientRect(); const v = window.visualViewport; return { abajo: r.bottom, visible: v.offsetTop + v.height, alto: window.innerHeight, antes: " + alto + ' } })()')
    console.log('      teclado abierto: ' + abierto + ' ' + JSON.stringify(d))
    afirmar(abierto, 'el teclado debía abrirse')
    afirmar(d.abajo <= d.visible + 1 && d.visible < d.antes - 100, 'la caja debía quedar por encima del teclado: ' + JSON.stringify(d))
    adb('shell', 'input', 'keyevent', '4')
    await dormir(1000)
  })

  await g.paso('una pregunta escrita recibe respuesta o aviso, y la caja queda libre', async () => {
    await js("(() => { const t = document.querySelector('#chat-texto'); Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(t, 'que mes sera dentro de 2 meses'); t.dispatchEvent(new Event('input', { bubbles: true })) })()")
    const antes = await js("document.querySelectorAll('.chat-mensaje').length")
    await js("document.querySelector('.chat-enviar').click()")
    for (let i = 0; i < 280 && !((await js("document.querySelectorAll('.chat-mensaje').length")) >= antes + 2 && !(await js("!!document.querySelector('.chat-escribiendo')"))); i++) await dormir(250)
    afirmar((await js("document.querySelectorAll('.chat-mensaje').length")) >= antes + 2, 'debía llegar una respuesta o un aviso')
    afirmar(!(await js("document.querySelector('#chat-texto').disabled")), 'la caja queda libre')
    await sinDesborde('chat con conversación')
    await captura('r2-chat-pregunta')
  })

  await g.paso('«Mis cuentas»: las explicaciones están en «ⓘ», la cifra sube y las donas siguen', async () => {
    await crear('/activos', { nombre: 'Cuenta', tipo: 'LIQUIDO', valor: '18500.00' })
    await crear('/activos', { nombre: 'Fondo', tipo: 'INVERSION', valor: '42000.00' })
    await crear('/deudas', { nombre: 'Tarjeta', tipo: 'TARJETA_CREDITO', saldoActual: '7200.00', pagoMensual: '600.00', activa: true })
    await irA('#/mas', 'Herramientas que usas de vez en cuando')
    await irA('#/patrimonio', 'Tu panorama de hoy')
    for (let i = 0; i < 60 && !(await js("!!document.querySelector('.dona[data-dona=activos] svg')")); i++) await dormir(250)
    await dormir(700)
    afirmar(!(await texto()).includes('FinSana no se conecta con bancos'), 'la explicación debía estar plegada')
    afirmar(await js("!!document.querySelector('.dona[data-dona=activos] svg') && !!document.querySelector('.dona[data-dona=deudas] svg')"), 'las donas')
    const info = await caja('.titulo-con-info summary')
    afirmar(info.alto >= 48 && info.ancho >= 48, '«ⓘ»: ' + JSON.stringify(info))
    await sinDesborde('Mis cuentas')
    await captura('r2-cuentas')
    await js("document.querySelector('.titulo-con-info summary').click()")
    await dormir(500)
    const t = await texto()
    afirmar(t.includes('FinSana no se conecta con bancos') && t.includes('los saldos actuales nunca se guardan solos como históricos'), 'los textos completos')
    await captura('r2-cuentas-info')
  })

  await g.paso('«Mi perfil»: sin cambios no hay «Guardar perfil»; sin datos dice «Aún no hay datos»; al cambiar aparece fijo y guarda', async () => {
    await irA('#/mi-perfil', 'Sugerencias de categoría')
    const t = await texto()
    afirmar(t.includes('Aún no hay datos') && !t.includes('0 %'), 'sin datos: ' + t.slice(0, 200))
    afirmar(!(await p().e2e('existe', 'Guardar perfil')), 'sin cambios no hay botón')
    await sinDesborde('Mi perfil')
    await captura('r2-perfil')
    await p().e2e('marcar', 'Detallada', true) // el primer uso quedó en «Sencilla»
    await dormir(500)
    const b = await caja('.perfil-nuevo .barra-accion')
    const nav = await caja('nav.menu')
    afirmar(b && b.abajo <= nav.arriba + 2 && b.arriba >= 0, `«Guardar perfil» fijo sobre la navegación: ${JSON.stringify(b)} / ${JSON.stringify(nav)}`)
    await captura('r2-perfil-cambios')
    await p().e2e('click', 'Guardar perfil')
    await p().esperarTexto('Perfil guardado.')
    afirmar(!(await p().e2e('existe', 'Guardar perfil')), 'guardado, el botón desaparece')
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
