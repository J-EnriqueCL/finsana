// B3 en el EMULADOR, variante `prueba` (Supabase SIMULADO): el botón «Atrás» del SISTEMA Android durante el cuestionario, en la interfaz y la WebView
// REALES. Solo OBSERVA (no cambia el producto) y sigue aunque un escenario falle, para reportar todos los hallazgos juntos.
// Cada paso del cuestionario es una entrada del historial (#/personalizar?paso=P2): «Atrás» y «Adelante» del sistema los recorren igual que los botones.
// Esperado: desde una pregunta, «Atrás» regresa a la pregunta anterior; desde la revisión, a la pregunta 6; desde la bienvenida, el comportamiento ya
// definido de la app (`FinanzasPruebaActivity.retroceder`): en la raíz manda la app a segundo plano SIN cancelar, escribir ni cerrar la sesión; si
// se llegó desde Más, regresa a Más. Salir del cuestionario deja el historial limpio. Cada escenario parte de un arranque limpio con una cuenta NUEVA
// (si «Atrás» saca la app de primer plano, no hay forma nativa de volver a la pantalla de datos sin cerrar el proceso). Uso: node e2e/cuestionario-atras.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  PAQ, S, adb, cerrarPagina, conectarPrueba, esperarNativo, estado, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado,
} from './ayudas-prueba.mjs'

const g = new Guion('Botón «Atrás» del sistema durante el cuestionario (WebView real de la variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const cuenta = (k) => ({ correo: `ana${n + 20 + k}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 20 + k) })
const p = () => S.p
const BIENVENIDA = 'Vamos a ajustar FinSana a tu manera'

const atrasDelSistema = () => adb('shell', 'input', 'keyevent', '4')
const texto = () => p().e2e('texto')
/**
 * Un toque REAL del usuario: Chromium solo cuenta como entradas «de ida y vuelta» del historial las que nacen con activación de usuario (las que no, «Atrás»
 * las salta). Un `element.click()` lanzado desde CDP no la tiene, un toque real sí: por eso los clics que empujan un paso se evalúan con `userGesture`.
 */
async function conGesto(llamada) {
  await p().e2e('existe', 'x') // asegura que las ayudas están inyectadas
  const r = await p().enviar('Runtime.evaluate', { expression: llamada, userGesture: true, returnByValue: true })
  if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? r.exceptionDetails.text)
}
const clic = (t) => conGesto(`window.__e2e.click(${JSON.stringify(t)})`)
const clicContiene = (t) => conGesto(`window.__e2e.clickContiene(${JSON.stringify(t)})`)
const enPrimerPlano = () => adb('shell', 'dumpsys', 'activity', 'activities').split(/\r?\n/).some((l) => /(mResumedActivity|topResumedActivity)/.test(l) && l.includes('FinanzasPruebaActivity'))

async function esperarEnPrimerPlano(esperado, ms = 6000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    if (enPrimerPlano() === esperado) return true
    await dormir(250)
  }
  return false
}

/** Arranque limpio y acceso con una cuenta nueva; deja la bienvenida del cuestionario en pantalla, con un registro de lo que la interfaz envía. */
async function arrancar(c) {
  cerrarPagina()
  await prepararTransporteSimulado()
  await iniciarSesionPorLaPantalla(c.correo, c.clave)
  const { texto: t } = await esperarNativo((_x, x) => x.includes('Cerrar sesión') && x.includes('ID técnico de la base'), 'la pantalla de datos', 30000)
  afirmar(t.includes(`ID técnico de la base: ${huellaCorta(c.uid)}`), 'el ID técnico debe ser el de esta cuenta')
  S.p = await conectarPrueba()
  await S.p.esperarTexto(BIENVENIDA, 20000)
  await p().evaluar(`(() => { window.__env = []; const pu = window.finsanaNativo; const o = pu.postMessage.bind(pu); pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__env.push(s.metodo + ' ' + s.url) } catch {} return o(m) }; return true })()`)
  afirmar(enPrimerPlano(), 'la app debía estar en primer plano')
}

const resultados = []
async function escenario(nombre, f) {
  try {
    await g.paso(nombre, f)
    resultados.push(true)
  } catch {
    resultados.push(false)
  }
}

