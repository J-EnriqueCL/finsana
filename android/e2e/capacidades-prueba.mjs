// B2 en el EMULADOR, variante `prueba` (Supabase SIMULADO; sin red real ni credenciales reales): comprueba en una WebView REAL la capacidad de
// personalización que inyecta el lado nativo (`addDocumentStartJavaScript`) y la ruta `PUT /personalizacion/pospuesto` por el puente real.
// Solo OBSERVA: no cambia código de producto. Las cuentas son nuevas en cada ejecución (correos con sufijo numérico; no se borra nada).
// Uso: node e2e/capacidades-prueba.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  S, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarNativo, estado, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado,
} from './ayudas-prueba.mjs'

const g = new Guion('Capacidad de personalización y ruta «pospuesto» (WebView real de la variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n) }
const BETO = { correo: `beto${n}@ejemplo.test`, clave: 'clave-ficticia-B', uid: uidDeSimulado('beto', n) }
const p = () => S.p

/**
 * Entrada PROPIA: no pulsa ningún botón del cuestionario. Una cuenta sin perfil recibe la bienvenida (B3) en lugar de Inicio, y este guion observa la
 * capacidad y el estado «pospuesto», que «Configurar después» cambiaría. Espera, pues, cualquiera de las dos pantallas de la aplicación.
 */
async function entrarComo(correo, clave, uid) {
  await iniciarSesionPorLaPantalla(correo, clave)
  const { texto } = await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'la pantalla de datos con su barra nativa', 30000)
  afirmar(texto.includes(correo), 'la barra nativa debe mostrar el correo')
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(uid)}`), 'la barra debe mostrar el ID técnico de esa cuenta')
  afirmar(!texto.includes(uid), 'la barra nunca debe mostrar el UID')
  S.p = await conectarPrueba()
  await esperarPantallaDeLaApp()
}

/** Inicio o la bienvenida del cuestionario: sin pulsar nada en ninguna de las dos. */
async function esperarPantallaDeLaApp(ms = 20000) {
  const limite = Date.now() + ms
  let t = ''
  while (Date.now() < limite) {
    try { t = await S.p.e2e('texto') } catch { /* cargando */ }
    if (t.includes('Registrar movimiento') || t.includes('Vamos a ajustar FinSana a tu manera')) return
    await dormir(150)
  }
  throw new Error('No apareció ninguna pantalla de la aplicación: ' + t.slice(0, 300))
}

/** Una petición por el puente nativo REAL (el mismo canal que usa la interfaz), sin pasar por el cliente de la app. Devuelve {estado, cuerpo}. */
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
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify(url)}, cuerpo: ${JSON.stringify(cuerpo)} }))
  })`)

const capacidades = () => p().evaluar('JSON.stringify(window.finsanaCapacidades === undefined ? null : window.finsanaCapacidades)').then((t) => JSON.parse(t))
const URL = '/api/v1/personalizacion/pospuesto'

/** Fuerza la caída del renderizador: la app recrea la pantalla (una WebView NUEVA de la MISMA apertura de cuenta). */
async function recrearWebView() {
  await p().evaluar('window.__marcaDeDocumento = 1')
  try { await p().enviar('Page.crash') } catch { /* la conexión se cierra al caer el renderizador */ }
  cerrarPagina()
  await dormir(3000)
  let ultimo = 'sin intentos'
  for (let i = 0; i < 10; i++) {
    try {
      S.p = await conectarPrueba(15000)
      await esperarPantallaDeLaApp(15000) // sin posponer, la WebView nueva muestra la bienvenida; pospuesta, Inicio
      const marca = await p().evaluar('window.__marcaDeDocumento === undefined')
      afirmar(marca, 'debía ser un documento nuevo (la marca del anterior no debe existir)')
      return
    } catch (e) { ultimo = String(e.message ?? e); cerrarPagina(); await dormir(1500) }
  }
  throw new Error('No se recreó la WebView: ' + ultimo)
}

