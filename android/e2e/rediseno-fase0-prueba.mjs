// Rediseño, fase 0 (docs/plan-rediseño-visual.md) en el EMULADOR, variante `prueba` (Supabase SIMULADO): sin hueco sobre la cabecera y edición entera en
// la revisión del cuestionario (el respaldo y el modo guiado tienen sus propios guiones). Cuenta NUEVA en cada
// ejecución (no se borra nada). Uso: node e2e/rediseno-fase0-prueba.mjs [carpeta-de-capturas]
import { Guion, afirmar, dormir } from './cdp.mjs'
import { S, cerrarPagina, cerrarSesionNativo, conectarPrueba, esperarNativo, iniciarSesionPorLaPantalla, prepararTransporteSimulado, uidDeSimulado, esperarCuentaAbierta } from './ayudas-prueba.mjs'

const SALIDA = process.argv[2] ?? null
const g = new Guion('Rediseño, fase 0: fallos corregidos (variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000
const ANA = { correo: `ana${n + 70}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n + 70) }
const p = () => S.p
const captura = async (nombre) => { if (!SALIDA) return; await dormir(500); await p().captura(`${SALIDA}/${nombre}.png`) }

try {
  await g.paso('arranque: cuenta nueva en la bienvenida del cuestionario', async () => {
    await prepararTransporteSimulado()
    await iniciarSesionPorLaPantalla(ANA.correo, ANA.clave)
    await esperarCuentaAbierta('la pantalla de datos', 30000)
    S.p = await conectarPrueba()
    await p().esperarTexto('Vamos a ajustar FinSana a tu manera', 20000)
  })

  await g.paso('sin hueco arriba: la interfaz no vuelve a sumar los márgenes que ya aplica la pantalla nativa', async () => {
    const m = await p().evaluar("({ clase: document.documentElement.classList.contains('app-nativa'), arriba: getComputedStyle(document.body).paddingTop, marco: document.querySelector('.marco').getBoundingClientRect().top })")
    afirmar(m.clase && m.arriba === '0px' && Math.abs(m.marco) < 1, JSON.stringify(m))
    await captura('f0-cabecera')
  })

  await g.paso('revisión del cuestionario: cada lápiz mide 48px y cabe en la pantalla', async () => {
    await p().e2e('click', 'Empezar')
    for (let i = 1; i <= 5; i++) { await p().esperarTexto(`Pregunta ${i} de 6`); await p().e2e('click', 'Siguiente') }
    await p().esperarTexto('Pregunta 6 de 6')
    await p().e2e('click', 'Revisar')
    await p().esperarTexto('Revisión de tu configuración')
    const b = await p().evaluar(`[...document.querySelectorAll('.revision li > button')].map((x) => { const c = x.getBoundingClientRect()
      return { nombre: x.getAttribute('aria-label'), ancho: Math.round(c.width), alto: Math.round(c.height), cabe: c.right <= document.documentElement.clientWidth + 0.5 } })`)
    afirmar(b.length >= 5 && b.every((x) => x.nombre.startsWith('Cambiar ') && x.ancho >= 48 && x.alto >= 48 && x.cabe), JSON.stringify(b))
    await captura('f0-revision')
    await p().e2e('click', 'Confirmar')
    await p().esperarTexto('Registrar movimiento', 20000)
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { await cerrarSesionNativo() } catch { /* sin sesión abierta */ }
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
