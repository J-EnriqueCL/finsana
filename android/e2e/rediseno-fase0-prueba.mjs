// Rediseño, fase 0 (docs/plan-rediseño-visual.md) en el EMULADOR, variante `prueba` (Supabase SIMULADO): sin hueco sobre la cabecera, «Cambiar» entero en
// la revisión del cuestionario, sin «Respaldo» ni acceso web dentro de la app, y botones de opción del modo guiado a su tamaño. Cuenta NUEVA en cada
// ejecución (no se borra nada). Uso: node e2e/rediseno-fase0-prueba.mjs [carpeta-de-capturas]
import { Guion, afirmar, dormir } from './cdp.mjs'
import { S, cerrarPagina, cerrarSesionNativo, conectarPrueba, dump, esperarNativo, iniciarSesionPorLaPantalla, prepararTransporteSimulado, textos, uidDeSimulado } from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const g = new Guion('Rediseño, fase 0: fallos corregidos (variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 70}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 70) }
const p = () => S.p
const captura = async (nombre) => { if (!SALIDA) return; await dormir(500); await p().captura(`${SALIDA}/${nombre}.png`) }
const sinAccesoWeb = async () => {
  const h = await p().evaluar("({ clave: !!document.querySelector('input[type=password]'), texto: document.body.innerText })")
  afirmar(!h.clave && !h.texto.includes('Iniciar sesión') && !h.texto.includes('Crear una cuenta'), 'apareció el acceso web: ' + h.texto.slice(0, 200))
}

try {
  await g.paso('arranque: cuenta nueva en la bienvenida del cuestionario', async () => {
    await prepararTransporteSimulado()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'la pantalla de datos', 30000)
    S.p = await conectarPrueba()
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
  })

  await g.paso('sin hueco sobre la cabecera: la interfaz no vuelve a sumar los márgenes que ya aplica la pantalla nativa', async () => {
    const m = await p().evaluar("({ clase: document.documentElement.classList.contains('app-nativa'), arriba: getComputedStyle(document.body).paddingTop, cabecera: document.querySelector('header.barra').getBoundingClientRect().top })")
    afirmar(m.clase && m.arriba === '0px' && Math.abs(m.cabecera) < 1, JSON.stringify(m))
    await captura('f0-cabecera')
  })

  await g.paso('revisión del cuestionario: ningún «Cambiar» se parte en dos renglones', async () => {
    await p().e2e('click', 'Empezar')
    for (let i = 1; i <= 5; i++) { await p().esperarTexto(`Pregunta ${i} de 6`); await p().e2e('click', 'Siguiente') }
    await p().esperarTexto('Pregunta 6 de 6')
    await p().e2e('click', 'Revisar')
    await p().esperarTexto('Revisión de tu configuración')
    const b = await p().evaluar(`[...document.querySelectorAll('.revision li > button')].map((x) => { const r = document.createRange(); r.selectNodeContents(x); const c = x.getBoundingClientRect()
      return { texto: x.innerText, renglones: new Set([...r.getClientRects()].map((q) => Math.round(q.top))).size, cabe: c.right <= document.documentElement.clientWidth + 0.5 } })`)
    afirmar(b.length >= 5 && b.every((x) => x.texto === 'Cambiar' && x.renglones === 1 && x.cabe), JSON.stringify(b))
    await captura('f0-revision')
    await p().e2e('click', 'Cancelar')
    await p().esperarTexto('Registrar movimiento', 20000)
  })

  await g.paso('«Más» no ofrece «Respaldo» en esta variante', async () => {
    await p().e2e('click', 'Más')
    await p().esperarTexto('Herramientas que usas de vez en cuando')
    afirmar(!(await p().evaluar("!!document.querySelector('a[href$=\"/respaldo\"]')")), 'sigue el enlace a Respaldo')
    afirmar(!(await p().e2e('texto')).includes('Guarda una copia de tus datos'), 'sigue la tarjeta de Respaldo')
    await captura('f0-mas')
  })

  await g.paso('abrir #/respaldo a la fuerza: aviso con «Volver», sin acceso web y con la sesión intacta', async () => {
    await p().evaluar("location.hash = '#/respaldo'")
    await p().esperarTexto('No disponible aquí')
    await sinAccesoWeb()
    afirmar(textos(dump()).includes('Cerrar sesión'), 'la pantalla de datos debía seguir abierta')
    await captura('f0-respaldo-no-disponible')
    await p().e2e('click', 'Volver')
    await p().esperarTexto('Herramientas que usas de vez en cuando')
    afirmar((await p().evaluar('location.hash')) === '#/mas', 'Volver debía regresar a «Más»')
    const r = await p().evaluar(`new Promise((res) => { const pu = window.finsanaNativo, previo = pu.onmessage; pu.onmessage = (e) => { const s = JSON.parse(e.data); if (s.id === 'f0') { pu.onmessage = previo; res(s.estado) } else if (previo) previo(e) }
      pu.postMessage(JSON.stringify({ id: 'f0', metodo: 'GET', url: '/api/v1/auth/yo', cuerpo: null })) })`)
    afirmar(r === 200, 'GET /auth/yo debía seguir respondiendo 200: ' + r)
  })

  await g.paso('modo guiado del chat: los botones de opción tienen su tamaño y el texto va junto a ellos', async () => {
    await p().evaluar("location.hash = '#/chat'")
    await p().esperarTexto('Tu pregunta')
    await p().e2e('click', 'Modo guiado')
    await p().esperarTexto('¿Qué quieres hacer?')
    const o = await p().evaluar(`[...document.querySelectorAll('.chat-opcion')].map((l) => { const i = l.querySelector('input').getBoundingClientRect(), c = l.getBoundingClientRect(), r = document.createRange(); r.selectNodeContents(l.childNodes[l.childNodes.length - 1])
      const t = r.getBoundingClientRect(); return { ancho: Math.round(i.width), alto: Math.round(i.height), desde: Math.round(i.left - c.left), hueco: Math.round(t.left - i.right), fila: Math.round(c.height) } })`)
    afirmar(o.length >= 4 && o.every((x) => x.ancho <= 24 && x.alto <= 24 && x.desde <= 4 && x.hueco >= 0 && x.hueco <= 24 && x.fila >= 44), JSON.stringify(o))
    await p().evaluar("document.querySelector('.chat-guiado').scrollIntoView({ block: 'start' })")
    await captura('f0-chat-guiado')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { await cerrarSesionNativo() } catch { /* sin sesión abierta */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
