// Alcance D en el EMULADOR, variante `prueba` (Supabase SIMULADO): la sugerencia de categoría bajo «Concepto» (docs/propuesta-alcance-d.md, P2 y P8), en la
// interfaz y la WebView reales. Cuenta NUEVA en cada ejecución (no se borra nada). Deja la escala de letra en 1.0 al terminar.
// Uso: node e2e/sugerencia-prueba.mjs [carpeta-de-capturas]   (variable de entorno ESCALA, por omisión 1.0)
import { Guion, afirmar, dormir } from './cdp.mjs'
import { S, adb, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarNativo, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado } from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const ESCALA = process.env.ESCALA ?? '1.0'
const g = new Guion(`Sugerencia de categoría al registrar un movimiento (variante prueba, Supabase simulado, emulador, letra ${ESCALA})`)
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 60}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 60) }
const p = () => S.p

const categoria = () =>
  p().evaluar(`(() => { const l = [...document.querySelectorAll('form label')].find((x) => x.innerText.trim().startsWith('Categoría')); return l ? l.querySelector('select').value : null })()`)
const sugerencia = () =>
  p().evaluar(`(() => { const s = document.querySelector('.sugerencia-categoria'); if (!s) return null; const b = s.querySelector('button'); const r = b.getBoundingClientRect()
    return { texto: s.querySelector('span').innerText.trim(), boton: b.innerText.trim(), desactivado: b.disabled, alto: r.height, cabe: r.left >= 0 && r.right <= document.documentElement.clientWidth + 0.5 } })()`)