try {
  await escenario('desde la pregunta 2, «Atrás» del sistema regresa a la pregunta 1 (con su respuesta); «Adelante» vuelve a la 2 (con la suya); el botón «Atrás» de la pantalla hace lo mismo', async () => {
    await arrancar(cuenta(1))
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await p().e2e('marcar', 'Principiante', true)
    await clic('Siguiente')
    await p().esperarTexto('Pregunta 2 de 6')
    await p().e2e('marcar', 'Salir de deudas', true)
    atrasDelSistema()
    await dormir(1500)
    afirmar(enPrimerPlano(), 'la app salió de primer plano en lugar de regresar a la pregunta anterior')
    afirmar((await texto()).includes('Pregunta 1 de 6'), 'debía mostrarse la pregunta 1; se ve: ' + (await texto()).slice(0, 120))
    afirmar((await p().evaluar("document.querySelector('input[name=conocimiento]:checked')?.closest('label')?.innerText")) === 'Principiante', 'la respuesta de la pregunta 1 debía conservarse')
    await p().evaluar('history.forward()') // «Adelante» del sistema: recorre los pasos ya visitados
    await p().esperarTexto('Pregunta 2 de 6')
    afirmar((await p().evaluar("document.querySelector('input[name=enfoque]:checked')?.closest('label')?.innerText")) === 'Salir de deudas', 'la respuesta de la pregunta 2 debía conservarse')
    await clic('Siguiente')
    await p().esperarTexto('Pregunta 3 de 6')
    await clic('Atrás') // el botón de la pantalla usa el mismo mecanismo
    await p().esperarTexto('Pregunta 2 de 6')
    atrasDelSistema()
    await p().esperarTexto('Pregunta 1 de 6')
    atrasDelSistema() // de la pregunta 1 a la bienvenida
    await p().esperarTexto(BIENVENIDA)
    afirmar(enPrimerPlano(), 'de la pregunta 1 a la bienvenida la app debía seguir en primer plano')
  })

  await escenario('desde la revisión, «Atrás» del sistema regresa a la pregunta 6 y la app sigue en primer plano', async () => {
    await arrancar(cuenta(2))
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    for (let i = 1; i <= 5; i++) { await clic('Siguiente'); await p().esperarTexto(`Pregunta ${i + 1} de 6`) }
    await clic('Revisar')
    await p().esperarTexto('Revisión de tu configuración')
    atrasDelSistema()
    await dormir(1500)
    const sigue = enPrimerPlano()
    afirmar(sigue, 'la app salió de primer plano en lugar de regresar a la pregunta 6')
    afirmar((await texto()).includes('Pregunta 6 de 6'), 'debía mostrarse la pregunta 6')
  })

  await escenario('desde la bienvenida, «Atrás» manda la app a segundo plano sin cancelar, escribir ni cerrar la sesión (comportamiento ya definido de la raíz)', async () => {
    await arrancar(cuenta(3))
    atrasDelSistema()
    afirmar(await esperarEnPrimerPlano(false), 'desde la bienvenida la app debía pasar a segundo plano')
    const e = await estado()
    afirmar(e.estado === 'ACTIVA' && e.pantallaDeDatos === 'true', 'la sesión y la pantalla de datos debían seguir vivas: ' + JSON.stringify(e))
    afirmar((await texto()).includes(BIENVENIDA), 'el documento sigue vivo con la bienvenida')
    const env = await p().evaluar('window.__env.slice()')
    afirmar(!env.some((x) => x.startsWith('PUT')), 'no debe haberse escrito nada ni pospuesto: ' + JSON.stringify(env))
  })

  await escenario('si se llegó desde Más, «Atrás» desde la bienvenida regresa a Más (no a segundo plano)', async () => {
    await arrancar(cuenta(4))
    await clic('Configurar después')
    await p().esperarTexto('Registrar movimiento', 20000)
    await clic('Más')
    await p().esperarTexto('Personalizar mi app')
    await clicContiene('Personalizar mi app')
    await p().esperarTexto(BIENVENIDA)
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    atrasDelSistema()
    await p().esperarTexto(BIENVENIDA)
    atrasDelSistema()
    await dormir(1500)
    afirmar(enPrimerPlano(), 'la app debía seguir en primer plano')
    afirmar((await texto()).includes('Herramientas que usas de vez en cuando'), 'debía regresar a Más; se ve: ' + (await texto()).slice(0, 120))
  })

  await escenario('cancelar a media pregunta deja el historial limpio: «Atrás» desde Inicio no vuelve a un paso del cuestionario', async () => {
    await arrancar(cuenta(5))
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await clic('Siguiente')
    await p().esperarTexto('Pregunta 2 de 6')
    await clic('Siguiente')
    await p().esperarTexto('Pregunta 3 de 6')
    await p().evaluar("window.__env.length = 0")
    await clic('Cancelar')
    await p().esperarTexto('Registrar movimiento', 20000)
    const env = await p().evaluar('window.__env.slice()')
    afirmar(!env.some((x) => x.startsWith('PUT')), 'cancelar no escribe ni pospone: ' + JSON.stringify(env))
    atrasDelSistema()
    afirmar(await esperarEnPrimerPlano(false), 'desde Inicio «Atrás» debía mandar la app a segundo plano; si no, volvió a un paso del cuestionario')
    const e = await estado()
    afirmar(e.estado === 'ACTIVA', 'la sesión debía seguir activa: ' + JSON.stringify(e))
  })
} finally {
  cerrarPagina()
  try { adb('shell', 'am', 'force-stop', PAQ) } catch { /* ya cerrada */ }
  const ok = g.resumen() && resultados.every(Boolean)
  process.exit(ok ? 0 : 1)
}
