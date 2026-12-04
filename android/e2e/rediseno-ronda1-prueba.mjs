// Rediseño, ronda 1 (fases 1, 2 y 5; docs/plan-rediseño-visual.md) en el EMULADOR, variante `prueba` (Supabase SIMULADO): acceso nativo nuevo, una sola
// cabecera con la hoja «Cuenta», Inicio con accesos rápidos y mes en español, y pestaña de chat. Cuenta NUEVA en cada ejecución (no se borra nada).
// Deja la escala de letra en 1.0. Uso: node e2e/rediseno-ronda1-prueba.mjs [carpeta-de-capturas]   (variable ESCALA, por omisión 1.0)
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  S, abrirCuenta, adb, cerrarPagina, cerrarSesionNativo, conectarPrueba, dump, esperarNativo, hayCuentaAbierta, huellaCorta, iniciarSesionPorLaPantalla,
  nodos, prepararTransporteSimulado, pulsarNativo, textos, tocarNodo, uidDeSimulado,
} from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const ESCALA = process.env.ESCALA ?? '1.0'
const g = new Guion(`Rediseño, ronda 1 (variante prueba, Supabase simulado, emulador, letra ${ESCALA})`)
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 65}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 65) }
const p = () => S.p
const captura = async (nombre) => { if (!SALIDA) return; await dormir(500); await p().captura(`${SALIDA}/${nombre}-${ESCALA}.png`) }
const clave = () => nodos(dump()).filter((x) => x.class === 'android.widget.EditText')[1]
const barra = () =>
  p().evaluar(`[...document.querySelectorAll('nav.menu a > span')].map((s) => { const r = document.createRange(); r.selectNodeContents(s); const c = r.getBoundingClientRect(), e = s.parentElement.getBoundingClientRect()
    return { texto: s.textContent, renglones: new Set([...r.getClientRects()].map((q) => Math.round(q.top))).size, dentro: c.left >= e.left - 0.5 && c.right <= e.right + 0.5 } })`)

