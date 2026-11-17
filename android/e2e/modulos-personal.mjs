// B4a en el EMULADOR, app PERSONAL (build de depuración; parte de `pm clear`, como los demás guiones de la app personal): aunque el perfil tenga módulos
// APAGADOS, SIN la capacidad de personalización la interfaz se comporta exactamente como hoy: ningún acceso de creación se retira, Mis cuentas abre en
// «Deudas», «Inicio» no trae atajo ni condiciona «Analizar», y «Más» no trae «Funciones desactivadas» ni «Personalizar mi app». Solo OBSERVA.
// Uso: node e2e/modulos-personal.mjs
import { Guion, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const g = new Guion('Sin capacidad, con módulos apagados en el perfil: la interfaz se comporta como siempre (app personal, interfaz real, emulador)')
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
  await p.esperarTexto(esperado)
}
const pestanas = () => p.evaluar(`[...document.querySelectorAll('[role=tab]')].map((b) => [b.innerText.trim(), b.getAttribute('aria-selected') === 'true'])`)
const existeBoton = (t) => p.e2e('existe', t)

try {
  await g.paso('la app personal arranca de cero; con Deudas, Reserva, Inversiones y Análisis APAGADOS en el perfil y datos de cada módulo', async () => {
    reiniciarApp({ limpiarDatos: true })
    await dormir(1500)
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    afirmar((await p.evaluar('typeof window.finsanaCapacidades')) === 'undefined', 'sin capacidad')
    await p.evaluar(`(() => {
      window.__enviados = []
      const pu = window.finsanaNativo
      const orig = pu.postMessage.bind(pu)
      pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__enviados.push(s.metodo + ' ' + s.url) } catch { /* ignorar */ } return orig(m) }
      return true
    })()`)
    const hoy = (await api('GET', '/contexto')).fechaNegocio
    const deuda = await api('POST', '/deudas', { nombre: 'Tarjeta E2E', tipo: 'TARJETA_CREDITO', saldoActual: '1000.00', pagoMensual: '100.00', activa: true })
    await api('POST', '/activos', { nombre: 'Caja E2E', tipo: 'LIQUIDO', valor: '500.00' })
    await api('POST', '/activos', { nombre: 'Fondo E2E', tipo: 'INVERSION', valor: '2000.00' })
    await api('POST', '/movimientos', { tipo: 'PAGO_DEUDA', monto: '50.00', fecha: hoy, deudaId: deuda.id })
    await api('PUT', '/perfil', { enfoque: 'DEUDAS', vista: 'DETALLADA', explicacion: 'VARIAS_OPCIONES', moduloGastos: true, moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false })
    afirmar((await api('GET', '/perfil')).configurado === true, 'el perfil debía quedar guardado')
  })

  await g.paso('Mis cuentas abre en «Deudas» con las tres pestañas y conserva «Nueva deuda» (el perfil no cambia nada sin capacidad)', async () => {
    await irA('#/patrimonio', 'Mis cuentas')
    await p.esperarTexto('Tarjeta E2E')
    afirmar(JSON.stringify(await pestanas()) === JSON.stringify([['Deudas', true], ['Activos y reserva', false], ['Otros pasivos', false]]), 'pestañas: ' + JSON.stringify(await pestanas()))
    afirmar(await existeBoton('Nueva deuda'), '«Nueva deuda» debe seguir')
    afirmar(!(await p.evaluar("!!document.querySelector('[data-sin-alta]')")), 'sin avisos de módulo apagado')
  })

  await g.paso('Activos: «Marcar como reserva» sigue y «Nuevo activo» ofrece «Inversión»', async () => {
    await p.e2e('click', 'Activos y reserva')
    await p.esperarTexto('Fondo E2E')
    afirmar(await existeBoton('Marcar como reserva'), '«Marcar como reserva» debe seguir')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarTexto('Nuevo activo')
    const tipos = await p.evaluar(`(() => { const l = [...document.querySelectorAll('label')].find((x) => x.innerText.trim().startsWith('Tipo')); return [...l.querySelector('select').options].map((o) => o.value) })()`)
    afirmar(tipos.includes('INVERSION'), 'tipos: ' + JSON.stringify(tipos))
    await p.e2e('click', 'Cancelar')
  })

  await g.paso('Movimientos: «Nuevo movimiento» ofrece «Pago de deuda»', async () => {
    await irA('#/movimientos', 'Movimientos')
    await p.e2e('click', 'Nuevo movimiento')
    await p.esperarCampo('Monto')
    const tipos = await p.evaluar(`[...document.querySelectorAll('form label')].filter((l) => l.innerText.trim().startsWith('Tipo')).map((l) => [...l.querySelector('select').options].map((o) => o.value))`)
    afirmar(JSON.stringify(tipos) === JSON.stringify([['INGRESO', 'GASTO', 'PAGO_DEUDA']]), 'tipos: ' + JSON.stringify(tipos))
    await p.e2e('click', 'Cancelar')
  })

  await g.paso('Inicio: sin atajo del enfoque y el botón «Analizar» sigue (no se condiciona al perfil)', async () => {
    await irA('#/', 'Registrar movimiento')
    await dormir(800)
    afirmar(!(await p.evaluar("!!document.querySelector('[data-atajo]')")), 'no debe haber atajo del enfoque')
    afirmar(await p.evaluar("[...document.querySelectorAll('a')].some((a) => a.innerText.trim().startsWith('Analizar '))"), 'el botón «Analizar» debe seguir')
    afirmar(!(await p.evaluar("!!document.querySelector('[data-no-disponible=analizar]')")), 'no debe haber aviso en Inicio')
  })

  await g.paso('Más: nada nuevo (solo el «No disponible» que ya existía); #/funciones-desactivadas y #/personalizar llevan a Inicio', async () => {
    await irA('#/mas', 'Herramientas que usas de vez en cuando')
    await p.esperarTexto('No disponible') // el perfil se lee de forma asíncrona, como siempre
    const t = await p.e2e('texto')
    afirmar(!t.includes('Funciones desactivadas') && !t.includes('Personalizar mi app') && !t.includes('Ver análisis guardados'), 'nada nuevo en Más: ' + t.slice(0, 300))
    afirmar(t.includes('No disponible'), 'el «No disponible» que ya existía sigue')
    for (const ruta of ['#/funciones-desactivadas', '#/personalizar']) {
      await p.evaluar(`location.hash = ${JSON.stringify(ruta)}`)
      await p.esperarTexto('Registrar movimiento')
      afirmar((await p.evaluar('location.hash')) === '#/', `${ruta} debía llevar a #/`)
    }
  })

  await g.paso('la interfaz nunca llamó a rutas de personalización', async () => {
    const env = await p.evaluar('window.__enviados.slice()')
    afirmar(!env.some((x) => x.includes('personalizacion')), JSON.stringify(env))
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { p?.cerrar() } catch { /* ya cerrada */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
