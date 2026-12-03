// B4b en el EMULADOR, variante `prueba` (Supabase SIMULADO; sin red real ni credenciales reales): la PRESENTACIÓN que decide el perfil bajo la capacidad:
//  - vista Sencilla/Detallada: tabla por categoría de Inicio («Ver tabla») y secciones del detalle de un análisis (plegadas/abiertas), sin quitar ningún dato;
//  - estilo de orientación: alertas siempre abiertas, acción destacada, resto plegado, y los cinco casos de recomendaciones en los tres estilos.
// El análisis es REAL (el motor y el generador de siempre). Para los cinco casos, la respuesta de `GET /analisis/{id}` se reescribe EN TRÁNSITO con listas
// de recomendaciones SIMULADAS (el motor real no produce todos los casos; en particular, ninguna lista vacía): lo que se prueba es la interfaz real.
// Cuentas NUEVAS en cada ejecución (correos con sufijo numérico; no se borra nada). Uso: node e2e/presentacion-prueba.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import { S, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarNativo, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado } from './ayudas-prueba.mjs'

const g = new Guion('Presentación según el perfil: vista y estilo de orientación (interfaz y WebView reales de la variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 90}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 90) }
const p = () => S.p
const BIENVENIDA = 'Vamos a ajustar FinSana a tu manera'
const INICIO = 'Registrar movimiento'

// ------------------------------------------------------------------------------------------------ ayudas
async function entrar(c) {
  await iniciarSesionPorLaPantalla(c.correo, c.clave)
  const { texto } = await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'la pantalla de datos', 30000)
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(c.uid)}`), 'el ID técnico debe ser el de esta cuenta')
  S.p = await conectarPrueba()
  await S.p.esperarTexto(BIENVENIDA, 20000)
  await p().e2e('click', 'Configurar después')
  await p().esperarTexto(INICIO, 20000)
}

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

/** Reescribe EN TRÁNSITO la respuesta de `GET /analisis/{id}` con las recomendaciones de `window.__simular` (si no es null). Solo para los casos simulados. */
const instalarSimulador = () =>
  p().evaluar(`(() => {
    if (window.__simulador) return true
    window.__simulador = true
    window.__simular = null
    const pu = window.finsanaNativo
    const envio = pu.postMessage.bind(pu)
    const pendientes = new Set()
    pu.postMessage = (m) => { try { const s = JSON.parse(m); if (s.metodo === 'GET' && /^\\/api\\/v1\\/analisis\\/\\d+$/.test(s.url)) pendientes.add(s.id) } catch {} return envio(m) }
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
const simular = (recs) => p().evaluar(`window.__simular = ${JSON.stringify(recs)}; 1`)

const texto = () => p().e2e('texto')
const irA = async (hash, esperado) => {
  await p().evaluar(`location.hash = ${JSON.stringify(hash)}`)
  await p().esperarTexto(esperado)
}
/** Sale y vuelve a entrar para forzar un montaje nuevo (el perfil y el análisis se leen otra vez). */
async function recargarDetalle(id) {
  await irA('#/mas', 'Herramientas que usas de vez en cuando')
  await irA(`#/analisis/${id}`, 'Recomendaciones')
  await dormir(300)
}

/** Abre «Ver detalle del mes» de Inicio (aparece cuando carga el resumen del mes). */
async function abrirDetalleDelMes() {
  for (let i = 0; i < 75; i++) {
    if (await p().evaluar("!!document.querySelector('details.detalles > summary')")) break
    await dormir(200)
  }
  await p().evaluar("document.querySelector('details.detalles > summary').click()")
}

const hoyYMes = async () => {
  const hoy = (await api('GET', '/contexto')).fechaNegocio
  const [a, m] = hoy.split('-').map(Number)
  const d = new Date(Date.UTC(a, m - 2, 1))
  return { hoy, mesAnterior: `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}` }
}

async function crearAnalisisReal() {
  const { hoy, mesAnterior: M1 } = await hoyYMes()
  for (const [tipo, monto, dia, categoria] of [['INGRESO', '10000.00', '01', 'SALARIO'], ['GASTO', '1200.00', '03', 'VIVIENDA'], ['GASTO', '350.50', '05', 'SERVICIOS'], ['GASTO', '2000.00', '10', 'ALIMENTACION'], ['GASTO', '500.00', '12', 'ENTRETENIMIENTO']]) {
    await api('POST', '/movimientos', { tipo, monto, fecha: `${M1}-${dia}`, categoria })
  }
  await api('POST', '/movimientos', { tipo: 'GASTO', monto: '75.00', fecha: hoy, categoria: 'ALIMENTACION' }) // un gasto del mes en curso: Inicio tendrá categorías
  const req = await api('GET', `/periodos/${M1}/requisitos-analisis`)
  await api('PUT', `/periodos/${M1}/saldos`, {
    fechaSaldo: req.fechaSaldoEsperada, procedencia: 'DECLARADO_USUARIO', activosTotales: '5000.00', activosLiquidos: '5000.00', inversiones: '0.00',
    reservaEmergencia: '3000.00', saldoDeudas: '1000.00', pasivosRegistrados: '0.00', cuotasPrevistas: '600.00', gastoEsencialEstimado: '2000.00',
  })
  await api('POST', `/periodos/${M1}/cerrar`)
  return (await api('POST', `/periodos/${M1}/analisis`)).id
}

const perfil = (vista, explicacion) => ({ enfoque: 'COMPLETO', vista, explicacion, moduloGastos: true, moduloDeudas: true, moduloReserva: true, moduloInversiones: false, moduloAnalisis: true })

const SECCIONES = ['Indicadores que entraron al motor', 'Datos usados', 'Reglas activadas del motor']
const seccionesDOM = () =>
  p().evaluar(`(() => { const d = [...document.querySelectorAll('details.seccion-analisis')]; return { n: d.length, abiertas: d.filter((x) => x.open).length, titulos: d.map((x) => x.dataset.seccion), conDatos: d.every((x) => x.textContent.length > 40) } })()`)
const h2s = () => p().evaluar(`[...document.querySelectorAll('h2')].map((h) => h.textContent.trim())`)
const celdasDe = (titulo) => p().evaluar(`(() => { const d = document.querySelector('[data-seccion="${titulo}"]'); return d ? d.querySelectorAll('td, .dato').length : -1 })()`)
const estructura = () =>
  p().evaluar(`(() => {
    const z = (nombre) => document.querySelector('[data-zona="' + nombre + '"]')
    const prios = (el) => (el ? [...el.querySelectorAll('li.recomendacion > .fila-principal > strong')].map((s) => parseInt(s.textContent)) : null)
    const resto = z('resto')
    return {
      zonas: !!document.querySelector('[data-recomendaciones]'),
      vacio: !!document.querySelector('[data-recomendaciones=vacio]'),
      mensajeVacio: document.body.innerText.includes('Este análisis no generó recomendaciones.') && document.body.innerText.includes('no garantiza que tu situación financiera sea segura'),
      alertas: prios(z('alertas')),
      destacada: prios(z('destacada')),
      etiqueta: !!(z('destacada') && z('destacada').textContent.includes('Empieza por aquí')),
      resto: prios(resto),
      restoPlegado: resto ? resto.tagName === 'DETAILS' : null,
      restoAbierto: resto && resto.tagName === 'DETAILS' ? resto.open : null,
      restoTitulo: resto && resto.tagName === 'DETAILS' ? resto.querySelector('summary').textContent.trim() : null,
      alertaEnPliegue: !!document.querySelector('details[data-zona=resto] li.recomendacion.alerta'),
      todas: [...document.querySelectorAll('li.recomendacion > .fila-principal > strong')].map((s) => parseInt(s.textContent)),
      avisoAlertas: document.body.innerText.includes('Este análisis incluye alertas'),
    }
  })()`)

const rec = (prioridad, tipo, evidencia = {}) => ({ codigo: `SIM_${prioridad}`, prioridad, tipo, categoria: 'SIMULADA', titulo: `Simulada ${prioridad}`, explicacion: `Explicación simulada ${prioridad}`, evidencia })
const CASOS = {
  'alertas y acciones': [rec(1, 'ALERTA', { a: '1' }), rec(2, 'ALERTA'), rec(3, 'ACCION'), rec(4, 'ACCION'), rec(5, 'INFORMATIVA')],
  'alertas, sin acciones': [rec(1, 'ALERTA'), rec(2, 'INFORMATIVA')],
  'sin alertas, con acciones': [rec(3, 'ACCION'), rec(4, 'ACCION'), rec(5, 'INFORMATIVA')],
  'solo informativas': [rec(5, 'INFORMATIVA'), rec(6, 'INFORMATIVA')],
  'sin ninguna recomendación (lista vacía SIMULADA)': [],
}
const T = (x) => JSON.stringify(x)
/** Lo esperado: [alertas, destacada, resto, restoPlegado] por estilo y caso; `null` = lista de siempre (VARIAS_OPCIONES). */
const ESPERADO = {
  UNA_ACCION: {
    'alertas y acciones': { alertas: [1, 2], destacada: [3], resto: [4, 5], plegado: true, titulo: 'Otras recomendaciones (2)' },
    'alertas, sin acciones': { alertas: [1], destacada: null, resto: [2], plegado: true, titulo: 'Otras recomendaciones (1)' },
    'sin alertas, con acciones': { alertas: null, destacada: [3], resto: [4, 5], plegado: true, titulo: 'Otras recomendaciones (2)' },
    'solo informativas': { alertas: null, destacada: null, resto: [5, 6], plegado: false },
    'sin ninguna recomendación (lista vacía SIMULADA)': { vacio: true },
  },
  SOLO_ALERTAS: {
    'alertas y acciones': { alertas: [1, 2], destacada: null, resto: [3, 4, 5], plegado: true, titulo: 'Otras recomendaciones (3)' },
    'alertas, sin acciones': { alertas: [1], destacada: null, resto: [2], plegado: true, titulo: 'Otras recomendaciones (1)' },
    'sin alertas, con acciones': { alertas: null, destacada: null, resto: [3, 4, 5], plegado: false },
    'solo informativas': { alertas: null, destacada: null, resto: [5, 6], plegado: false },
    'sin ninguna recomendación (lista vacía SIMULADA)': { vacio: true },
  },
}

let id
let titulosReales = []

try {
  await g.paso('arranque limpio: Ana (cuenta nueva) pospone el cuestionario y entra a Inicio', async () => {
    await prepararTransporteSimulado()
    await entrar(ANA)
    await instalarSimulador()
  })

  await g.paso('Ana tiene un análisis REAL (movimientos, saldos al cierre, mes cerrado y análisis del motor de siempre)', async () => {
    id = await crearAnalisisReal()
    const a = await api('GET', `/analisis/${id}`)
    titulosReales = a.recomendaciones.map((r) => `${r.prioridad}. ${r.titulo} [${r.tipo}]`)
    console.log(`      análisis #${id}: salud ${a.resultado.salud.nivel}, riesgo ${a.resultado.riesgo.nivel}; recomendaciones reales: ${titulosReales.join(' | ')}`)
    afirmar(a.recomendaciones.length > 0, 'el análisis real debía traer recomendaciones')
  })

  await g.paso('SIN perfil configurado (con la capacidad): el detalle y Inicio son los de siempre', async () => {
    afirmar((await api('GET', '/perfil')).configurado === false, 'sin perfil')
    await irA(`#/analisis/${id}`, 'Recomendaciones')
    await dormir(400)
    const hs = await h2s()
    for (const s of SECCIONES) afirmar(hs.includes(s), `debía haber el encabezado «${s}»: ${T(hs)}`)
    afirmar((await seccionesDOM()).n === 0, 'sin vista no hay pliegues nuevos')
    const e = await estructura()
    afirmar(!e.zonas && e.todas.length === titulosReales.length, 'la lista de siempre: ' + T(e))
    await irA('#/', INICIO)
    await abrirDetalleDelMes()
    await p().esperarTexto('Por categoría', 20000)
    afirmar(!(await p().evaluar("!!document.querySelector('[data-tabla=categorias]')")), 'sin vista la tabla es la de siempre (sin «Ver tabla»)')
    afirmar((await p().evaluar("document.querySelectorAll('table.tabla tbody tr').length")) > 0, 'la tabla por categoría debe verse')
  })

  await g.paso('vista «Detallada»: el detalle abre «Datos usados», «Indicadores» y «Reglas activadas»; Inicio abre la tabla por categoría', async () => {
    await api('PUT', '/perfil', perfil('DETALLADA', 'VARIAS_OPCIONES'))
    await recargarDetalle(id)
    const s = await seccionesDOM()
    afirmar(s.n === 3 && s.abiertas === 3 && JSON.stringify(s.titulos.sort()) === JSON.stringify([...SECCIONES].sort()), 'secciones: ' + T(s))
    globalThis.celdasDetallada = { datos: await celdasDe('Datos usados'), indic: await celdasDe('Indicadores que entraron al motor'), reglas: await celdasDe('Reglas activadas del motor') }
    await irA('#/', INICIO)
    await abrirDetalleDelMes()
    await p().esperarTexto('Ver tabla', 20000)
    afirmar(await p().evaluar("document.querySelector('[data-tabla=categorias]').open"), 'la tabla debía estar abierta en Detallada')
  })

  await g.paso('vista «Sencilla»: las tres secciones plegadas pero con TODOS sus datos; Inicio deja la tabla tras «Ver tabla»', async () => {
    await api('PUT', '/perfil', perfil('SENCILLA', 'VARIAS_OPCIONES'))
    await recargarDetalle(id)
    const s = await seccionesDOM()
    afirmar(s.n === 3 && s.abiertas === 0 && s.conDatos, 'secciones: ' + T(s))
    const ahora = { datos: await celdasDe('Datos usados'), indic: await celdasDe('Indicadores que entraron al motor'), reglas: await celdasDe('Reglas activadas del motor') }
    afirmar(T(ahora) === T(globalThis.celdasDetallada), `no se quita ningún dato: ${T(ahora)} vs ${T(globalThis.celdasDetallada)}`)
    // se pueden abrir a un toque y el contenido se ve
    await p().evaluar("document.querySelector('[data-seccion=\"Datos usados\"] > summary').click()")
    afirmar((await texto()).includes('Ingresos netos'), 'al abrir «Datos usados» se ven los datos')
    await irA('#/', INICIO)
    await abrirDetalleDelMes()
    await p().esperarTexto('Ver tabla', 20000)
    afirmar(!(await p().evaluar("document.querySelector('[data-tabla=categorias]').open")), 'la tabla debía estar plegada en Sencilla')
    await p().evaluar("document.querySelector('[data-tabla=categorias] > summary').click()")
    afirmar(await p().evaluar("document.querySelector('[data-tabla=categorias]').open && document.querySelectorAll('[data-tabla=categorias] tbody tr').length > 0"), 'tras «Ver tabla» se ven las cifras')
  })

  await g.paso('estilo «Destacar una acción» con las recomendaciones REALES del motor: ninguna se pierde, las alertas (si hay) abiertas, prioridades originales', async () => {
    await api('PUT', '/perfil', perfil('DETALLADA', 'UNA_ACCION'))
    await recargarDetalle(id)
    const e = await estructura()
    const real = (await api('GET', `/analisis/${id}`)).recomendaciones
    console.log('      estructura real: ' + T({ alertas: e.alertas, destacada: e.destacada, resto: e.resto, plegado: e.restoPlegado }))
    afirmar(e.zonas, 'debía usar las zonas')
    afirmar(T([...e.todas].sort()) === T(real.map((r) => r.prioridad).sort()), 'ninguna recomendación se pierde ni cambia de número: ' + T(e.todas))
    afirmar(T(e.alertas ?? []) === T(real.filter((r) => r.tipo === 'ALERTA').map((r) => r.prioridad).sort((a, b) => a - b)), 'todas las alertas en su zona')
    afirmar(!e.alertaEnPliegue, 'ninguna alerta dentro de un pliegue')
    const acciones = real.filter((r) => r.tipo === 'ACCION').map((r) => r.prioridad).sort((a, b) => a - b)
    afirmar(T(e.destacada) === T(acciones.length ? [acciones[0]] : null), 'la acción destacada es la primera acción: ' + T(e.destacada))
  })

  for (const estilo of ['UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS']) {
    await g.paso(`${estilo}: los cinco casos de recomendaciones (el vacío, con una lista SIMULADA) con las reglas de las tres zonas`, async () => {
      await api('PUT', '/perfil', perfil('DETALLADA', estilo))
      for (const [caso, recs] of Object.entries(CASOS)) {
        await simular(recs)
        await recargarDetalle(id)
        const e = await estructura()
        const por = (m) => `${estilo} · ${caso}: ${m} — ${T(e)}`
        const prios = recs.map((r) => r.prioridad)
        afirmar(e.avisoAlertas === recs.some((r) => r.tipo === 'ALERTA'), por('el aviso de alertas solo con alertas'))
        if (estilo === 'VARIAS_OPCIONES' && recs.length > 0) {
          afirmar(!e.zonas && T(e.todas) === T(prios), por('debía ser la lista de siempre, por prioridad'))
          afirmar(!e.vacio, por('con recomendaciones no hay aviso de vacío'))
          continue
        }
        if (recs.length === 0) {
          afirmar(e.vacio && e.mensajeVacio && e.todas.length === 0, por('lista vacía: aviso defensivo EN LOS TRES ESTILOS (también «Varias opciones»)'))
          continue
        }
        const x = ESPERADO[estilo][caso]
        if (x.vacio) {
          afirmar(e.vacio && e.mensajeVacio && e.todas.length === 0, por('estado vacío con la nota'))
          continue
        }
        afirmar(!e.vacio && e.zonas, por('zonas'))
        afirmar(T(e.alertas) === T(x.alertas), por(`alertas esperadas ${T(x.alertas)}`))
        afirmar(T(e.destacada) === T(x.destacada) && e.etiqueta === (x.destacada !== null), por(`destacada esperada ${T(x.destacada)}`))
        afirmar(T(e.resto) === T(x.resto) && e.restoPlegado === x.plegado, por(`resto esperado ${T(x.resto)} plegado=${x.plegado}`))
        if (x.plegado) afirmar(e.restoTitulo === x.titulo && e.restoAbierto === false, por(`título del pliegue ${x.titulo}`))
        afirmar(!e.alertaEnPliegue, por('ninguna alerta en un pliegue'))
        afirmar(T([...e.todas].sort()) === T([...prios].sort()), por('todas las recomendaciones, con su prioridad original'))
      }
      await simular(null)
    })
  }

  await g.paso('al volver a «Varias opciones» sin simulación, el detalle real queda como el de siempre', async () => {
    await api('PUT', '/perfil', perfil('DETALLADA', 'VARIAS_OPCIONES'))
    await recargarDetalle(id)
    const e = await estructura()
    afirmar(!e.zonas && e.todas.length === titulosReales.length, 'lista de siempre: ' + T(e))
    await cerrarSesionNativo()
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
