// Mi perfil en la interfaz real (emulador, datos ficticios; parte de `pm clear`): sin perfil la app funciona como siempre, módulos con
// reglas (Gastos fijo, Análisis requiere Deudas y Reserva), avisos de datos con el módulo apagado, acceso «No disponible» a
// «Análisis de mi situación» con la acción para activar lo que falta, persistencia tras reiniciar y aviso de respaldo.
// Uso: node e2e/perfil.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Mi perfil (interfaz real, emulador)')
let p

const modulo = (m) => `document.querySelector('li[data-modulo="${m}"]')`
const marcado = (m) => p.evaluar(`${modulo(m)}.querySelector('input').checked`)
const deshabilitado = (m) => p.evaluar(`${modulo(m)}.querySelector('input').disabled`)
const estadoDe = (m) => p.evaluar(`${modulo(m)}.dataset.estado`)

async function irAMiPerfil() {
  await p.e2e('click', 'Más')
  await p.esperarTexto('Mi perfil')
  await p.e2e('clickContiene', 'Mi perfil')
  await p.esperarCampo('Enfoque')
}

try {
  await g.paso('sin perfil: «Más» ofrece «Mi perfil» y el análisis está disponible como siempre', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await p.e2e('click', 'Más')
    // «Mi perfil» ya está en la barra superior de todas las pantallas: se espera un texto propio de «Más».
    const t = await p.esperarTexto('Herramientas que usas de vez en cuando')
    afirmar(t.includes('Análisis de mi situación') && !t.includes('No disponible'), 'sin perfil el análisis debe estar disponible')
    afirmar(!(await p.evaluar("!!document.querySelector('[data-no-disponible]')")), 'no debe haber un acceso «no disponible»')
  })

  await g.paso('crea una deuda ficticia en «Mis cuentas»', async () => {
    await p.e2e('click', 'Mis cuentas')
    await p.esperarTexto('Aquí registras tus saldos') // sin esperar, «Deudas» a veces aún no existe
    await p.e2e('click', 'Deudas')
    await p.e2e('click', 'Nueva deuda')
    await p.esperarCampo('Nombre') // el botón ya dice «Nueva deuda»: se espera el formulario
    await p.e2e('llenar', 'Nombre', 'Tarjeta Azul')
    await p.e2e('elegir', 'Tipo', 'TARJETA_CREDITO')
    await p.e2e('llenar', 'Saldo actual', '9000')
    await p.e2e('llenar', 'Cuota mensual prevista', '450.25')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Tarjeta Azul')
  })

  await g.paso('sin perfil guardado: lo dice, Gastos no se puede apagar y nada se guarda al abrir', async () => {
    await irAMiPerfil()
    const t = await p.esperarTexto('Todavía no has guardado un perfil')
    afirmar(t.includes('No cambia ninguna fórmula'), 'debe explicar que no cambia resultados')
    afirmar(await deshabilitado('moduloGastos'), 'Gastos y movimientos debe estar bloqueado')
    afirmar(await marcado('moduloGastos'), 'Gastos y movimientos debe estar activo')
    afirmar((await estadoDe('moduloDeudas')) === 'ACTIVO', 'con una deuda registrada, Deudas es «activo con datos»')
    afirmar((await estadoDe('moduloReserva')) === 'ACTIVO_SIN_DATOS', 'Reserva está activa pero sin datos: no es lo mismo que desactivada')
    await p.captura(path.join(salida, 'perfil-inicial.png'))
  })

  await g.paso('apagar Deudas apaga el análisis (lo avisa) y no esconde que hay una deuda guardada', async () => {
    await p.e2e('marcar', 'Deudas', false)
    const t = await p.esperarTexto('también se desactivará')
    afirmar(!(await marcado('moduloAnalisis')), 'el análisis debe quedar apagado')
    afirmar((await estadoDe('moduloDeudas')) === 'DESACTIVADO_CON_DATOS', 'Deudas apagada con datos debe distinguirse')
    afirmar(t.includes('Tienes deudas registradas. Siguen guardadas'), 'debe avisar que la deuda sigue existiendo')
    await p.e2e('marcar', 'Reserva para emergencias', false)
    await dormir(300)
    afirmar((await estadoDe('moduloReserva')) === 'DESACTIVADO', 'Reserva apagada sin datos es solo «desactivada»')
    afirmar(!(await p.evaluar(`!!${modulo('moduloReserva')}.querySelector('.caja.alerta')`)), 'sin datos no hay aviso de datos ocultos')
    await p.e2e('click', 'Guardar perfil')
    await p.esperarTexto('Perfil guardado.')
    await p.captura(path.join(salida, 'perfil-guardado.png'))
  })

  await g.paso('«Más»: el análisis NO desaparece; sale «No disponible» con la explicación y la acción', async () => {
    await p.e2e('click', 'Volver')
    const t = await p.esperarTexto('No disponible')
    afirmar(t.includes('Análisis de mi situación'), 'el acceso debe seguir ahí')
    afirmar(t.includes('Necesita que Deudas y Reserva para emergencias estén activas'), 'falta la explicación')
    afirmar(await p.e2e('existe', 'Activar lo que falta'), 'falta la acción para activar lo que falta')
    await p.captura(path.join(salida, 'mas-no-disponible.png'))
  })

  await g.paso('«Activar lo que falta» abre Mi perfil con el análisis activado y avisa que también activa Deudas y Reserva', async () => {
    await p.e2e('click', 'Activar lo que falta')
    await p.esperarCampo('Enfoque')
    const t = await p.esperarTexto('también se activarán')
    afirmar(t.includes('Análisis de mi situación necesita Deudas y Reserva para emergencias'), 'aviso incompleto')
    afirmar((await marcado('moduloAnalisis')) && (await marcado('moduloDeudas')) && (await marcado('moduloReserva')), 'los tres deben quedar activos en el borrador')
    await p.e2e('click', 'Guardar perfil')
    await p.esperarTexto('Perfil guardado.')
    await p.e2e('click', 'Volver')
    const m = await p.esperarTexto('Análisis de mi situación')
    afirmar(!m.includes('No disponible'), 'con todo activo el análisis vuelve a estar disponible')
  })

  await g.paso('el perfil elegido (vista sencilla, enfoque) sobrevive a cerrar y abrir la app', async () => {
    await irAMiPerfil()
    await p.e2e('elegir', 'Enfoque', 'AHORRO')
    await p.e2e('marcar', 'Sencilla', true)
    await p.e2e('marcar', 'Inversiones', true)
    await p.e2e('click', 'Guardar perfil')
    await p.esperarTexto('Perfil guardado.')
    p.cerrar()
    reiniciarApp({ limpiarDatos: false })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await irAMiPerfil()
    afirmar((await p.e2e('valor', 'Enfoque')) === 'AHORRO', 'el enfoque no se conservó')
    afirmar(await p.evaluar("document.querySelector('input[name=vista]:checked')?.parentElement.textContent.startsWith('Sencilla')"), 'la vista no se conservó')
    afirmar(await marcado('moduloInversiones'), 'Inversiones no se conservó')
    const t = await p.e2e('texto')
    afirmar(!t.includes('Todavía no has guardado un perfil'), 'ya hay un perfil guardado')
  })

  await g.paso('el respaldo avisa que contiene información financiera y preferencias y que no está cifrado', async () => {
    await p.e2e('click', 'Volver')
    await p.esperarTexto('Mi perfil')
    await p.e2e('clickContiene', 'Respaldo')
    const t = await p.esperarTexto('NO está cifrado')
    afirmar(t.includes('información financiera y tus preferencias'), 'el aviso debe mencionar la información financiera y las preferencias')
    await p.captura(path.join(salida, 'respaldo-aviso.png'))
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
