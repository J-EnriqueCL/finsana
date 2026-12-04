// B5 en el EMULADOR, variante `prueba` (Supabase SIMULADO; sin red real ni credenciales reales): regresión del alcance A en la interfaz y la WebView REALES, para los
// criterios de docs/personalizacion.md §14 que no cubría un solo guion: 1 y 11 (los datos financieros idénticos tras recorrer, repetir, cancelar —también en la revisión—
// y confirmar), 4 (dos cuentas no comparten perfil), 6 y 7 (ocultar y reactivar no toca ningún dato, y el análisis y sus recomendaciones son idénticos con cualquier perfil),
// 13 (con datos), 14 («pospuesto» no sobrevive a `am force-stop`; un perfil confirmado sí), 27 (el atajo de cada enfoque) y 29 (los análisis guardados con Análisis apagado).
// «Foto» = deudas, activos, pasivos, movimientos, periodos y análisis de la cuenta, comparada antes y después. Cuentas NUEVAS en cada ejecución. Uso: node e2e/regresion-prueba.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import { S, PAQ, adb, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarNativo, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado, esperarCuentaAbierta } from './ayudas-prueba.mjs'

const g = new Guion('Regresión del alcance A: datos intactos, aislamiento, recomendaciones idénticas y ciclo de vida (interfaz y WebView reales de la variante prueba, emulador)')
const n = Date.now() % 1_000_000_000
const cuenta = (prefijo, k) => ({ correo: `${prefijo}${n + 120 + k}@ejemplo.test`, clave: 'clave-ficticia-' + (prefijo === 'ana' ? 'A' : 'B'), uid: uidDeSimulado(prefijo, n + 120 + k) })
const ANA = cuenta('ana', 0)
const BETO = cuenta('beto', 0)
const CARLA = cuenta('ana', 1)
const p = () => S.p
const BIENVENIDA = 'Vamos a ajustar FinSana a tu manera'
const INICIO = 'Registrar movimiento'

