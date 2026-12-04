// B4a en el EMULADOR, variante `prueba` (Supabase SIMULADO; sin red real ni credenciales reales): con la capacidad de personalización y MÓDULOS APAGADOS en el
// perfil, se retiran solo los accesos de CREACIÓN y los registros existentes siguen visibles, editables y consultables, en la interfaz y la WebView REALES.
// También: pestaña inicial de Mis cuentas, botón «Analizar», atajo del enfoque, «Funciones desactivadas (n)» con reactivar y análisis guardados desde Más.
// Cuentas NUEVAS en cada ejecución (correos con sufijo numérico; no se borra nada). Uso: node e2e/modulos-prueba.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import { S, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarNativo, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado, esperarCuentaAbierta , completarPrimerUso } from './ayudas-prueba.mjs'

const g = new Guion('Accesos y navegación según el perfil, con módulos apagados (interfaz y WebView reales de la variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const cuenta = (prefijo, k) => ({ correo: `${prefijo}${n + 40 + k}@ejemplo.test`, clave: 'clave-ficticia-' + (prefijo === 'ana' ? 'A' : 'B'), uid: uidDeSimulado(prefijo, n + 40 + k) })
const ANA = cuenta('ana', 0) // con datos existentes y módulos apagados
const BETO = cuenta('beto', 0) // sin datos y con Deudas apagado
const p = () => S.p
const BIENVENIDA = 'Vamos a ajustar FinSana a tu manera'
const INICIO = 'Registrar movimiento'

// ------------------------------------------------------------------------------------------------ ayudas
async function entrar(c) {
  await iniciarSesionPorLaPantalla(c.correo, c.clave)
  const { texto } = await esperarCuentaAbierta('la pantalla de datos', 30000)
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(c.uid)}`), 'el ID técnico debe ser el de esta cuenta')
  S.p = await conectarPrueba()
  await S.p.esperarTexto(BIENVENIDA, 20000)
  await instalar()
  await completarPrimerUso(p()) // estos escenarios prueban otra cosa: se completa el cuestionario y después se fija el perfil que cada uno necesita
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
const enviados = () => p().evaluar('window.__enviados.slice()')
const vaciarEnviados = () => p().evaluar('window.__enviados.length = 0')
const cuantos = async (txt) => (await enviados()).filter((x) => x === txt).length

const texto = () => p().e2e('texto')
const clic = (t) => p().e2e('click', t)
const irA = async (hash, esperado) => {
  await p().evaluar(`location.hash = ${JSON.stringify(hash)}`)
  await p().esperarTexto(esperado)
}
const existeBoton = (t) => p().e2e('existe', t)
const hayBotonAnalizar = () => p().evaluar("[...document.querySelectorAll('a')].some((a) => a.innerText.trim().startsWith('Analizar '))")
/** Espera hasta 15 s a que el botón «Analizar {mes}» exista: Inicio lo pinta al cargar el resumen del mes, un poco después de «Registrar movimiento». */
async function esperarBotonAnalizar(ms = 15000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    if (await hayBotonAnalizar()) return true
    await dormir(200)
  }
  return false
}
const pestanas = () => p().evaluar(`[...document.querySelectorAll('[role=tab]')].map((b) => [b.innerText.trim(), b.getAttribute('aria-selected') === 'true'])`)
const opcionesDe = (etiqueta) =>
  p().evaluar(`(() => { const l = [...document.querySelectorAll('label')].find((x) => x.innerText.trim().startsWith(${JSON.stringify(etiqueta)})); return l ? [...l.querySelector('select').options].map((o) => o.value) : null })()`)
const foto = async () =>
  JSON.stringify({
    deudas: await api('GET', '/deudas'),
    activos: await api('GET', '/activos'),
    pasivos: await api('GET', '/pasivos'),
    movimientos: (await api('GET', '/movimientos?pagina=0&tamano=100')).elementos,
  })

const PERFIL_APAGADO = { enfoque: 'DEUDAS', vista: 'DETALLADA', explicacion: 'VARIAS_OPCIONES', moduloGastos: true, moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false }
let ids = {}
let fotoAntes

try {
  await g.paso('arranque limpio: Ana (cuenta nueva) pospone el cuestionario y entra a Inicio', async () => {
    await prepararTransporteSimulado()
    await entrar(ANA)
  })

  await g.paso('Ana tiene datos existentes de cada módulo: una deuda con un pago, un activo marcado como reserva, un activo de inversión y otro líquido sin marcar', async () => {
    const ctx = await api('GET', '/contexto')
    const hoy = ctx.fechaNegocio
    const deuda = await api('POST', '/deudas', { nombre: 'Tarjeta E2E', tipo: 'TARJETA_CREDITO', saldoActual: '1000.00', pagoMensual: '100.00', activa: true })
    const caja = await api('POST', '/activos', { nombre: 'Caja E2E', tipo: 'LIQUIDO', valor: '500.00' })
    await api('PUT', `/activos/${caja.id}/reserva-emergencia`, { esReserva: true })
    const fondo = await api('POST', '/activos', { nombre: 'Fondo E2E', tipo: 'INVERSION', valor: '2000.00' })
    const efectivo = await api('POST', '/activos', { nombre: 'Efectivo E2E', tipo: 'LIQUIDO', valor: '80.00' })
    const pago = await api('POST', '/movimientos', { tipo: 'PAGO_DEUDA', monto: '50.00', fecha: hoy, deudaId: deuda.id })
    const gasto = await api('POST', '/movimientos', { tipo: 'GASTO', monto: '30.00', fecha: hoy, categoria: 'ALIMENTACION' })
    ids = { deuda: deuda.id, caja: caja.id, fondo: fondo.id, efectivo: efectivo.id, pago: pago.id, gasto: gasto.id }
  })

  await g.paso('Ana guarda un perfil con Deudas, Reserva, Inversiones y Análisis apagados (enfoque «Salir de deudas»): solo cambia la configuración, no los datos', async () => {
    const antes = await foto()
    await api('PUT', '/perfil', PERFIL_APAGADO)
    afirmar((await foto()) === antes, 'guardar el perfil no debe tocar ningún dato financiero')
  })

  await g.paso('Inicio: atajo del enfoque (lleva a reactivar Deudas, que está apagado) y el botón «Analizar» no aparece: se explica y se ofrece activar y ver lo guardado', async () => {
    await irA('#/mas', 'Herramientas que usas de vez en cuando') // Inicio ya estaba montado: se vuelve a entrar para que lea el perfil nuevo
    await irA('#/', INICIO)
    await p().esperarTexto('Salir de deudas')
    const t = await texto()
    afirmar(t.includes('Elegiste este enfoque, pero Deudas está desactivado'), 'el atajo debía llevar a reactivar Deudas')
    afirmar(!(await p().evaluar("[...document.querySelectorAll('a')].some((a) => a.innerText.trim().startsWith('Analizar '))")), 'no debe haber botón «Analizar {mes}»')
    afirmar(await p().evaluar("!!document.querySelector('[data-no-disponible=analizar]')"), 'debía explicarse que el análisis no está disponible')
    afirmar(t.includes('Activar lo que falta') && t.includes('Ver análisis guardados'), 'faltan «Activar lo que falta» o «Ver análisis guardados»')
    // los registros existentes siguen en Inicio: el pago de deuda está en los movimientos recientes
    afirmar(t.includes('Pago deuda') || t.includes('Pago de deuda'), 'los movimientos recientes siguen mostrando el pago de deuda: ' + t.slice(0, 300))
  })

  await g.paso('Mis cuentas con Deudas apagado y deudas existentes: la pestaña «Deudas» sigue y es la inicial; sin «Nueva deuda'+'», con la lista, «Editar», «Actualizar saldo» e inactivas', async () => {
    await vaciarEnviados()
    await irA('#/patrimonio', 'Mis cuentas')
    await p().esperarTexto('Tarjeta E2E')
    afirmar((await cuantos('GET /api/v1/deudas')) === 1, 'con Deudas apagado se consulta si hay deudas (una vez): ' + JSON.stringify(await enviados()))
    const tabs = await pestanas()
    afirmar(JSON.stringify(tabs) === JSON.stringify([['Deudas', true], ['Activos y reserva', false], ['Otros pasivos', false]]), 'pestañas: ' + JSON.stringify(tabs))
    afirmar(!(await existeBoton('Nueva deuda')), '«Nueva deuda» (creación) debía retirarse')
    // Alcance E (P4): con Inversiones apagado el panorama queda como siempre (barras, sin dona) y no pide la lista de activos de más.
    afirmar(await p().evaluar("!!document.querySelector('[data-fila=activosTotales]') && !document.querySelector('.dona')"), 'con Inversiones apagado «Lo que tienes» debía quedar con sus barras, sin dona')
    afirmar((await cuantos('GET /api/v1/activos')) === 0, 'con Inversiones apagado el panorama no debía pedir la lista de activos: ' + JSON.stringify(await enviados()))
    // Alcance E (P5): con Deudas apagado «Lo que debes» queda con sus barras, sin dona, y el panorama no pide la lista de pasivos de más.
    afirmar(await p().evaluar("!!document.querySelector('ul.barras.pasivos [data-fila=pasivosTotales]') && !document.querySelector('.dona[data-dona=deudas]')"), 'con Deudas apagado «Lo que debes» debía quedar con sus barras, sin dona')
    afirmar((await cuantos('GET /api/v1/pasivos')) === 0, 'con Deudas apagado el panorama no debía pedir la lista de pasivos: ' + JSON.stringify(await enviados()))
    afirmar(await p().evaluar("!!document.querySelector('[data-sin-alta=deudas]')"), 'debía explicarse por qué no hay «Nueva deuda»')
    const t = await texto()
    afirmar(t.includes('Mostrar deudas inactivas') && (await existeBoton('Actualizar saldo')) && (await existeBoton('Editar')), 'la lista y sus acciones deben permanecer')
  })

  await g.paso('la deuda existente se puede EDITAR y se le puede ACTUALIZAR el saldo con el módulo apagado', async () => {
    await clic('Editar')
    await p().esperarTexto('Editar deuda')
    await p().e2e('llenar', 'Cuota mensual prevista', '120.00')
    await clic('Guardar')
    await p().esperarSinTexto('Editar deuda')
    afirmar((await api('GET', '/deudas'))[0].pagoMensual === '120.00', 'la cuota debía quedar en 120.00')
    await clic('Actualizar saldo')
    await p().esperarTexto('Actualizar saldo de')
    await p().e2e('llenar', 'Saldo actual', '900.00')
    await clic('Guardar saldo')
    await p().esperarSinTexto('Actualizar saldo de')
    afirmar((await api('GET', '/deudas'))[0].saldoActual === '900.00', 'el saldo debía quedar en 900.00')
  })

  await g.paso('Activos con Reserva e Inversiones apagados: el activo marcado conserva su distintivo y «Quitar de la reserva»; el líquido sin marcar NO ofrece «Marcar»; la inversión existente sigue visible', async () => {
    await clic('Activos y reserva')
    await p().esperarTexto('Fondo E2E')
    const t = await texto()
    afirmar(t.includes('Caja E2E') && t.includes('Reserva de emergencia') && t.includes('Efectivo E2E') && t.includes('Fondo E2E'), 'los tres activos deben verse: ' + t.slice(0, 300))
    afirmar(await existeBoton('Quitar de la reserva'), '«Quitar de la reserva» debe permanecer en el activo ya marcado')
    afirmar(!(await existeBoton('Marcar como reserva')), '«Marcar como reserva» (creación de la marca) debía retirarse')
  })

  await g.paso('«Nuevo activo» no ofrece «Inversión»; el activo de inversión existente conserva su tipo y se puede EDITAR', async () => {
    await clic('Nuevo activo')
    await p().esperarTexto('Nuevo activo')
    const tipos = await opcionesDe('Tipo')
    afirmar(JSON.stringify(tipos) === JSON.stringify(['LIQUIDO', 'INMUEBLE', 'VEHICULO', 'OTRO']), 'tipos al crear: ' + JSON.stringify(tipos))
    await clic('Cancelar')
    for (let i = 0; i < 40 && (await p().evaluar("!!document.querySelector('form')")); i++) await dormir(150)
    // editar la inversión existente (tercera fila: Caja, Efectivo y Fondo en el orden de la lista)
    const fila = await p().evaluar(`[...document.querySelectorAll('li.fila')].findIndex((li) => li.innerText.includes('Fondo E2E'))`)
    afirmar(fila >= 0, 'no se encontró la fila del fondo')
    await p().evaluar(`[...document.querySelectorAll('li.fila')][${fila}].querySelector('button.enlace:not(.peligro)').click()`)
    // «Editar» es el último botón de enlace no peligroso de la fila (puede haber «Quitar de la reserva» antes)
    await p().esperarTexto('Editar activo')
    const f = await p().evaluar("(() => { const s = document.querySelector('form select'); return { valor: s.value, deshabilitado: s.disabled } })()")
    afirmar(f.valor === 'INVERSION' && f.deshabilitado, 'la inversión existente debía conservar su tipo: ' + JSON.stringify(f))
    await p().e2e('llenar', 'Valor', '2100.00')
    await clic('Guardar')
    await p().esperarSinTexto('Editar activo')
    afirmar((await api('GET', '/activos')).find((a) => a.id === ids.fondo).valor === '2100.00', 'el valor de la inversión debía quedar en 2100.00')
  })

  await g.paso('Movimientos: «Nuevo movimiento» no ofrece «Pago de deuda»; el pago existente se ve, se filtra y al EDITARLO conserva su tipo', async () => {
    await irA('#/movimientos', 'Movimientos')
    await p().esperarTexto('Nuevo movimiento')
    afirmar((await texto()).includes('Pago de deuda') || (await texto()).includes('Pago deuda'), 'el pago de deuda existente debe seguir en la lista')
    afirmar(JSON.stringify((await opcionesDe('Tipo')).filter(Boolean)) === JSON.stringify(['INGRESO', 'GASTO', 'PAGO_DEUDA']), 'el filtro de la lista conserva sus tres tipos')
    await clic('Nuevo movimiento')
    await p().esperarTexto('Nuevo movimiento')
    await p().esperarCampo('Monto')
    const tipos = await p().evaluar(`[...document.querySelectorAll('form label')].filter((l) => l.innerText.trim().startsWith('Tipo')).map((l) => [...l.querySelector('select').options].map((o) => o.value))`)
    afirmar(JSON.stringify(tipos) === JSON.stringify([['INGRESO', 'GASTO']]), 'tipos al crear: ' + JSON.stringify(tipos))
    await clic('Cancelar')
    // editar el pago existente
    const idx = await p().evaluar(`[...document.querySelectorAll('li.fila')].findIndex((li) => /Pago/.test(li.innerText))`)
    afirmar(idx >= 0, 'no se encontró la fila del pago')
    await p().evaluar(`[...[...document.querySelectorAll('li.fila')][${idx}].querySelectorAll('button')].find((b) => b.innerText.trim() === 'Editar').click()`)
    await p().esperarTexto('Editar movimiento')
    const editar = await p().evaluar(`[...document.querySelectorAll('form label')].filter((l) => l.innerText.trim().startsWith('Tipo')).map((l) => [l.querySelector('select').value, [...l.querySelector('select').options].map((o) => o.value)])`)
    afirmar(editar[0][0] === 'PAGO_DEUDA' && editar[0][1].includes('PAGO_DEUDA'), 'el pago editado conserva su tipo: ' + JSON.stringify(editar))
    await clic('Cancelar')
  })

  await g.paso('Más: «Funciones desactivadas (4)» sin la función apagada entre los accesos; los análisis guardados se alcanzan desde ahí', async () => {
    await irA('#/mas', 'Herramientas que usas de vez en cuando')
    const t = await texto()
    afirmar(t.includes('Funciones desactivadas (4)'), 'debía decir (4): ' + t.slice(0, 300))
    afirmar(!t.includes('No disponible'), 'lo apagado no debe quedar como acceso en «Más»')
    afirmar(t.includes('Personalizar mi app'), '«Personalizar mi app» sigue')
    await p().e2e('clickContiene', 'Funciones desactivadas (4)')
    await p().esperarTexto('Ver análisis guardados')
    await p().evaluar("document.querySelector('[data-acceso=analisis-guardados]').click()")
    await p().esperarTexto('Análisis')
    afirmar((await p().evaluar('location.hash')).startsWith('#/analisis'), 'debía abrir los análisis guardados: ' + (await p().evaluar('location.hash')))
  })

  await g.paso('Funciones desactivadas: reactivar Deudas pide confirmación y guarda con UN solo PUT /perfil; no cambia ningún dato', async () => {
    fotoAntes = await foto()
    await irA('#/mas', 'Funciones desactivadas (4)')
    await p().e2e('clickContiene', 'Funciones desactivadas (4)')
    await p().esperarTexto('Lo que apagaste no se borra')
    await vaciarEnviados()
    await p().evaluar("document.querySelector('[data-modulo=moduloDeudas] button').click()")
    await p().esperarTexto('Se activará: Deudas.')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'sin confirmar no se escribe nada')
    await clic('Confirmar')
    await p().esperarTexto('Listo: se activó Deudas.')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 1, 'un solo PUT /perfil')
    const pf = (await api('GET', '/perfil')).perfil
    afirmar(pf.moduloDeudas === true && pf.moduloReserva === false && pf.moduloInversiones === false && pf.moduloAnalisis === false, 'solo Deudas debía reactivarse: ' + JSON.stringify(pf))
    afirmar((await texto()).includes('Reserva para emergencias'), 'la lista sigue con lo demás')
  })

  await g.paso('reactivar Análisis avisa que activará también lo que necesita; tras confirmar, «Analizar» vuelve a Inicio y los datos siguen idénticos', async () => {
    await p().evaluar("document.querySelector('[data-modulo=moduloAnalisis] button').click()")
    await p().esperarTexto('Se activarán: Análisis de mi situación y Reserva para emergencias.')
    afirmar((await texto()).includes('también se activará'), 'debía avisar de Reserva: ' + (await texto()).slice(0, 400))
    await clic('Confirmar')
    await p().esperarTexto('Listo: se activaron Análisis de mi situación y Reserva para emergencias.')
    const pf = (await api('GET', '/perfil')).perfil
    afirmar(pf.moduloAnalisis && pf.moduloDeudas && pf.moduloReserva && pf.moduloInversiones === false, 'Análisis y lo que necesita debían quedar activos: ' + JSON.stringify(pf))
    afirmar((await foto()) === fotoAntes, 'los datos financieros deben ser idénticos antes y después de reactivar')
    await irA('#/', INICIO)
    afirmar(await esperarBotonAnalizar(), 'el botón «Analizar» debía volver a Inicio (se esperó hasta 15 s)')
    afirmar(!(await p().evaluar("!!document.querySelector('[data-no-disponible=analizar]')")), 'ya no debe decir «No disponible»')
  })

  await g.paso('reactivar Deudas devuelve «Nueva deuda» y «Pago de deuda» al crear', async () => {
    await vaciarEnviados()
    await irA('#/patrimonio', 'Mis cuentas')
    await p().esperarTexto('Tarjeta E2E')
    afirmar(await existeBoton('Nueva deuda'), '«Nueva deuda» debía volver')
    afirmar((await cuantos('GET /api/v1/deudas')) === 0, 'con Deudas activo NO se consulta si hay deudas (solo la lista activa del panel): ' + JSON.stringify(await enviados()))
    await irA('#/movimientos', 'Movimientos')
    await clic('Nuevo movimiento')
    await p().esperarCampo('Monto')
    const tipos = await p().evaluar(`[...document.querySelectorAll('form label')].filter((l) => l.innerText.trim().startsWith('Tipo')).map((l) => [...l.querySelector('select').options].map((o) => o.value))`)
    afirmar(JSON.stringify(tipos) === JSON.stringify([['INGRESO', 'GASTO', 'PAGO_DEUDA']]), 'tipos al crear con Deudas activo: ' + JSON.stringify(tipos))
    await clic('Cancelar')
    await cerrarSesionNativo()
  })

  await g.paso('Beto (sin datos) con Deudas apagado: «Deudas» se pliega y la pestaña inicial es «Activos y reserva», nunca una oculta; el atajo «Ver todo» no existe', async () => {
    await entrar(BETO)
    await api('PUT', '/perfil', { ...PERFIL_APAGADO, enfoque: 'COMPLETO' })
    await irA('#/patrimonio', 'Mis cuentas')
    await p().esperarTexto('Nuevo activo')
    const tabs = await pestanas()
    afirmar(JSON.stringify(tabs) === JSON.stringify([['Activos y reserva', true], ['Otros pasivos', false]]), 'pestañas: ' + JSON.stringify(tabs))
    // aunque el atajo pida «deudas», una pestaña oculta nunca se selecciona
    await irA('#/patrimonio?pestana=deudas', 'Mis cuentas')
    await p().esperarTexto('Nuevo activo')
    afirmar(JSON.stringify(await pestanas()) === JSON.stringify([['Activos y reserva', true], ['Otros pasivos', false]]), 'la pestaña oculta no debe seleccionarse')
    await irA('#/', INICIO)
    afirmar(!(await p().evaluar("!!document.querySelector('[data-atajo]')")), '«Ver todo» no tiene atajo')
    await irA('#/mas', 'Funciones desactivadas (4)')
  })

  const SOLO_GASTOS = { d: false, r: false, i: false, a: false }
  const modulos = (x) => ({ d: x.moduloDeudas, r: x.moduloReserva, i: x.moduloInversiones, a: x.moduloAnalisis })
  const CONJUNTO = 'Se activarán: Análisis de mi situación, Deudas y Reserva para emergencias.'

  await g.paso('Beto: reactivar Análisis cuando faltan Deudas y Reserva a la vez; la confirmación nombra el conjunto completo y no escribe nada', async () => {
    await p().e2e('clickContiene', 'Funciones desactivadas (4)')
    await p().esperarTexto('Lo que apagaste no se borra')
    await vaciarEnviados()
    await p().evaluar("document.querySelector('[data-modulo=moduloAnalisis] button').click()")
    await p().esperarTexto(CONJUNTO)
    const caja = await p().evaluar("document.querySelector('[data-confirmar=moduloAnalisis]').innerText.replace(/\\s+/g, ' ').trim()")
    console.log('      confirmación: ' + caja)
    afirmar(caja.includes(CONJUNTO) && caja.includes('Confirmar') && caja.includes('Cancelar'), 'confirmación inesperada: ' + caja)
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'antes de confirmar no se escribe nada')
    afirmar(JSON.stringify(modulos((await api('GET', '/perfil')).perfil)) === JSON.stringify(SOLO_GASTOS), 'el perfil no debía cambiar')
  })

  await g.paso('Beto: «Cancelar» la confirmación: cero PUT y el perfil queda sin cambios', async () => {
    await clic('Cancelar')
    await dormir(400)
    afirmar(!(await p().evaluar("!!document.querySelector('[data-confirmar]')")), 'la confirmación debía cerrarse')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'cancelar no debe escribir')
    afirmar(JSON.stringify(modulos((await api('GET', '/perfil')).perfil)) === JSON.stringify(SOLO_GASTOS), 'el perfil debía quedar igual')
  })

  await g.paso('Beto: «Confirmar» hace UN solo PUT /perfil; Análisis, Deudas y Reserva quedan activos (Inversiones no) y el mensaje los nombra a todos', async () => {
    await p().evaluar("document.querySelector('[data-modulo=moduloAnalisis] button').click()")
    await p().esperarTexto(CONJUNTO)
    await clic('Confirmar')
    await p().esperarTexto('Listo: se activaron Análisis de mi situación, Deudas y Reserva para emergencias.')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 1, 'exactamente un PUT /perfil: ' + JSON.stringify(await enviados()))
    afirmar(JSON.stringify(modulos((await api('GET', '/perfil')).perfil)) === JSON.stringify({ d: true, r: true, i: false, a: true }), 'conjunto final: ' + JSON.stringify(modulos((await api('GET', '/perfil')).perfil)))
    afirmar((await texto()).includes('Inversiones') && !(await p().evaluar("!!document.querySelector('[data-modulo=moduloAnalisis]')")), 'solo debía quedar Inversiones en la lista')
    await cerrarSesionNativo()
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
