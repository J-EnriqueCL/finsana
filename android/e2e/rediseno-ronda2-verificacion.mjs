// Rediseño, ronda 2: lo que `rediseno-ronda2-prueba` no cubre, en el EMULADOR, variante `prueba` (Supabase SIMULADO): cuestionario cerrado a medias,
// cancelación al repetirlo, cuenta que ya tiene perfil, escritura con el teclado abierto, indicador de espera, tema oscuro y «quitar animaciones».
// Cuenta NUEVA en cada ejecución (no se borra nada). Cambia ajustes del emulador y los restaura al terminar.
// Uso: node e2e/rediseno-ronda2-verificacion.mjs [carpeta-de-capturas]   (variables ESCALA, por omisión 1.0; MODO = claro | oscuro | sin-animaciones)
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  PAQ, S, adb, cerrarPagina, cerrarSesionNativo, completarPrimerUso, conectarPrueba, dump, esperarCuentaAbierta, esperarNativo, hayCuentaAbierta,
  iniciarSesionPorLaPantalla, nodos, prepararTransporteSimulado, uidDeSimulado,
} from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const ESCALA = process.env.ESCALA ?? '1.0'
const MODO = process.env.MODO ?? 'claro'
const ANIMACIONES = ['window_animation_scale', 'transition_animation_scale', 'animator_duration_scale']
const g = new Guion(`Rediseño, ronda 2, verificación (variante prueba, Supabase simulado, emulador, letra ${ESCALA}, modo ${MODO})`)
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 90}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 90) }
const BIENVENIDA = 'Vamos a ajustar FinSana a tu manera'
const p = () => S.p
const js = (e) => p().evaluar(e)
const texto = () => p().e2e('texto')
const captura = async (nombre) => { if (!SALIDA) return; await dormir(500); await p().captura(`${SALIDA}/${nombre}-${MODO}-${ESCALA}.png`) }
const irA = async (hash, esperado) => { await js(`location.hash = ${JSON.stringify(hash)}`); await p().esperarTexto(esperado, 20000); await dormir(500) }
const pedir = (metodo, url) =>
  js(`new Promise((resolver) => {
    const puente = window.finsanaNativo, id = 'e2e' + Math.random().toString(36).slice(2, 10), previo = puente.onmessage
    const cortar = setTimeout(() => { puente.onmessage = previo; resolver({ estado: 'timeout' }) }, 15000)
    puente.onmessage = (e) => { const s = JSON.parse(e.data); if (s.id === id) { clearTimeout(cortar); puente.onmessage = previo; resolver({ estado: s.estado, cuerpo: s.cuerpo }) } else if (previo) previo(e) }
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify('/api/v1' + url)}, cuerpo: null }))
  })`)
const perfil = async () => { const r = await pedir('GET', '/perfil'); afirmar(r.estado === 200, 'GET /perfil ' + r.estado); return JSON.parse(r.cuerpo) }
const tocar = async (selector) => {
  const m = await js(`(() => { const r = document.querySelector(${JSON.stringify(selector)}).getBoundingClientRect(); return { x: (r.left + r.width / 2) * devicePixelRatio, y: (r.top + r.height / 2) * devicePixelRatio } })()`)
  const web = /class="android\.webkit\.WebView"[^>]*bounds="\[(\d+),(\d+)\]/.exec(dump())
  afirmar(web, 'no se encontró la WebView')
  adb('shell', 'input', 'tap', String(Math.round(Number(web[1]) + m.x)), String(Math.round(Number(web[2]) + m.y)))
  await dormir(600)
}

/** Cierra la app a la fuerza y la vuelve a abrir; entra con la contraseña solo si la sesión no se restauró sola. */
async function reabrir() {
  cerrarPagina()
  adb('shell', 'am', 'force-stop', PAQ)
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'transporte-falso')
  await dormir(2500)
  adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
  const { xml } = await esperarNativo((x, t) => hayCuentaAbierta(x) || (t.includes('Versión de prueba') && nodos(x).some((k) => k.class === 'android.widget.EditText' && k.enabled === 'true')), 'la pantalla de datos o la de acceso', 30000)
  const restaurada = hayCuentaAbierta(xml)
  if (!restaurada) await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
  await esperarCuentaAbierta('la pantalla de datos', 30000)
  S.p = await conectarPrueba()
  console.log('      sesión restaurada sin contraseña: ' + restaurada)
}

const previos = Object.fromEntries(ANIMACIONES.map((a) => [a, adb('shell', 'settings', 'get', 'global', a)]))

