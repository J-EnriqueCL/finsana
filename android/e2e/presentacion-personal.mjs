// B4b en el EMULADOR, app PERSONAL (build de depuración; parte de `pm clear`, como los demás guiones de la app personal): aunque el perfil tenga la vista
// «Sencilla» y el estilo «Destacar una acción», SIN la capacidad de personalización el detalle de un análisis y Inicio se comportan exactamente como hoy:
// secciones con sus encabezados (sin pliegues nuevos), la lista de recomendaciones de siempre (sin «Empieza por aquí» ni «Otras recomendaciones») y la
// tabla por categoría sin «Ver tabla». El análisis es REAL; para el caso «alertas y acciones» se reescribe EN TRÁNSITO la respuesta con una lista SIMULADA.
// Solo OBSERVA. Uso: node e2e/presentacion-personal.mjs
import { Guion, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const g = new Guion('Sin capacidad, con vista Sencilla y estilo «Destacar una acción» en el perfil: la presentación es la de siempre (app personal, interfaz real, emulador)')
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
const rec = (prioridad, tipo) => ({ codigo: `SIM_${prioridad}`, prioridad, tipo, categoria: 'SIMULADA', titulo: `Simulada ${prioridad}`, explicacion: `Explicación simulada ${prioridad}`, evidencia: {} })
const SECCIONES = ['Indicadores que entraron al motor', 'Datos usados', 'Reglas activadas del motor']

const instalarSimulador = () =>
  p.evaluar(`(() => {
    window.__simular = null
    const pu = window.finsanaNativo
    const envio = pu.postMessage.bind(pu)
    const pendientes = new Set()
    window.__enviados = []
    pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__enviados.push(s.metodo + ' ' + s.url); if (s.metodo === 'GET' && /^\\/api\\/v1\\/analisis\\/\\d+$/.test(s.url)) pendientes.add(s.id) } catch {} return envio(m) }
    const original = pu.onmessage
    pu.onmessage = (e) => {
      try {
        const s = JSON.parse(e.data)
        if (pendientes.has(s.id) && window.__simular) {
          pendientes.delete(s.id)
          const cuerpo = JSON.parse(s.cuerpo)
          cuerpo.recomendaciones = window.__simular
          cuerpo.hayAlertas = window.__simular.some((r) => r.tipo === 'ALERTA')
          s.cuerpo = JSON.stringify(cuerpo)
          return original({ data: JSON.stringify(s) })
        }
      } catch {}
      return original(e)
    }
    return true
  })()`)

let id
try {
  await g.paso('la app personal arranca de cero con un análisis REAL y un perfil con vista «Sencilla» y estilo «Destacar una acción»', async () => {
    reiniciarApp({ limpiarDatos: true })
    await dormir(1500)
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    afirmar((await p.evaluar('typeof window.finsanaCapacidades')) === 'undefined', 'sin capacidad')
    await instalarSimulador()
    const hoy = (await api('GET', '/contexto')).fechaNegocio
    const [a, m] = hoy.split('-').map(Number)
    const d = new Date(Date.UTC(a, m - 2, 1))
    const M1 = `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}`
    for (const [tipo, monto, dia, categoria] of [['INGRESO', '10000.00', '01', 'SALARIO'], ['GASTO', '1200.00', '03', 'VIVIENDA'], ['GASTO', '350.50', '05', 'SERVICIOS'], ['GASTO', '2000.00', '10', 'ALIMENTACION'], ['GASTO', '500.00', '12', 'ENTRETENIMIENTO']]) {
      await api('POST', '/movimientos', { tipo, monto, fecha: `${M1}-${dia}`, categoria })
    }
    await api('POST', '/movimientos', { tipo: 'GASTO', monto: '75.00', fecha: hoy, categoria: 'ALIMENTACION' })
    const req = await api('GET', `/periodos/${M1}/requisitos-analisis`)
    await api('PUT', `/periodos/${M1}/saldos`, {
      fechaSaldo: req.fechaSaldoEsperada, procedencia: 'DECLARADO_USUARIO', activosTotales: '5000.00', activosLiquidos: '5000.00', inversiones: '0.00',
      reservaEmergencia: '3000.00', saldoDeudas: '1000.00', pasivosRegistrados: '0.00', cuotasPrevistas: '600.00', gastoEsencialEstimado: '2000.00',
    })
    await api('POST', `/periodos/${M1}/cerrar`)
    id = (await api('POST', `/periodos/${M1}/analisis`)).id
    await api('PUT', '/perfil', { enfoque: 'COMPLETO', vista: 'SENCILLA', explicacion: 'UNA_ACCION', moduloGastos: true, moduloDeudas: true, moduloReserva: true, moduloInversiones: false, moduloAnalisis: true })
    afirmar((await api('GET', '/perfil')).perfil.vista === 'SENCILLA', 'perfil guardado')
  })

  await g.paso('detalle del análisis real: encabezados de siempre, sin pliegues nuevos y la lista de recomendaciones de siempre', async () => {
    await irA(`#/analisis/${id}`, 'Recomendaciones')
    await dormir(400)
    const hs = await p.evaluar(`[...document.querySelectorAll('h2')].map((h) => h.textContent.trim())`)
    for (const s of SECCIONES) afirmar(hs.includes(s), `debía haber el encabezado «${s}»: ${JSON.stringify(hs)}`)
    afirmar((await p.evaluar("document.querySelectorAll('details.seccion-analisis').length")) === 0, 'no debe haber pliegues nuevos')
    afirmar(!(await p.evaluar("!!document.querySelector('[data-recomendaciones], [data-zona]')")), 'la lista de siempre, sin zonas')
    const t = await p.e2e('texto')
    afirmar(!t.includes('Empieza por aquí') && !t.includes('Otras recomendaciones'), 'sin elementos del estilo')
    afirmar((await p.evaluar("document.querySelectorAll('li.recomendacion').length")) > 0, 'las recomendaciones reales se ven')
  })

  await g.paso('con una lista SIMULADA de alertas y acciones, la lista sigue siendo la de siempre (sin zonas, sin pliegue, sin «Empieza por aquí»)', async () => {
    await p.evaluar(`window.__simular = ${JSON.stringify([rec(1, 'ALERTA'), rec(2, 'ALERTA'), rec(3, 'ACCION'), rec(4, 'ACCION'), rec(5, 'INFORMATIVA')])}; 1`)
    await irA('#/mas', 'Herramientas que usas de vez en cuando')
    await irA(`#/analisis/${id}`, 'Simulada 1')
    afirmar((await p.evaluar("[...document.querySelectorAll('li.recomendacion > .fila-principal > strong')].map((s) => parseInt(s.textContent))")).join(',') === '1,2,3,4,5', 'las cinco, por prioridad')
    afirmar(!(await p.evaluar("!!document.querySelector('[data-zona], [data-recomendaciones], details[data-zona]')")), 'sin zonas')
    afirmar(!(await p.e2e('texto')).includes('Empieza por aquí'), 'sin «Empieza por aquí»')
    afirmar(await p.evaluar("document.body.innerText.includes('Este análisis incluye alertas')"), 'el aviso de alertas de siempre')
    await p.evaluar('window.__simular = null; 1')
  })

  await g.paso('Inicio: la tabla por categoría es la de siempre, sin «Ver tabla»', async () => {
    await irA('#/', 'Registrar movimiento')
    for (let i = 0; i < 75 && !(await p.evaluar("!!document.querySelector('details.detalles > summary')")); i++) await dormir(200)
    await p.evaluar("document.querySelector('details.detalles > summary').click()")
    await p.esperarTexto('Por categoría', 20000)
    afirmar(!(await p.evaluar("!!document.querySelector('[data-tabla=categorias]')")), 'no debe haber «Ver tabla»')
    afirmar(!(await p.e2e('texto')).includes('Ver tabla'), 'sin «Ver tabla»')
    afirmar((await p.evaluar("document.querySelectorAll('table.tabla tbody tr').length")) > 0, 'la tabla se ve directamente')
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
