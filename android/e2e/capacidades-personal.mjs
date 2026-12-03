// B2 en el EMULADOR, app PERSONAL (build de depuración): comprueba que NO existe la capacidad de personalización y que la ruta
// `PUT /personalizacion/pospuesto` no existe (404). Solo OBSERVA: no cambia nada y NO hace `pm clear` (no borra datos).
// Uso: node e2e/capacidades-personal.mjs
import { Guion, adb, afirmar, conectar, dormir, PAQUETE } from './cdp.mjs'

const g = new Guion('Sin capacidad de personalización y sin ruta «pospuesto» (app personal, interfaz real, emulador)')
let p
const URL = '/api/v1/personalizacion/pospuesto'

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
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify(url)}, cuerpo: ${JSON.stringify(cuerpo)} }))
  })`)

try {
  await g.paso('la app personal arranca (sin borrar datos) y la WebView carga la interfaz', async () => {
    adb('shell', 'am', 'force-stop', PAQUETE)
    adb('shell', 'am', 'start', '-n', `${PAQUETE}/${PAQUETE}.MainActivity`)
    await dormir(1500)
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    afirmar(await p.evaluar('typeof window.finsanaNativo === "object"'), 'el puente nativo debe existir en la app personal')
  })

  await g.paso('window.finsanaCapacidades NO existe', async () => {
    afirmar((await p.evaluar('typeof window.finsanaCapacidades')) === 'undefined', 'no debe existir window.finsanaCapacidades')
    afirmar(!(await p.evaluar("'finsanaCapacidades' in window")), 'la propiedad no debe estar en window')
  })

  await g.paso('el formulario de movimiento NO sugiere categoría (alcance D es solo de `prueba`); no se guarda nada', async () => {
    await p.e2e('click', 'Registrar movimiento')
    await p.esperarCampo('Concepto')
    await p.e2e('llenar', 'Concepto', 'Gasolina')
    await dormir(500)
    afirmar(!(await p.evaluar("!!document.querySelector('.sugerencia-categoria')")), 'la app personal no debe mostrar la sugerencia')
    afirmar(!(await p.e2e('texto')).includes('Sugerido:'), 'no debe aparecer el texto de la sugerencia')
    await p.e2e('click', 'Cancelar')
  })

  await g.paso('PUT /personalizacion/pospuesto responde 404 (con y sin cuerpo, con parámetro); los demás métodos también', async () => {
    for (const [m, url, cuerpo, etiqueta] of [
      ['PUT', URL, null, 'PUT sin cuerpo'], ['PUT', URL, '{}', 'PUT con cuerpo'], ['PUT', URL + '?uid=x', null, 'PUT con parámetro'],
      ['GET', URL, null, 'GET'], ['POST', URL, null, 'POST'], ['DELETE', URL, null, 'DELETE'],
    ]) {
      const r = await pedir(m, url, cuerpo)
      afirmar(r.estado === 404, `${etiqueta}: se esperaba 404 y fue ${r.estado}`)
      afirmar(JSON.parse(r.cuerpo).codigo === 'RUTA_NO_ENCONTRADA', `${etiqueta}: código inesperado ${r.cuerpo}`)
    }
  })

  await g.paso('el perfil no cambió por esos intentos (GET /perfil sigue respondiendo con su contrato)', async () => {
    const r = await pedir('GET', '/api/v1/perfil')
    afirmar(r.estado === 200 && typeof JSON.parse(r.cuerpo).configurado === 'boolean', `GET /perfil inesperado: ${r.estado} ${r.cuerpo}`)
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  try { p?.cerrar() } catch { /* ya cerrada */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
