// B3 en el EMULADOR, variante `prueba` (Supabase SIMULADO; sin red real ni credenciales reales): el recorrido del cuestionario de personalización en la
// interfaz y la WebView REALES: oferta de primer uso, «Configurar después», seis preguntas, revisión con sugerencias y conflictos, confirmación con UN
// solo PUT /perfil, repetición desde el perfil vigente, cancelación, recreación de la WebView (Page.crash) y cierre de cuenta con la confirmación en curso.
// Cuentas NUEVAS en cada ejecución (correos con sufijo numérico; no se borra nada). Uso: node e2e/cuestionario-prueba.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  S, adb, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarNativo, huellaCorta, iniciarSesionPorLaPantalla, prepararTransporteSimulado, pulsarNativo,
  uidDeSimulado,
} from './ayudas-prueba.mjs'

const g = new Guion('Cuestionario de personalización (interfaz y WebView reales de la variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const cuenta = (prefijo, k, nombre) => ({ correo: `${prefijo}${n + k}@ejemplo.test`, clave: 'clave-ficticia-' + (prefijo === 'ana' ? 'A' : 'B'), uid: uidDeSimulado(prefijo, n + k) })
const ANA = cuenta('ana', 0, 'A') // recorrido completo y repetición
const BETO = cuenta('beto', 0, 'B') // «Configurar después»
const CARLA = cuenta('ana', 1, 'C') // cancelar, recreación y conflictos
const DIEGO = cuenta('beto', 1, 'D') // cierre de cuenta con la confirmación en curso
const p = () => S.p

// ------------------------------------------------------------------------------------------------ ayudas
const BIENVENIDA = 'Vamos a ajustar FinSana a tu manera'
const INICIO = 'Registrar movimiento'

/** Entra con la pantalla nativa y espera `esperado` en la WebView (la oferta de primer uso reemplaza a Inicio). */
async function entrar(c, esperado) {
  await iniciarSesionPorLaPantalla(c.correo, c.clave)
  const { texto } = await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'la pantalla de datos', 30000)
  afirmar(texto.includes(`ID técnico de la base: ${huellaCorta(c.uid)}`), 'el ID técnico debe ser el de esta cuenta')
  S.p = await conectarPrueba()
  await S.p.esperarTexto(esperado, 20000)
  await instalar()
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
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify(url)}, cuerpo: ${JSON.stringify(cuerpo)} }))
  })`)
const perfil = async () => JSON.parse((await pedir('GET', '/api/v1/perfil')).cuerpo)

/** Registra cada petición que la interfaz manda por el puente (solo método y ruta; nunca cuerpos). */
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
const hash = () => p().evaluar('location.hash')
const clic = (t) => p().e2e('click', t)
const marcar = (etiqueta, estado = true) => p().e2e('marcar', etiqueta, estado)
const marcado = (nombre) => p().evaluar(`document.querySelector('input[name=${nombre}]:checked')?.closest('label')?.innerText ?? null`)
const hayMarcados = (nombre) => p().evaluar(`document.querySelectorAll('input[name=${nombre}]:checked').length`)
const linea = (campo) => p().evaluar(`(() => { const li = document.querySelector('[data-campo=${campo}]'); return li ? { origen: li.dataset.origen, texto: li.innerText.replace(/\\s+/g, ' ').trim() } : null })()`)
const existe = (selector) => p().evaluar(`!!document.querySelector(${JSON.stringify(selector)})`)
const confirmarHabilitado = () => p().evaluar(`(() => { const b = [...document.querySelectorAll('button')].find((x) => x.innerText.trim() === 'Confirmar'); return b ? !b.disabled : null })()`)
const pulsarOpcion = (opcion) => p().evaluar(`document.querySelector('[data-opcion=${opcion}]').click()`)

async function avanzarA(n) {
  await clic(n === 6 ? 'Revisar' : 'Siguiente')
  await p().esperarTexto(n === 6 ? 'Revisión de tu configuración' : `Pregunta ${n + 1} de 6`)
}
/** Desde la bienvenida hasta la revisión sin responder nada (solo «Siguiente»). */
async function hastaLaRevision() {
  await clic('Empezar')
  await p().esperarTexto('Pregunta 1 de 6')
  for (let i = 1; i <= 6; i++) await avanzarA(i)
}

/** Fuerza la caída del renderizador: la app recrea la pantalla (WebView NUEVA de la misma apertura). */
async function recrear(esperado) {
  await p().evaluar('window.__marcaDeDocumento = 1')
  try { await p().enviar('Page.crash') } catch { /* la conexión se cierra al caer el renderizador */ }
  cerrarPagina()
  await dormir(3000)
  let ultimo = 'sin intentos'
  for (let i = 0; i < 10; i++) {
    try {
      S.p = await conectarPrueba(15000)
      await S.p.esperarTexto(esperado, 20000)
      afirmar(await p().evaluar('window.__marcaDeDocumento === undefined'), 'debía ser un documento nuevo')
      await instalar()
      return
    } catch (e) { ultimo = String(e.message ?? e); cerrarPagina(); await dormir(1500) }
  }
  throw new Error('No se recreó la WebView: ' + ultimo)
}

const CONFIG_ANA = { enfoque: 'DEUDAS', vista: 'SENCILLA', explicacion: 'UNA_ACCION', moduloGastos: true, moduloDeudas: true, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false }
const soloCampos = (pf) => Object.fromEntries(Object.keys(CONFIG_ANA).map((k) => [k, pf[k]]))

let fechaAna // actualizadoEn de Ana tras el primer guardado
let creadoAna

try {
  await g.paso('arranque limpio: transporte simulado y acceso de Ana (cuenta nueva, perfil sin configurar)', async () => {
    await prepararTransporteSimulado()
    await entrar(ANA, BIENVENIDA)
  })

  await g.paso('Ana: la comprobación de primer uso lleva al cuestionario (perfil sin configurar y apertura sin posponer); Inicio no aparece', async () => {
    afirmar((await hash()) === '#/personalizar', 'debía estar en #/personalizar: ' + (await hash()))
    const t = await texto()
    afirmar(t.includes('6 preguntas cortas') && t.includes('Tus datos se quedan en este teléfono'), 'falta la explicación breve')
    afirmar(!t.includes(INICIO), 'Inicio no debe mostrarse todavía')
    afirmar((await p().evaluar("document.querySelectorAll('.bienvenida .garantias li svg').length")) === 2, 'las dos promesas deben llevar icono')
    afirmar(t.includes('no se pierde nada'), 'debe decir que dejarlo para después no pierde nada')
    afirmar((await p().evaluar("[...document.querySelectorAll('.bienvenida .acciones button')].map((b) => b.innerText.trim()).join('|')")) === 'Empezar|Configurar después', 'los botones de la bienvenida')
    afirmar((await perfil()).configurado === false, 'el perfil debía seguir sin configurar')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'todavía no debe haberse escrito nada')
  })

  await g.paso('Ana recorre las seis preguntas: principiante, salir de deudas, «tengo deudas»; las sugerencias llegan preseleccionadas y marcadas «Sugerido»', async () => {
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    afirmar(await p().evaluar("document.querySelectorAll('.etapas li').length === 3 && document.querySelector('.etapas li.actual').innerText.includes('Sobre ti') && document.querySelectorAll('.etapas li.vista').length === 0"), 'la etapa debía ser «Sobre ti» con 0 etapa(s) lista(s)')
    afirmar(await p().evaluar("document.querySelector('.progreso').getAttribute('aria-valuenow') === '1'"), 'el avance de la pregunta 1')
    await marcar('Principiante')
    await avanzarA(1)
    afirmar((await texto()).includes('¿Qué te gustaría lograr primero?'), 'P2')
    await marcar('Salir de deudas')
    await avanzarA(2)
    await marcar('Tengo deudas')
    await avanzarA(3)
    afirmar((await texto()).includes('¿Qué funciones quieres usar?'), 'P4')
    afirmar(await p().evaluar("document.querySelectorAll('.etapas li').length === 3 && document.querySelector('.etapas li.actual').innerText.includes('Qué quieres ver') && document.querySelectorAll('.etapas li.vista').length === 1"), 'la etapa debía ser «Qué quieres ver» con 1 etapa(s) lista(s)')
    afirmar(await p().evaluar("document.querySelector('[data-modulo=moduloDeudas] input').checked"), 'Deudas debía venir activada por la sugerencia')
    afirmar(await existe('[data-modulo=moduloDeudas] [data-origen=SUGERIDO]'), 'Deudas debía llevar la etiqueta «Sugerido»')
    afirmar(!(await p().evaluar("document.querySelector('[data-modulo=moduloReserva] input').checked")), 'Reserva no se sugirió')
    afirmar(await p().evaluar("document.querySelector('input[disabled][checked], input:disabled').checked"), 'Gastos y movimientos debe estar activo y bloqueado')
    await avanzarA(4)
    afirmar(await p().evaluar("document.querySelectorAll('.etapas li').length === 3 && document.querySelector('.etapas li.actual').innerText.includes('Cómo quieres verlo') && document.querySelectorAll('.etapas li.vista').length === 2"), 'la etapa debía ser «Cómo quieres verlo» con 2 etapa(s) lista(s)')
    afirmar((await marcado('vista'))?.startsWith('Sencilla'), 'la vista debía venir preseleccionada en Sencilla: ' + (await marcado('vista')))
    afirmar(await existe('[data-origen=SUGERIDO]'), 'la vista debía llevar «Sugerido»')
    await avanzarA(5)
    afirmar((await marcado('explicacion'))?.startsWith('Destacar una acción'), 'el estilo debía venir preseleccionado: ' + (await marcado('explicacion')))
    afirmar(!(await texto()).includes('Una sola acción a la vez'), 'las etiquetas nuevas, no las de Mi perfil')
    await avanzarA(6)
  })

  await g.paso('revisión: cada ajuste con origen y motivo, sin conflictos; «Atrás» y «Cambiar» con la nota «Aplicar» (sin sobrescribir en silencio)', async () => {
    afirmar((await linea('enfoque')).origen === 'ELEGIDO', 'enfoque elegido')
    afirmar((await linea('moduloDeudas')).origen === 'SUGERIDO' && (await linea('moduloDeudas')).texto.includes('Sugerido por tu respuesta: tienes deudas'), 'Deudas sugerido con su motivo')
    afirmar((await linea('moduloReserva')).origen === 'NEUTRO', 'Reserva neutra')
    afirmar(!(await existe('[data-conflicto]')), 'no debía haber conflictos')
    afirmar((await confirmarHabilitado()) === true, 'Confirmar debía estar habilitado')
    await clic('Atrás')
    await p().esperarTexto('Pregunta 6 de 6')
    await clic('Revisar')
    await p().esperarTexto('Revisión de tu configuración')
    // «Cambiar» en la línea de vista -> pregunta 5 -> elegir Detallada -> volver a la revisión
    await p().evaluar("document.querySelector('[data-campo=vista] button').click()")
    await p().esperarTexto('Volver a la revisión')
    await marcar('Detallada')
    await clic('Listo')
    await p().esperarTexto('Revisión de tu configuración')
    afirmar((await linea('vista')).origen === 'ELEGIDO' && (await linea('vista')).texto.includes('Detallada'), 'la vista debía quedar Detallada, elegida')
    afirmar(await existe('[data-sugerencia=vista]'), 'debía aparecer la nota: tu respuesta sugeriría Sencilla')
    afirmar((await linea('vista')).texto.includes('Detallada'), 'la nota NO debe cambiar el valor elegido')
    afirmar((await confirmarHabilitado()) === true, 'una nota no bloquea Confirmar')
    await p().evaluar("document.querySelector('[data-sugerencia=vista] button').click()")
    await dormir(300)
    afirmar((await linea('vista')).texto.includes('Sencilla') && (await linea('vista')).origen === 'SUGERIDO', 'tras «Aplicar» la vista pasa a Sencilla (sugerida)')
    afirmar(!(await existe('[data-sugerencia=vista]')), 'la nota debía desaparecer')
  })

  await g.paso('Confirmar: UN solo PUT /perfil con la configuración revisada; no se llamó a la ruta de posponer; los datos financieros no cambian', async () => {
    await vaciarEnviados()
    await clic('Confirmar')
    await p().esperarTexto(INICIO, 20000)
    afirmar((await cuantos('PUT /api/v1/perfil')) === 1, `debía haber exactamente un PUT /perfil: ${JSON.stringify(await enviados())}`)
    afirmar((await cuantos('PUT /api/v1/personalizacion/pospuesto')) === 0, 'confirmar no debe posponer')
    const pf = await perfil()
    afirmar(pf.configurado === true, 'el perfil debía quedar configurado')
    afirmar(JSON.stringify(soloCampos(pf.perfil)) === JSON.stringify(CONFIG_ANA), 'perfil inesperado: ' + JSON.stringify(soloCampos(pf.perfil)))
    fechaAna = pf.perfil.actualizadoEn
    creadoAna = pf.perfil.creadoEn
    afirmar(JSON.parse((await pedir('GET', '/api/v1/deudas')).cuerpo).length === 0, 'el cuestionario no debe crear deudas')
    afirmar(JSON.parse((await pedir('GET', '/api/v1/activos')).cuerpo).length === 0, 'ni activos')
  })

  await g.paso('con el perfil ya configurado, una WebView nueva NO vuelve a ofrecer el cuestionario', async () => {
    await recrear(INICIO)
    afirmar((await hash()) !== '#/personalizar', 'no debía reabrirse el cuestionario')
    afirmar((await perfil()).configurado === true, 'el perfil sigue configurado')
  })

  await g.paso('repetición: «Personalizar mi app» en Más abre el cuestionario desde el perfil vigente; «Cancelar» no escribe nada', async () => {
    await clic('Más')
    await p().esperarTexto('Personalizar mi app')
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto('Partimos de tu configuración actual')
    const bs = await p().evaluar("[...document.querySelectorAll('button')].map((b) => b.innerText.trim())")
    afirmar(bs.includes('Empezar') && bs.includes('Cancelar') && !bs.includes('Configurar después'), 'botones de la repetición: ' + bs)
    await vaciarEnviados()
    await clic('Cancelar')
    await p().esperarTexto('Herramientas que usas de vez en cuando')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0 && (await cuantos('PUT /api/v1/personalizacion/pospuesto')) === 0, 'cancelar no debe escribir')
    afirmar((await perfil()).perfil.actualizadoEn === fechaAna, 'el perfil (incluido actualizadoEn) debía quedar intacto')
  })

  await g.paso('repetición sin cambios: se omiten 1 y 3, los campos aparecen «Actual», la revisión dice que no hay nada que guardar y no se escribe', async () => {
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto('Partimos de tu configuración actual')
    await vaciarEnviados()
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    afirmar((await hayMarcados('conocimiento')) === 0, 'la pregunta 1 debía empezar sin respuesta (no se reconstruye)')
    await avanzarA(1)
    afirmar((await marcado('enfoque'))?.startsWith('Salir de deudas') && (await existe('[data-origen=ACTUAL]')), 'el enfoque debía partir del perfil, marcado «Actual»')
    await avanzarA(2)
    afirmar((await hayMarcados('situacion')) === 0, 'la pregunta 3 debía empezar sin respuesta')
    await avanzarA(3)
    await avanzarA(4)
    await avanzarA(5)
    await avanzarA(6)
    afirmar((await texto()).includes('no hay nada que guardar'), 'debía avisar que no hay cambios')
    afirmar((await linea('moduloDeudas')).origen === 'ACTUAL', 'los campos conservan el origen actual')
    await clic('Salir sin cambios')
    await p().esperarTexto('Herramientas que usas de vez en cuando')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'sin cambios no se escribe')
    afirmar((await perfil()).perfil.actualizadoEn === fechaAna, 'actualizadoEn intacto')
  })

  await g.paso('repetición con respuesta nueva: la sugerencia es una nota con «Aplicar», nunca se aplica sola; cancelar a medias no escribe; la WebView caída no reabre el cuestionario', async () => {
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto('Partimos de tu configuración actual')
    await vaciarEnviados()
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await marcar('Avanzado') // sugeriría vista Detallada; el perfil vigente tiene Sencilla
    await avanzarA(1)
    await avanzarA(2)
    await avanzarA(3)
    await avanzarA(4)
    afirmar((await marcado('vista'))?.startsWith('Sencilla'), 'la vista vigente no cambia sola')
    afirmar(await existe('[data-sugerencia=vista]'), 'debía verse la nota con «Aplicar»')
    await clic('Cancelar')
    await p().esperarTexto('Herramientas que usas de vez en cuando')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'cancelar a medias no escribe')
    // de nuevo, y ahora cae la WebView en plena repetición: se descarta el borrador y NO se reabre
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto('Partimos de tu configuración actual')
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await avanzarA(1)
    await recrear(INICIO)
    afirmar((await hash()) !== '#/personalizar', 'una repetición interrumpida no se reabre sola')
    afirmar((await perfil()).perfil.actualizadoEn === fechaAna, 'el perfil vigente se conserva')
  })

  await g.paso('repetición con un cambio: Confirmar escribe UN PUT /perfil, conserva creadoEn y actualiza actualizadoEn', async () => {
    await clic('Más')
    await p().esperarTexto('Personalizar mi app')
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto('Partimos de tu configuración actual')
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await avanzarA(1)
    await avanzarA(2)
    await avanzarA(3)
    await avanzarA(4)
    await marcar('Detallada')
    await avanzarA(5)
    await avanzarA(6)
    await vaciarEnviados()
    await dormir(1100) // para que actualizadoEn cambie (resolución de segundos)
    await clic('Confirmar')
    await p().esperarTexto('Herramientas que usas de vez en cuando', 20000)
    afirmar((await cuantos('PUT /api/v1/perfil')) === 1, 'debía ser un único PUT /perfil')
    const pf = (await perfil()).perfil
    afirmar(pf.vista === 'DETALLADA' && pf.enfoque === 'DEUDAS' && pf.moduloDeudas === true, 'solo cambia lo elegido: ' + JSON.stringify(pf))
    afirmar(pf.creadoEn === creadoAna && pf.actualizadoEn !== fechaAna, 'creadoEn se conserva y actualizadoEn cambia')
    await cerrarSesionNativo()
  })

  await g.paso('Beto (otra cuenta, perfil sin configurar): «Configurar después» llama a la ruta de B2 y no escribe perfil; Inicio sin cuestionario', async () => {
    await entrar(BETO, BIENVENIDA)
    await vaciarEnviados()
    await clic('Configurar después')
    await p().esperarTexto(INICIO, 20000)
    afirmar((await cuantos('PUT /api/v1/personalizacion/pospuesto')) === 1, 'debía llamar una vez a la ruta de posponer')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0, 'no debe escribir el perfil')
    afirmar((await perfil()).configurado === false, 'sin fila de perfil')
    afirmar((await hash()) !== '#/personalizar', 'no vuelve a ofrecerse en el mismo documento')
  })

  await g.paso('Beto: con la apertura pospuesta una WebView nueva no ofrece el cuestionario; «Personalizar mi app» sigue en Más', async () => {
    await recrear(INICIO)
    const c = await p().evaluar('JSON.stringify(window.finsanaCapacidades)')
    afirmar(JSON.parse(c).personalizacionPospuesta === true, 'la capacidad debía decir pospuesta')
    afirmar((await hash()) !== '#/personalizar', 'no debía ofrecerse')
    await clic('Más')
    await p().esperarTexto('Personalizar mi app')
    await p().e2e('clickContiene', 'Personalizar mi app')
    await p().esperarTexto(BIENVENIDA)
    await clic('Configurar después') // idempotente: otra vez 204
    await p().esperarTexto(INICIO, 20000)
  })

  await g.paso('Beto cierra sesión y vuelve a entrar: apertura nueva, sigue sin configurar → se ofrece otra vez; lo pospuesto no se hereda', async () => {
    await cerrarSesionNativo()
    await entrar(BETO, BIENVENIDA)
    afirmar(JSON.parse(await p().evaluar('JSON.stringify(window.finsanaCapacidades)')).personalizacionPospuesta === false, 'apertura nueva: pospuesta en falso')
    await clic('Configurar después')
    await p().esperarTexto(INICIO, 20000)
    await cerrarSesionNativo()
  })

  await g.paso('Carla: cancelar en una pregunta descarta el borrador y no escribe; en el mismo documento no se reabre solo', async () => {
    await entrar(CARLA, BIENVENIDA)
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    await marcar('Principiante')
    await vaciarEnviados()
    await clic('Cancelar')
    await p().esperarTexto(INICIO, 20000)
    await dormir(1500)
    afirmar((await hash()) !== '#/personalizar', 'no debía reabrirse en el mismo documento')
    afirmar((await cuantos('PUT /api/v1/perfil')) === 0 && (await cuantos('PUT /api/v1/personalizacion/pospuesto')) === 0, 'cancelar no escribe ni pospone')
    afirmar((await perfil()).configurado === false, 'sin fila de perfil')
  })

  await g.paso('Carla: WebView recreada sin posponer y sin perfil → se ofrece desde el principio y el borrador se perdió', async () => {
    await recrear(BIENVENIDA)
    afirmar((await hash()) === '#/personalizar', 'debía ofrecerse de nuevo')
    await clic('Empezar')
    await p().esperarTexto('Pregunta 1 de 6')
    afirmar((await hayMarcados('conocimiento')) === 0, 'el borrador anterior se perdió: la pregunta 1 empieza sin respuesta')
  })

  await g.paso('Carla: conflictos C1 y C2 (análisis sin Deudas ni Reserva): Confirmar desactivado hasta resolver con opciones explícitas; luego un solo PUT', async () => {
    await avanzarA(1)
    await avanzarA(2)
    await avanzarA(3)
    await marcar('Análisis de mi situación')
    await avanzarA(4)
    await avanzarA(5)
    await avanzarA(6)
    afirmar(await existe('[data-conflicto=C1]') && (await existe('[data-conflicto=C2]')), 'debían verse C1 y C2')
    afirmar((await texto()).includes('no una exigencia del motor'), 'el mensaje aclara que es una regla del perfil, no del motor')
    afirmar((await confirmarHabilitado()) === false, 'Confirmar debía estar desactivado')
    afirmar((await linea('moduloDeudas')).texto.includes('Desactivado'), 'nada cambió solo: Deudas sigue desactivado')
    await pulsarOpcion('ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS')
    await dormir(300)
    afirmar(!(await existe('[data-conflicto=C1]')) && (await existe('[data-conflicto=C2]')), 'C1 resuelto y C2 pendiente')
    afirmar((await confirmarHabilitado()) === false, 'con C2 pendiente sigue desactivado')
    await pulsarOpcion('ACTIVAR_RESERVA_Y_MANTENER_ANALISIS')
    await dormir(300)
    afirmar((await confirmarHabilitado()) === true, 'resueltos ambos, Confirmar se habilita')
    await vaciarEnviados()
    await clic('Confirmar')
    await p().esperarTexto(INICIO, 20000)
    afirmar((await cuantos('PUT /api/v1/perfil')) === 1, 'un solo PUT /perfil')
    const pf = (await perfil()).perfil
    afirmar(pf.moduloAnalisis && pf.moduloDeudas && pf.moduloReserva, 'quedaron activos Análisis, Deudas y Reserva: ' + JSON.stringify(pf))
    afirmar(JSON.parse((await pedir('GET', '/api/v1/deudas')).cuerpo).length === 0, 'activar Deudas no crea ninguna deuda')
    afirmar(JSON.parse((await pedir('GET', '/api/v1/activos')).cuerpo).length === 0, 'activar Reserva no crea ningún activo')
    await cerrarSesionNativo()
  })

  await g.paso('Diego: se confirma y se cierra la cuenta de inmediato; después el perfil está completo o ausente, nunca parcial, y la WebView muere con la cuenta', async () => {
    await entrar(DIEGO, BIENVENIDA)
    await hastaLaRevision()
    await p().clickSinEsperar('Confirmar')
    await pulsarNativo('Cerrar sesión')
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('ID técnico de la base'), 'volver a la pantalla de acceso', 30000)
    cerrarPagina()
    await entrar(DIEGO, BIENVENIDA).catch(async () => {
      // si el PUT alcanzó a escribirse, el perfil ya está configurado y no hay oferta: se entra a Inicio
      await S.p?.esperarTexto(INICIO, 20000)
    })
    const pf = await perfil()
    if (pf.configurado) {
      const esperado = { enfoque: 'COMPLETO', vista: 'SENCILLA', explicacion: 'VARIAS_OPCIONES', moduloGastos: true, moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false }
      afirmar(JSON.stringify(soloCampos(pf.perfil)) === JSON.stringify(esperado), 'si existe, el perfil debe estar completo: ' + JSON.stringify(pf.perfil))
      console.log('      resultado observado: la confirmación alcanzó a escribirse ANTES del cierre (perfil completo)')
    } else {
      console.log('      resultado observado: la confirmación no llegó a ejecutarse (sin perfil)')
    }
    await cerrarSesionNativo()
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