try {
  await g.paso('acceso nuevo: marca, campos etiquetados, «Ver», «Entrar», Google y el pie; sin estado interno a la vista', async () => {
    adb('shell', 'settings', 'put', 'system', 'font_scale', ESCALA)
    await prepararTransporteSimulado()
    const { texto } = await esperarNativo((_x, t) => t.includes('Versión de prueba'), 'el acceso', 30000)
    for (const t of ['FinSana', 'Tu mes, de un vistazo', 'Correo', 'Contraseña', 'Ver', 'Entrar', 'Continuar con Google', 'Educativo: no es asesoría financiera.']) afirmar(texto.includes(t), 'falta: ' + t)
    afirmar(!texto.includes('Sin sesión') && !texto.includes('prueba técnica'), 'no debe verse el estado interno: ' + texto)
  })

  await g.paso('campos vacíos: error junto a los campos', async () => {
    await pulsarNativo('Entrar')
    await esperarNativo((_x, t) => t.includes('Escribe tu correo y tu contraseña.'), 'el error', 10000)
  })

  await g.paso('«Ver» muestra la contraseña y «Ocultar» la vuelve a tapar', async () => {
    tocarNodo(clave())
    adb('shell', 'input', 'text', 'abc123ficticia')
    if (adb('shell', 'dumpsys', 'input_method').includes('mInputShown=true')) adb('shell', 'input', 'keyevent', '4')
    await dormir(700)
    const tapada = clave().text
    afirmar(!tapada.includes('abc123'), 'la contraseña debía estar tapada')
    await pulsarNativo('Ver')
    await dormir(600)
    afirmar(clave().text === 'abc123ficticia', 'con «Ver» debía leerse; se ve: ' + clave().text.length + ' caracteres')
    await pulsarNativo('Ocultar')
    await dormir(600)
    afirmar(!clave().text.includes('abc123'), 'con «Ocultar» debía taparse')
  })

  await g.paso('al entrar hay UNA sola cabecera: «FinSana» y «Cuenta»; el correo y el identificador no están a la vista', async () => {
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    const { texto, xml } = await esperarNativo((x) => hayCuentaAbierta(x), 'la pantalla de datos', 30000)
    afirmar(!texto.includes(ANA.correo) && !texto.includes('ID técnico') && !texto.includes('Cerrar sesión'), 'no deben verse sin abrir «Cuenta»: ' + texto.slice(0, 200))
    afirmar(nodos(xml).filter((x) => x.text === 'FinSana').length === 1, 'la marca debía aparecer una sola vez')
    S.p = await conectarPrueba()
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
    afirmar(!(await p().evaluar("!!document.querySelector('header .marca, header .usuario')")), 'la cabecera web debía haber desaparecido')
  })

  await g.paso('la hoja «Cuenta» tiene el correo, el identificador técnico y «Cerrar sesión», y «Volver» la cierra', async () => {
    const t = await abrirCuenta()
    afirmar(t.includes(ANA.correo) && t.includes(`ID técnico de la base: ${huellaCorta(ANA.uid)}`) && !t.includes(ANA.uid), 'contenido de la hoja: ' + t.slice(0, 200))
    await pulsarNativo('Volver')
    await esperarNativo((x, s) => hayCuentaAbierta(x) && !s.includes('Cerrar sesión'), 'la hoja cerrada', 10000)
  })

  await g.paso('Inicio: accesos rápidos, mes en español con flechas y sin botón flotante', async () => {
    await p().e2e('click', 'Configurar después')
    await p().esperarTexto('Registrar movimiento', 20000)
    const m = await p().evaluar("({ opcion: document.querySelector('.selector-mes select')?.selectedOptions[0].textContent, flotante: !!document.querySelector('.boton-fijo'), accesos: [...document.querySelectorAll('.acceso-rapido')].map((a) => a.innerText.trim()), ingles: /January|December|November/.test(document.body.innerText) })")
    afirmar(/ de \d{4}$/.test(m.opcion) && !m.ingles, 'mes: ' + m.opcion)
    afirmar(!m.flotante, 'no debe haber botón flotante')
    afirmar(['Registrar movimiento', 'Asistente', 'Mis cuentas'].every((t) => m.accesos.includes(t)), 'accesos: ' + JSON.stringify(m.accesos))
    const antes = m.opcion
    await p().evaluar("document.querySelector('.selector-mes button[aria-label=\"Mes anterior\"]').click()")
    await dormir(800)
    afirmar((await p().evaluar("document.querySelector('.selector-mes select').selectedOptions[0].textContent")) !== antes, '«‹» debía cambiar de mes')
    await p().evaluar("document.querySelector('.selector-mes button[aria-label=\"Mes siguiente\"]').click()")
    await dormir(800)
    await captura('r1-inicio')
  })

  await g.paso('barra inferior: ningún rótulo se parte ni se sale; con letra normal, la pestaña «Chat» va en el centro', async () => {
    await dormir(600)
    const b = await barra()
    console.log('      barra: ' + b.map((x) => `${x.texto}(${x.renglones}${x.dentro ? '' : ', se sale'})`).join(' · '))
    afirmar(b.every((x) => x.dentro && x.renglones <= x.texto.trim().split(/\s+/).length), 'rótulos: ' + JSON.stringify(b))
    if (ESCALA === '1.0') afirmar(b.length === 5 && b[2].texto === 'Chat', 'con letra normal debía haber cinco pestañas con «Chat» en el centro')
    else if (b.length === 4) console.log('      con esta letra la pestaña «Chat» no cabe: queda la tarjeta «Asistente» de Inicio')
  })

  await g.paso('el chat se abre desde la tarjeta «Asistente»', async () => {
    await p().evaluar("[...document.querySelectorAll('.acceso-rapido')].find((a) => a.innerText.trim() === 'Asistente').click()")
    await p().esperarTexto('Tu pregunta')
    afirmar((await p().evaluar('location.hash')) === '#/chat', 'debía abrir el chat')
    await captura('r1-chat')
  })

  await g.paso('«Cuenta» → «Cerrar sesión» vuelve al acceso', async () => {
    cerrarPagina()
    const t = await cerrarSesionNativo()
    afirmar(t.includes('Entrar') && !textos(dump()).includes(ANA.correo + ' | ID'), 'debía volver al acceso')
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0') } catch { /* nada */ }
  try { if (hayCuentaAbierta(dump())) await cerrarSesionNativo() } catch { /* sin sesión */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