const escribir = async (concepto) => {
  await p().e2e('llenar', 'Concepto', concepto)
  await dormir(300)
}
async function entrar() {
  await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
  await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ID técnico de la base'), 'la pantalla de datos', 30000)
  S.p = await conectarPrueba()
}
/** Pide una ruta por el mismo puente que usa la interfaz. */
const pedir = (url) =>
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
    puente.postMessage(JSON.stringify({ id, metodo: 'GET', url: ${JSON.stringify(url)}, cuerpo: null }))
  })`)
async function contadores() {
  const r = await pedir('/api/v1/sugerencias/uso')
  afirmar(r.estado === 200, `GET /sugerencias/uso respondió ${r.estado}: ${r.cuerpo}`)
  return JSON.parse(r.cuerpo)
}
const igual = (hay, esperado) => afirmar(JSON.stringify(hay) === JSON.stringify(esperado), `contadores: ${JSON.stringify(hay)}; se esperaba ${JSON.stringify(esperado)}`)
/** El registro se envía sin esperar tras guardar: se consulta hasta que llega (máximo 5 s). */
async function esperarContadores(esperado) {
  let hay
  for (let i = 0; i < 25; i++) {
    hay = await contadores()
    if (JSON.stringify(hay) === JSON.stringify(esperado)) return
    await dormir(200)
  }
  igual(hay, esperado)
}
/** Registra un gasto nuevo. Con `elegida = null` toca «Usar»; si no, elige esa categoría en la lista. */
async function nuevo(concepto, elegida) {
  await p().e2e('click', 'Nuevo movimiento')
  await p().esperarCampo('Concepto')
  await p().e2e('llenar', 'Monto', '10')
  await escribir(concepto)
  if (elegida === null) await p().evaluar("document.querySelector('.sugerencia-categoria button').click()")
  else await p().e2e('elegir', 'Categoría', elegida)
  await dormir(300)
  await p().e2e('click', 'Guardar')
  await p().esperarSinTexto('Concepto (opcional)')
  await dormir(500)
}

try {
  await g.paso('arranque: cuenta nueva, pospone el cuestionario y abre «Nuevo movimiento»', async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', ESCALA)
    await prepararTransporteSimulado()
    await entrar()
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
    await p().e2e('click', 'Configurar después')
    await p().esperarTexto('Registrar movimiento', 20000)
    await p().evaluar("location.hash = '#/movimientos'")
    await p().esperarTexto('Nuevo movimiento')
    await p().e2e('click', 'Nuevo movimiento')
    await p().esperarCampo('Concepto')
  })

  await g.paso('sin concepto no hay sugerencia; «Gasolina» sugiere Transporte SIN cambiar la categoría', async () => {
    afirmar((await sugerencia()) === null, 'no debía haber sugerencia con el concepto vacío')
    await escribir('Gasolina')
    const s = await sugerencia()
    afirmar(s !== null && s.texto === 'Sugerido: Transporte' && s.boton === 'Usar' && !s.desactivado, 'sugerencia: ' + JSON.stringify(s))
    afirmar((await categoria()) === '', 'la categoría no debe cambiar sin tocar «Usar»; es: ' + (await categoria()))
    afirmar(s.cabe && s.alto >= 40, 'el botón debe caber a lo ancho y tener alto táctil: ' + JSON.stringify(s))
    if (SALIDA) {
      await p().evaluar("document.querySelector('.sugerencia-categoria').scrollIntoView({ block: 'center' })")
      await dormir(400)
      await p().captura(`${SALIDA}/sugerencia-${ESCALA}.png`)
    }
  })

  await g.paso('«Usar» elige la categoría sugerida y el botón queda desactivado', async () => {
    await p().evaluar("document.querySelector('.sugerencia-categoria button').click()")
    await dormir(300)
    afirmar((await categoria()) === 'TRANSPORTE', 'categoría tras «Usar»: ' + (await categoria()))
    afirmar((await sugerencia()).desactivado, 'con la categoría ya elegida el botón debía estar desactivado')
  })

  await g.paso('cambiar el concepto no cambia la categoría ya elegida; sin palabra conocida o con dos categorías no hay sugerencia', async () => {
    await escribir('Farmacia')
    afirmar((await sugerencia()).texto === 'Sugerido: Salud', 'sugerencia: ' + JSON.stringify(await sugerencia()))
    afirmar((await categoria()) === 'TRANSPORTE', 'la categoría elegida debía conservarse')
    await escribir('Regalo')
    afirmar((await sugerencia()) === null, 'sin palabra conocida no hay sugerencia')
    await escribir('café en el cine')
    afirmar((await sugerencia()) === null, 'con dos categorías no hay sugerencia')
  })

  await g.paso('con tipo «Ingreso» solo sugiere categorías de ingreso', async () => {
    await p().e2e('elegir', 'Tipo', 'INGRESO')
    await escribir('Gasolina')
    afirmar((await sugerencia()) === null, 'un gasto no se sugiere en un ingreso')
    await escribir('Quincena')
    afirmar((await sugerencia()).texto === 'Sugerido: Salario', 'sugerencia: ' + JSON.stringify(await sugerencia()))
    afirmar((await categoria()) === '', 'al cambiar de tipo la categoría queda sin elegir')
    await p().e2e('click', 'Cancelar')
    await p().esperarSinTexto('Concepto (opcional)')
  })

  await g.paso('antes de guardar nada, los contadores están en cero', async () => {
    igual(await contadores(), { conConcepto: 0, mostradas: 0, aceptadas: 0 })
  })

  await g.paso('guardar con «Usar»: cuenta mostrada y aceptada', async () => {
    await nuevo('Gasolina', null)
    await esperarContadores({ conConcepto: 1, mostradas: 1, aceptadas: 1 })
  })

  await g.paso('guardar con OTRA categoría: cuenta mostrada, no aceptada; sin palabra conocida: solo el movimiento con concepto', async () => {
    await nuevo('Farmacia', 'ALIMENTACION')
    await esperarContadores({ conConcepto: 2, mostradas: 2, aceptadas: 1 })
    await nuevo('Regalo', 'ALIMENTACION')
    await esperarContadores({ conConcepto: 3, mostradas: 2, aceptadas: 1 })
  })

  await g.paso('sin concepto o al EDITAR un movimiento no se cuenta nada', async () => {
    await nuevo('', 'TRANSPORTE')
    await p().evaluar("[...document.querySelector('li.fila').querySelectorAll('button')].find((b) => b.innerText.trim() === 'Editar').click()")
    await p().esperarTexto('Editar movimiento')
    await escribir('Gasolina')
    await p().e2e('elegir', 'Categoría', 'TRANSPORTE')
    await p().e2e('click', 'Guardar')
    await p().esperarSinTexto('Concepto (opcional)')
    await dormir(800)
    igual(await contadores(), { conConcepto: 3, mostradas: 2, aceptadas: 1 })
  })

  await g.paso('«Mi perfil» muestra los números', async () => {
    await p().evaluar("location.hash = '#/mi-perfil'")
    const t = await p().esperarTexto('Sugerencias de categoría')
    for (const linea of ['Movimientos nuevos con concepto: 3', 'Sugerencias mostradas: 2', 'Sugerencias aceptadas: 1', 'Aceptadas por cada movimiento con concepto: 33 %']) {
      afirmar(t.includes(linea), 'falta: ' + linea)
    }
    if (SALIDA) {
      await p().evaluar("document.querySelector('.uso-sugerencias').scrollIntoView({ block: 'center' })")
      await dormir(400)
      await p().captura(`${SALIDA}/sugerencia-perfil-${ESCALA}.png`)
    }
  })

  await g.paso('al cerrar y volver a abrir la misma cuenta, los números siguen', async () => {
    cerrarPagina()
    await cerrarSesionNativo()
    await entrar()
    igual(await contadores(), { conConcepto: 3, mostradas: 2, aceptadas: 1 })
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { await cerrarSesionNativo() } catch { /* sin sesión abierta */ }
  try { adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0') } catch { /* nada */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