try {
  await g.paso('arranque limpio: transporte simulado y acceso de Ana (cuenta nueva)', async () => {
    await prepararTransporteSimulado()
    await entrarComo(ANA.correo, ANA.clave, ANA.uid)
  })

  await g.paso('la WebView de esta sesión soporta DOCUMENT_START_SCRIPT: la capacidad existe tras la carga (solo ese mecanismo la crea)', async () => {
    const ua = await p().evaluar('navigator.userAgent')
    console.log(`      WebView: ${ua.match(/Chrome\/[\d.]+/)?.[0] ?? ua}`)
    const c = await capacidades()
    afirmar(c !== null, 'window.finsanaCapacidades no existe: el script no se inyectó (¿sin soporte de DOCUMENT_START_SCRIPT?)')
    afirmar(await p().evaluar("'finsanaCapacidades' in window"), 'la propiedad debe estar en window')
    console.log(`      window.finsanaCapacidades = ${JSON.stringify(c)}`)
  })

  await g.paso('personalizacion es true y personalizacionPospuesta es false en una apertura nueva; deben estar exactamente personalizacion, personalizacionPospuesta, asistente y sugerencia', async () => {
    const c = await capacidades()
    afirmar(c.personalizacion === true, 'personalizacion debe ser true')
    afirmar(c.personalizacionPospuesta === false, 'personalizacionPospuesta debe ser false al abrir la cuenta')
    afirmar(JSON.stringify(Object.keys(c).sort()) === JSON.stringify(['asistente', 'personalizacion', 'personalizacionPospuesta', 'sugerencia']) && c.asistente === true && c.sugerencia === true, 'deben estar exactamente personalizacion, personalizacionPospuesta, asistente y sugerencia (las dos últimas =true, capacidades de la variante prueba): ' + Object.keys(c))
  })

  await g.paso('el objeto no puede reasignarse, borrarse ni modificarse (modo estricto lanza; modo normal lo ignora)', async () => {
    const r = await p().evaluar(`(() => {
      'use strict' // el modo estricto es léxico: las funciones de abajo deben nacer dentro de este bloque
      const original = window.finsanaCapacidades
      const d = Object.getOwnPropertyDescriptor(window, 'finsanaCapacidades')
      const estricto = (f) => { try { f(); return 'no lanzo' } catch (e) { return e.constructor.name } }
      const r = {
        descriptor: { writable: d.writable, configurable: d.configurable, enumerable: d.enumerable },
        congelado: Object.isFrozen(original),
        reasignarEstricto: estricto(() => { window.finsanaCapacidades = { personalizacion: false } }),
        borrarEstricto: estricto(() => { delete window.finsanaCapacidades }),
        modificarEstricto: estricto(() => { original.personalizacion = false }),
        agregarEstricto: estricto(() => { original.otra = 1 }),
        redefinir: estricto(() => { Object.defineProperty(window, 'finsanaCapacidades', { value: 1 }) }),
      }
      // modo NORMAL (sin 'use strict'): el código se crea con Function para que no herede el modo estricto
      r.tras_asignar_normal = new Function('window.finsanaCapacidades = { personalizacion: false }; return JSON.stringify(window.finsanaCapacidades)')()
      r.borrar_normal = new Function('return delete window.finsanaCapacidades')()
      r.sigue_existiendo = window.finsanaCapacidades === original
      return JSON.stringify(r)
    })()`)
    const o = JSON.parse(r)
    console.log('      ' + r)
    afirmar(o.descriptor.writable === false && o.descriptor.configurable === false, 'la propiedad debe ser no escribible y no configurable')
    afirmar(o.congelado === true, 'el objeto debe estar congelado')
    for (const k of ['reasignarEstricto', 'borrarEstricto', 'modificarEstricto', 'agregarEstricto', 'redefinir']) afirmar(o[k] === 'TypeError', `${k} debía lanzar TypeError: ${o[k]}`)
    afirmar(o.borrar_normal === false && o.sigue_existiendo === true, 'en modo normal el borrado debe devolver false y el objeto seguir igual')
    afirmar(JSON.parse(o.tras_asignar_normal).personalizacion === true, 'una asignación en modo normal no debe cambiar nada')
  })

  await g.paso('cuerpo, parámetros y otros métodos: 400 / 401, sin cambiar el estado de la apertura', async () => {
    for (const [cuerpo, url, etiqueta] of [['{}', URL, 'cuerpo {}'], ['{"uid":"x","generacion":1}', URL, 'cuerpo con UID y generación'], [null, URL + '?uid=x', 'parámetro']]) {
      const r = await pedir('PUT', url, cuerpo)
      afirmar(r.estado === 400, `${etiqueta}: se esperaba 400 y fue ${r.estado}`)
    }
    for (const m of ['GET', 'POST', 'PATCH']) {
      const r = await pedir(m, URL)
      afirmar(r.estado === 401, `${m}: se esperaba 401 (el control no permite otros métodos) y fue ${r.estado}`)
    }
    afirmar((await capacidades()).personalizacionPospuesta === false, 'ninguna de esas peticiones debe marcar pospuesto (en el documento actual)')
  })

  await g.paso('una WebView NUEVA de la misma apertura (renderizador caído) sigue con personalizacionPospuesta = false tras los rechazos', async () => {
    await recrearWebView()
    const c = await capacidades()
    afirmar(c !== null && c.personalizacion === true, 'la WebView recreada debe recibir la capacidad')
    afirmar(c.personalizacionPospuesta === false, 'los rechazos 400/401 no debían cambiar el estado de la apertura')
    const e = await estado()
    afirmar(e.estado === 'ACTIVA', 'la sesión debe seguir activa tras recrear la WebView: ' + JSON.stringify(e))
  })

  await g.paso('PUT /personalizacion/pospuesto sin cuerpo: 204 y sin contenido; repetida: 204 (idempotente)', async () => {
    const a = await pedir('PUT', URL)
    afirmar(a.estado === 204, `se esperaba 204 y fue ${a.estado}`)
    afirmar(a.cuerpo === null || a.cuerpo === undefined, 'la respuesta no debe llevar cuerpo: ' + a.cuerpo)
    const b = await pedir('PUT', URL)
    afirmar(b.estado === 204, `repetida: se esperaba 204 y fue ${b.estado}`)
  })

  await g.paso('tras posponer, una WebView NUEVA de la misma apertura expone personalizacionPospuesta = true (y personalizacion sigue true)', async () => {
    await recrearWebView()
    const c = await capacidades()
    afirmar(c !== null && c.personalizacion === true, 'la WebView recreada debe recibir la capacidad')
    afirmar(c.personalizacionPospuesta === true, 'tras posponer debía quedar true en la misma apertura: ' + JSON.stringify(c))
  })

  await g.paso('cerrar la cuenta y reabrir la MISMA: el estado vuelve a falso (apertura nueva)', async () => {
    await cerrarSesionNativo()
    await entrarComo(ANA.correo, ANA.clave, ANA.uid)
    const c = await capacidades()
    afirmar(c !== null && c.personalizacion === true, 'la capacidad debe estar en la apertura nueva')
    afirmar(c.personalizacionPospuesta === false, 'lo pospuesto no se hereda a la reapertura: ' + JSON.stringify(c))
  })

  await g.paso('Ana pospone otra vez; cierra; entra Beto (otra cuenta): no hereda lo pospuesto; Ana, al volver, tampoco', async () => {
    afirmar((await pedir('PUT', URL)).estado === 204, 'Ana debía poder posponer')
    await recrearWebView()
    afirmar((await capacidades()).personalizacionPospuesta === true, 'Ana debía quedar pospuesta')
    await cerrarSesionNativo()
    await entrarComo(BETO.correo, BETO.clave, BETO.uid)
    afirmar((await capacidades()).personalizacionPospuesta === false, 'Beto no debe heredar lo pospuesto por Ana')
    await cerrarSesionNativo()
    await entrarComo(ANA.correo, ANA.clave, ANA.uid)
    afirmar((await capacidades()).personalizacionPospuesta === false, 'Ana, al volver, empieza otra apertura sin posponer')
    await cerrarSesionNativo()
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