// ------------------------------------------------------------------------------------------------ ayudas
/** Entra con la pantalla nativa. Devuelve 'BIENVENIDA' o 'INICIO' según lo que muestre la aplicación (sin pulsar nada). */
async function entrar(c) {
  await iniciarSesionPorLaPantalla(c.correo, c.clave)
  const { texto } = await esperarCuentaAbierta('la pantalla de datos', 30000)
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(c.uid)}`), 'el ID técnico debe ser el de esta cuenta')
  S.p = await conectarPrueba()
  for (let i = 0; i < 100; i++) {
    const t = await S.p.e2e('texto').catch(() => '')
    if (t.includes(BIENVENIDA)) { await instalar(); return 'BIENVENIDA' }
    if (t.includes(INICIO)) { await instalar(); return 'INICIO' }
    await dormir(200)
  }
  throw new Error('No apareció ninguna pantalla de la aplicación')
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
const instalar = () =>
  p().evaluar(`(() => {
    if (window.__enviados) return true
    window.__enviados = []
    const pu = window.finsanaNativo
    const orig = pu.postMessage.bind(pu)
    pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__enviados.push(s.metodo + ' ' + s.url) } catch { /* ignorar */ } return orig(m) }
    return true
  })()`)
const vaciarEnviados = () => p().evaluar('window.__enviados.length = 0')
const cuantos = async (txt) => (await p().evaluar('window.__enviados.slice()')).filter((x) => x === txt).length
const texto = () => p().e2e('texto')
const clic = (t) => p().e2e('click', t)
const irA = async (hash, esperado) => {
  await p().evaluar(`location.hash = ${JSON.stringify(hash)}`)
  await p().esperarTexto(esperado)
}
const avanzar = async (k) => {
  await clic(k === 6 ? 'Revisar' : 'Siguiente')
  await p().esperarTexto(k === 6 ? 'Revisión de tu configuración' : `Pregunta ${k + 1} de 6`)
}
async function hastaLaRevision(responder) {
  await clic('Empezar')
  await p().esperarTexto('Pregunta 1 de 6')
  for (let k = 1; k <= 6; k++) {
    if (responder) await responder(k)
    await avanzar(k)
  }
}

const hoyYMes = async () => {
  const hoy = (await api('GET', '/contexto')).fechaNegocio
  const [a, m] = hoy.split('-').map(Number)
  const d = new Date(Date.UTC(a, m - 2, 1))
  return { hoy, M0: hoy.slice(0, 7), M1: `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}` }
}
let meses
/** Todos los datos financieros de la cuenta, como un solo texto comparable. */
const foto = async () =>
  JSON.stringify({
    deudas: await api('GET', '/deudas'),
    activos: await api('GET', '/activos'),
    pasivos: await api('GET', '/pasivos'),
    movimientosM0: (await api('GET', `/movimientos?mes=${meses.M0}&pagina=0&tamano=50`)).elementos,
    movimientosM1: (await api('GET', `/movimientos?mes=${meses.M1}&pagina=0&tamano=50`)).elementos,
    periodoM1: await api('GET', `/periodos/${meses.M1}`),
    periodoM0: await api('GET', `/periodos/${meses.M0}`),
    analisisM1: (await api('GET', `/periodos/${meses.M1}/analisis?pagina=0&tamano=50`)).elementos,
  })
async function poblar() {
  meses = await hoyYMes()
  const { hoy, M1 } = meses
  const deuda = await api('POST', '/deudas', { nombre: 'Tarjeta REG', tipo: 'TARJETA_CREDITO', saldoActual: '1000.00', pagoMensual: '100.00', activa: true })
  const caja = await api('POST', '/activos', { nombre: 'Caja REG', tipo: 'LIQUIDO', valor: '500.00' })
  await api('PUT', `/activos/${caja.id}/reserva-emergencia`, { esReserva: true })
  await api('POST', '/activos', { nombre: 'Fondo REG', tipo: 'INVERSION', valor: '2000.00' })
  await api('POST', '/pasivos', { nombre: 'Adeudo REG', monto: '300.00' })
  await api('POST', '/movimientos', { tipo: 'PAGO_DEUDA', monto: '50.00', fecha: hoy, deudaId: deuda.id })
  await api('POST', '/movimientos', { tipo: 'GASTO', monto: '75.00', fecha: hoy, categoria: 'ALIMENTACION' })
  for (const [tipo, monto, dia, categoria] of [['INGRESO', '10000.00', '01', 'SALARIO'], ['GASTO', '1200.00', '03', 'VIVIENDA'], ['GASTO', '350.50', '05', 'SERVICIOS'], ['GASTO', '2000.00', '10', 'ALIMENTACION'], ['GASTO', '500.00', '12', 'ENTRETENIMIENTO']]) {
    await api('POST', '/movimientos', { tipo, monto, fecha: `${M1}-${dia}`, categoria })
  }
  const req = await api('GET', `/periodos/${M1}/requisitos-analisis`)
  await api('PUT', `/periodos/${M1}/saldos`, {
    fechaSaldo: req.fechaSaldoEsperada, procedencia: 'DECLARADO_USUARIO', activosTotales: '5000.00', activosLiquidos: '5000.00', inversiones: '0.00',
    reservaEmergencia: '3000.00', saldoDeudas: '1000.00', pasivosRegistrados: '0.00', cuotasPrevistas: '600.00', gastoEsencialEstimado: '2000.00',
  })
  await api('POST', `/periodos/${M1}/cerrar`)
  return (await api('POST', `/periodos/${M1}/analisis`)).id
}
const perfilCfg = (extra = {}) => ({ enfoque: 'COMPLETO', vista: 'DETALLADA', explicacion: 'VARIAS_OPCIONES', moduloGastos: true, moduloDeudas: true, moduloReserva: true, moduloInversiones: true, moduloAnalisis: true, ...extra })

let idAnalisis
let foto0
let perfilAna

try {
  await g.paso('arranque limpio: Ana (cuenta nueva) llega a la bienvenida; se le crean datos de cada tipo y un análisis REAL, y se toma la «foto» de sus datos', async () => {
    await prepararTransporteSimulado()
    afirmar((await entrar(ANA)) === 'BIENVENIDA', 'una cuenta sin perfil debía ver la bienvenida')
    idAnalisis = await poblar()
    foto0 = await foto()
    afirmar((await api('GET', '/perfil')).configurado === false, 'sin perfil')
    console.log(`      foto de Ana: ${foto0.length} caracteres; análisis #${idAnalisis}`)
  })

  await g.paso('V8: recorrer todo el cuestionario del primer uso sin confirmar no escribe nada, y no hay forma de saltarlo', async () => {
    await vaciarEnviados()
    await hastaLaRevision(async (k) => { if (k === 1) await p().e2e('marcar', 'Principiante', true) })
    afirmar((await texto()).includes('Revisión de tu configuración'), 'debía estar en la revisión')
    afirmar(!(await p().e2e('existe', 'Cancelar')) && !(await p().e2e('existe', 'Configurar después')), 'la primera vez no hay salida')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0 && (await cuantos('PUT /api/v1/personalizacion/pospuesto')) === 0, 'recorrer no escribe')
    afirmar((await api('GET', '/perfil')).configurado === false, 'sigue sin perfil')
    afirmar((await foto()) === foto0, 'los datos financieros deben ser idénticos sin confirmar')
  })

  await g.paso('criterio 1: CONFIRMAR (primer uso) crea el perfil y los datos financieros siguen idénticos', async () => {
    await vaciarEnviados()
    await p().evaluar("document.querySelector('[data-campo=enfoque] button').click()")
    await p().esperarTexto('Volver a la revisión')
    await p().e2e('marcar', 'Controlar mis gastos', true)
    await clic('Listo')
    await p().esperarTexto('Revisión de tu configuración')
    await clic('Confirmar')
    await p().esperarTexto(INICIO, 20000) // el primer uso termina en Inicio
    afirmar((await cuantos('PUT /api/v1/perfil')) === 1, 'un solo PUT /perfil')
    perfilAna = (await api('GET', '/perfil')).perfil
    afirmar(perfilAna.enfoque === 'CONTROL_GASTOS', 'el perfil confirmado: ' + JSON.stringify(perfilAna))
    afirmar((await foto()) === foto0, 'los datos financieros deben ser idénticos tras confirmar el primer uso')
  })

  await g.paso('criterios 1, 11 y 12: repetir (sin cambios, cancelando y con un cambio): los datos idénticos y, sin cambios o cancelando, el perfil (también actualizadoEn) intacto', async () => {
    const abrir = async () => {
      await irA('#/mas', 'Personalizar mi app')
      await p().e2e('clickContiene', 'Personalizar mi app')
      await p().esperarTexto('Partimos de tu configuración actual')
    }
    await abrir()
    await vaciarEnviados()
    await hastaLaRevision()
    await clic('Salir sin cambios')
    await p().esperarTexto('Herramientas que usas de vez en cuando', 20000)
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'repetir sin cambios no escribe (criterio 12)')
    await abrir()
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await clic('Cancelar')
    await p().esperarTexto('Herramientas que usas de vez en cuando', 20000)
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'cancelar la repetición no escribe (criterio 11)')
    afirmar(JSON.stringify((await api('GET', '/perfil')).perfil) === JSON.stringify(perfilAna), 'el perfil (con actualizadoEn) debía quedar intacto')
    afirmar((await foto()) === foto0, 'los datos deben ser idénticos')
    await abrir()
    await hastaLaRevision(async (k) => { if (k === 5) await p().e2e('marcar', 'Detallada', true) })
    await clic('Confirmar')
    await p().esperarTexto('Herramientas que usas de vez en cuando', 20000)
    afirmar((await cuantos('PUT /api/v1/perfil')) === 1, 'un solo PUT /perfil con un cambio')
    afirmar((await api('GET', '/perfil')).perfil.vista === 'DETALLADA', 'el cambio se guardó')
    afirmar((await foto()) === foto0, 'los datos deben ser idénticos tras repetir con un cambio')
  })

  await g.paso('criterio 7: el análisis guardado y sus recomendaciones son IDÉNTICOS con cualquier perfil (tres estilos, vistas y módulos apagados)', async () => {
    const lectura = async () => JSON.stringify(await api('GET', `/analisis/${idAnalisis}`))
    const sin = await lectura()
    afirmar(JSON.parse(sin).recomendaciones.length > 0, 'el análisis real trae recomendaciones')
    for (const extra of [
      { explicacion: 'UNA_ACCION', vista: 'SENCILLA' }, { explicacion: 'SOLO_ALERTAS', vista: 'DETALLADA' }, { explicacion: 'VARIAS_OPCIONES', vista: 'SENCILLA' },
      { moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false, enfoque: 'AHORRO' },
    ]) {
      await api('PUT', '/perfil', perfilCfg(extra))
      afirmar((await lectura()) === sin, 'el análisis cambió con el perfil ' + JSON.stringify(extra))
    }
    // además, la interfaz muestra los MISMOS números y títulos con cualquier estilo (solo cambia el agrupado)
    const dibujo = async (estilo) => {
      await api('PUT', '/perfil', perfilCfg({ explicacion: estilo }))
      await irA('#/mas', 'Herramientas que usas de vez en cuando')
      await irA(`#/analisis/${idAnalisis}`, 'Recomendaciones')
      await dormir(300)
      return p().evaluar(`[...document.querySelectorAll('li.recomendacion > .fila-principal > strong')].map((s) => s.textContent.trim()).sort().join('|')`)
    }
    const a = await dibujo('VARIAS_OPCIONES')
    afirmar(a.length > 0 && (await dibujo('UNA_ACCION')) === a && (await dibujo('SOLO_ALERTAS')) === a, 'las mismas recomendaciones, con los mismos números y títulos, en los tres estilos')
  })

  await g.paso('criterio 6: ocultar módulos y reactivarlos (con confirmación) no modifica ningún dato financiero; la configuración vuelve a como estaba', async () => {
    await api('PUT', '/perfil', perfilCfg({ moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false }))
    afirmar((await foto()) === foto0, 'ocultar no toca los datos')
    await irA('#/mas', 'Funciones desactivadas (4)')
    await p().e2e('clickContiene', 'Funciones desactivadas (4)')
    await p().esperarTexto('Lo que apagaste no se borra')
    for (const m of ['moduloAnalisis', 'moduloInversiones']) {
      await p().evaluar(`document.querySelector('[data-modulo=${m}] button').click()`)
      await p().esperarTexto('Se activ')
      await clic('Confirmar')
      await p().esperarTexto('Listo: se activ')
    }
    const pf = (await api('GET', '/perfil')).perfil
    afirmar(pf.moduloDeudas && pf.moduloReserva && pf.moduloInversiones && pf.moduloAnalisis, 'reactivar restaura la configuración: ' + JSON.stringify(pf))
    afirmar((await foto()) === foto0, 'reactivar no toca los datos')
  })

  await g.paso('criterio 27: el atajo de cada enfoque aparece en Inicio con su destino; «Ver todo», ninguno', async () => {
    const esperados = { CONTROL_GASTOS: '#/movimientos', DEUDAS: '#/patrimonio?pestana=deudas', RESERVA: '#/patrimonio?pestana=activos', AHORRO: '#/patrimonio?pestana=activos', COMPLETO: null }
    for (const [enfoque, destino] of Object.entries(esperados)) {
      await api('PUT', '/perfil', perfilCfg({ enfoque }))
      await irA('#/mas', 'Herramientas que usas de vez en cuando')
      await irA('#/', INICIO)
      await dormir(500)
      const href = await p().evaluar(`document.querySelector('[data-atajo] a')?.getAttribute('href') ?? null`)
      afirmar(href === destino, `enfoque ${enfoque}: se esperaba ${destino} y fue ${href}`)
    }
  })

  await g.paso('criterio 29: con Análisis apagado, el análisis ya guardado sigue alcanzable desde «Funciones desactivadas» (lista y detalle)', async () => {
    await api('PUT', '/perfil', perfilCfg({ moduloAnalisis: false, moduloInversiones: false }))
    await irA('#/funciones-desactivadas', 'Ver análisis guardados')
    await p().evaluar("document.querySelector('[data-acceso=analisis-guardados]').click()")
    await p().esperarTexto('Análisis')
    afirmar((await p().evaluar('location.hash')).startsWith('#/analisis'), 'la lista de análisis guardados')
    await irA(`#/analisis/${idAnalisis}`, 'Recomendaciones')
    afirmar((await texto()).includes(`Análisis #${idAnalisis}`), 'el detalle del análisis guardado se ve')
    await cerrarSesionNativo()
  })

  await g.paso('criterio 4: Beto (otra cuenta) no ve el perfil de Ana, tiene el suyo, y Ana, al volver, conserva el suyo', async () => {
    afirmar((await entrar(BETO)) === 'BIENVENIDA', 'Beto, sin perfil, ve la bienvenida (el perfil de Ana no es suyo)')
    afirmar((await api('GET', '/perfil')).configurado === false, 'Beto no tiene perfil')
    afirmar(JSON.parse(JSON.stringify(await api('GET', '/deudas'))).length === 0, 'Beto no ve las deudas de Ana')
    await api('PUT', '/perfil', perfilCfg({ enfoque: 'RESERVA', vista: 'SENCILLA', explicacion: 'SOLO_ALERTAS' }))
    await cerrarSesionNativo()
    afirmar((await entrar(ANA)) === 'INICIO', 'Ana tiene perfil configurado: entra a Inicio sin cuestionario')
    const pf = (await api('GET', '/perfil')).perfil
    afirmar(pf.enfoque === 'COMPLETO' && pf.explicacion === 'VARIAS_OPCIONES' && pf.moduloAnalisis === false, 'Ana conserva SU perfil, no el de Beto: ' + JSON.stringify(pf))
    meses = await hoyYMes()
    await cerrarSesionNativo()
  })

  await g.paso('criterio 13 (V8): sin perfil y con datos existentes, el cuestionario es obligatorio y mostrarlo no escribe ni cambia ningún dato (Carla)', async () => {
    afirmar((await entrar(CARLA)) === 'BIENVENIDA', 'Carla ve la bienvenida')
    await poblar()
    const antes = await foto()
    await vaciarEnviados()
    await p().evaluar("location.hash = '#/patrimonio'")
    await dormir(800)
    afirmar((await p().evaluar('location.hash')) === '#/personalizar', 'cambiar de ruta no permite saltarlo')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'no escribe el perfil')
    afirmar((await api('GET', '/perfil')).configurado === false, 'sin fila de perfil')
    afirmar((await foto()) === antes, 'los datos financieros no cambian')
  })

  await g.paso('criterio 14: «pospuesto» NO sobrevive a `am force-stop`: Carla vuelve a ver el cuestionario; Ana, con perfil confirmado, no', async () => {
    cerrarPagina()
    adb('shell', 'am', 'force-stop', PAQ)
    await dormir(1000)
    await prepararTransporteSimulado()
    afirmar((await entrar(CARLA)) === 'BIENVENIDA', 'tras force-stop, Carla (sin perfil) vuelve a ver la oferta: lo pospuesto no se conserva')
    afirmar(JSON.parse(await p().evaluar('JSON.stringify(window.finsanaCapacidades)')).personalizacionPospuesta === false, 'la apertura nueva nace sin posponer')
    await cerrarSesionNativo()
    cerrarPagina()
    adb('shell', 'am', 'force-stop', PAQ)
    await dormir(1000)
    await prepararTransporteSimulado()
    afirmar((await entrar(ANA)) === 'INICIO', 'tras force-stop, Ana (perfil confirmado y guardado en la base) no vuelve a ver el cuestionario')
    await cerrarSesionNativo()
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
