// B3 en el EMULADOR, app PERSONAL (build de depuración): sin la capacidad de personalización la interfaz se comporta como siempre: no ofrece el
// cuestionario, «Más» no trae «Personalizar mi app», la ruta #/personalizar lleva a Inicio y NUNCA se llama a la ruta de posponer. Solo OBSERVA:
// no cambia nada y NO hace `pm clear`. Uso: node e2e/cuestionario-personal.mjs
import { Guion, adb, afirmar, conectar, dormir, PAQUETE } from './cdp.mjs'

const g = new Guion('Sin capacidad: la interfaz se comporta como siempre (app personal, interfaz real, emulador)')
let p

try {
  await g.paso('la app personal arranca (sin borrar datos): Inicio, sin oferta del cuestionario, y registro de lo que la interfaz envía por el puente', async () => {
    adb('shell', 'am', 'force-stop', PAQUETE)
    adb('shell', 'am', 'start', '-n', `${PAQUETE}/${PAQUETE}.MainActivity`)
    await dormir(1500)
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    afirmar((await p.evaluar('location.hash')) !== '#/personalizar', 'no debe ofrecerse el cuestionario')
    afirmar((await p.evaluar('typeof window.finsanaCapacidades')) === 'undefined', 'sin capacidad')
    await p.evaluar(`(() => {
      window.__enviados = []
      const pu = window.finsanaNativo
      const orig = pu.postMessage.bind(pu)
      pu.postMessage = (m) => { try { const s = JSON.parse(m); window.__enviados.push(s.metodo + ' ' + s.url) } catch { /* ignorar */ } return orig(m) }
      return true
    })()`)
  })

  await g.paso('«Más» no ofrece «Personalizar mi app» y conserva todo lo de siempre', async () => {
    await p.e2e('click', 'Más')
    await p.esperarTexto('Herramientas que usas de vez en cuando')
    const t = await p.e2e('texto')
    afirmar(!t.includes('Personalizar mi app'), 'no debe aparecer «Personalizar mi app»')
    for (const x of ['Mi perfil', 'Cerrar mes y saldos', 'Respaldo']) afirmar(t.includes(x), 'falta «' + x + '» en Más')
  })

  await g.paso('#/personalizar no existe sin capacidad: lleva a Inicio y no muestra el cuestionario', async () => {
    await p.evaluar("location.hash = '#/personalizar'")
    await p.esperarTexto('Registrar movimiento')
    const t = await p.e2e('texto')
    afirmar(!t.includes('Vamos a ajustar FinSana') && !t.includes('Pregunta 1 de 6'), 'no debe verse el cuestionario')
    afirmar((await p.evaluar('location.hash')) === '#/', 'debía volver a #/: ' + (await p.evaluar('location.hash')))
  })

  await g.paso('Mi perfil (existente) sigue funcionando y la interfaz nunca llamó a la ruta de posponer ni a nada de personalización', async () => {
    await p.evaluar("location.hash = '#/mi-perfil'")
    await p.esperarTexto('Mi perfil')
    await dormir(800)
    const env = await p.evaluar('window.__enviados.slice()')
    console.log('      enviado por la interfaz: ' + JSON.stringify([...new Set(env)]))
    afirmar(!env.some((x) => x.includes('personalizacion')), 'la interfaz no debe llamar a rutas de personalización sin capacidad: ' + JSON.stringify(env))
    afirmar(!env.some((x) => x.startsWith('PUT')), 'esta navegación no debe escribir nada: ' + JSON.stringify(env))
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { p?.cerrar() } catch { /* ya cerrada */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