try {
  await g.paso(`ajustes del emulador: letra ${ESCALA}, modo ${MODO}; cuenta sin perfil → cuestionario a pantalla completa, sin «✕» ni navegación`, async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', ESCALA)
    adb('shell', 'cmd', 'uimode', 'night', MODO === 'oscuro' ? 'yes' : 'no')
    for (const a of ANIMACIONES) adb('shell', 'settings', 'put', 'global', a, MODO === 'sin-animaciones' ? '0' : '1')
    await prepararTransporteSimulado()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    await esperarCuentaAbierta('la pantalla de datos', 30000)
    S.p = await conectarPrueba()
    await p().esperarTexto(BIENVENIDA, 20000)
    // La app de prueba conserva el tema que dejó otro guion (p. ej. `tema-prueba` lo deja en «oscuro»); este guion supone que sigue al sistema. Se devuelve a
    // «sistema» por el MISMO canal que usa la pantalla de apariencia, sin tocar archivos.
    if ((await js("document.documentElement.getAttribute('data-tema')")) !== null) {
      await js("window.finsanaApariencia.postMessage('sistema'); document.documentElement.removeAttribute('data-tema'); 1")
      console.log('      el tema guardado no era «sistema»: se devolvió a «sistema» por el canal de la app')
      await dormir(500)
    }
    const m = await js("({ oscuro: matchMedia('(prefers-color-scheme: dark)').matches, quieto: matchMedia('(prefers-reduced-motion: reduce)').matches, fondo: getComputedStyle(document.body).backgroundColor })")
    console.log('      ' + JSON.stringify(m))
    afirmar(m.oscuro === (MODO === 'oscuro'), 'el tema no sigue al sistema: ' + JSON.stringify(m))
    afirmar(m.quieto === (MODO === 'sin-animaciones'), '«quitar animaciones» no llega a la interfaz: ' + JSON.stringify(m))
    const luz = m.fondo.match(/\d+/g).slice(0, 3).reduce((s, x) => s + Number(x), 0) / 3
    afirmar(MODO === 'oscuro' ? luz < 80 : luz > 180, 'fondo inesperado: ' + m.fondo)
    afirmar(!(await p().e2e('existe', 'Cancelar')) && !(await js("!!document.querySelector('.cuestionario-arriba button')")), 'la primera vez no hay «✕»')
    afirmar(!(await js("!!document.querySelector('nav.menu') || !!document.querySelector('header.barra')")), 'sin navegación')
    await captura('v-bienvenida')
  })

  await g.paso('cerrado a medias (dos respuestas): no se guarda nada y al volver empieza de nuevo, sin las respuestas', async () => {
    await p().e2e('click', 'Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await p().e2e('marcar', 'Principiante', true)
    await p().e2e('click', 'Siguiente')
    await p().esperarTexto('Pregunta 2 de 6')
    await p().e2e('marcar', 'Salir de deudas', true)
    await captura('v-a-medias')
    await reabrir()
    await p().esperarTexto(BIENVENIDA, 20000)
    afirmar((await perfil()).configurado === false, 'no debía guardarse ningún perfil')
    await p().e2e('click', 'Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    afirmar(!(await js("!!document.querySelector('input[name=conocimiento]:checked')")), 'la respuesta anterior no debía conservarse')
    await js('history.back()')
    await p().esperarTexto(BIENVENIDA)
  })

  await g.paso('completado: queda un perfil; al cerrar y abrir la app, y al salir y volver a entrar, NO aparece el cuestionario', async () => {
    await completarPrimerUso(p())
    afirmar((await perfil()).configurado === true, 'debía quedar guardado')
    await reabrir()
    await p().esperarTexto('Registrar movimiento', 20000)
    afirmar(!(await texto()).includes(BIENVENIDA), 'no debía pedirse otra vez')
    cerrarPagina()
    await cerrarSesionNativo()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    await esperarCuentaAbierta('la pantalla de datos', 30000)
    S.p = await conectarPrueba()
    await p().esperarTexto('Registrar movimiento', 20000)
    afirmar((await js('location.hash')) !== '#/personalizar', 'no debía ir al cuestionario')
    await captura('v-con-perfil')
  })

  await g.paso('desde «Más» se repite y «✕» cancela, aun con una respuesta cambiada: el perfil queda igual', async () => {
    const antes = await perfil()
    await irA('#/mas', 'Personalizar mi app')
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto('Partimos de tu configuración actual')
    await captura('v-repetir')
    await p().e2e('click', 'Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await p().e2e('click', 'Siguiente')
    await p().esperarTexto('Pregunta 2 de 6')
    await p().e2e('marcar', 'Salir de deudas', true)
    afirmar(await p().e2e('existe', 'Cancelar'), '«✕» presente')
    await p().e2e('click', 'Cancelar')
    await p().esperarTexto('Herramientas que usas de vez en cuando', 20000)
    afirmar(JSON.stringify(await perfil()) === JSON.stringify(antes), 'cancelar no debía cambiar el perfil')
  })

  await g.paso('chat: escribir con el teclado abierto deja a la vista lo escrito y el botón de enviar', async () => {
    await irA('#/chat', '¿Qué quieres probar?')
    await captura('v-chat-vacio')
    const alto = await js('window.innerHeight')
    await tocar('#chat-texto')
    await dormir(2000)
    adb('shell', 'input', 'text', 'que%smes%ssera%sdentro%sde%s2%smeses')
    await dormir(1500)
    const abierto = adb('shell', 'dumpsys', 'input_method').includes('mInputShown=true')
    const d = await js("(() => { const t = document.querySelector('#chat-texto'), c = t.getBoundingClientRect(), b = document.querySelector('.chat-enviar').getBoundingClientRect(); return { valor: t.value, arriba: c.top, abajo: c.bottom, boton: b.bottom, alto: window.innerHeight } })()")
    console.log('      teclado abierto: ' + abierto + ' ' + JSON.stringify(d) + ' (antes ' + alto + ')')
    afirmar(abierto && d.alto < alto - 100, 'el teclado debía abrirse y encoger la pantalla')
    afirmar(d.valor.toLowerCase() === 'que mes sera dentro de 2 meses', 'lo escrito: ' + d.valor) // el teclado pone la primera mayúscula
    afirmar(d.arriba >= 0 && d.abajo <= d.alto + 1 && d.boton <= d.alto + 1, 'tapado: ' + JSON.stringify(d))
    await captura('v-chat-teclado')
  })

  await g.paso('chat: mientras espera hay tres puntos y un texto para lector de pantalla; ' + (MODO === 'sin-animaciones' ? 'SIN animación' : 'animados'), async () => {
    // Solo se RETRASA la respuesta del servicio simulado para poder ver la espera; su contenido no se toca.
    await js(`(() => { const pu = window.finsanaNativo, ids = new Set(); const o = pu.postMessage.bind(pu); pu.postMessage = (m) => { try { const s = JSON.parse(m); if (String(s.url).includes('/asistente/mensajes')) ids.add(s.id) } catch {} return o(m) }; const previo = pu.onmessage; pu.onmessage = (e) => { let id; try { id = JSON.parse(e.data).id } catch {} if (ids.has(id)) { setTimeout(() => previo(e), 8000); return } return previo(e) }; return true })()`)
    await js("document.querySelector('.chat-enviar').click()")
    await dormir(1200)
    // Al enviar, la caja se deshabilita y el teclado se cierra solo; un «Atrás» de más sacaría del chat.
    if (adb('shell', 'dumpsys', 'input_method').includes('mInputShown=true')) { adb('shell', 'input', 'keyevent', '4'); await dormir(1200) }
    afirmar((await js('location.hash')) === '#/chat', 'debía seguir en el chat')
    const e = await js("(() => { const x = document.querySelector('.chat-escribiendo'); if (!x) return null; const pts = [...x.querySelectorAll('span[aria-hidden]')]; x.scrollIntoView({ block: 'center' }); return { rol: x.getAttribute('role'), puntos: pts.length, animacion: pts.map((q) => getComputedStyle(q).animationName), lector: x.textContent.trim(), alto: x.getBoundingClientRect().height } })()")
    console.log('      ' + JSON.stringify(e))
    afirmar(e && e.rol === 'status' && e.puntos === 3 && e.alto > 0 && e.lector.includes('Consultando'), 'indicador: ' + JSON.stringify(e))
    afirmar(e.animacion.every((a) => (MODO === 'sin-animaciones' ? a === 'none' : a !== 'none')), 'animación: ' + JSON.stringify(e.animacion))
    await captura('v-chat-espera')
    for (let i = 0; i < 80 && (await js("!!document.querySelector('.chat-escribiendo')")); i++) await dormir(250)
    afirmar(!(await js("!!document.querySelector('.chat-escribiendo')")) && (await js("document.querySelectorAll('.chat-mensaje').length")) >= 2, 'debía llegar la respuesta o el aviso')
    await captura('v-chat-respuesta')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0') } catch { /* nada */ }
  try { adb('shell', 'cmd', 'uimode', 'night', 'no') } catch { /* nada */ }
  for (const a of ANIMACIONES) try { if (previos[a] === 'null') adb('shell', 'settings', 'delete', 'global', a); else adb('shell', 'settings', 'put', 'global', a, previos[a]) } catch { /* nada */ }
  try { if (hayCuentaAbierta(dump())) await cerrarSesionNativo() } catch { /* sin sesión */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
