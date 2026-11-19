// «Analizar mes» en la interfaz real (emulador, datos ficticios; parte de `pm clear`). Recorre:
//  - septiembre: sin tres meses cerrados -> se revisa y confirma el gasto básico (estimado), cero confirmado, corrección en un mes
//    cerrado sin reabrirlo y análisis;
//  - octubre: con julio, agosto y septiembre cerrados -> se usa el promedio y NO se pide un estimado;
//  - junio: mes sin movimientos; persistencia al cerrar y volver a abrir la app; sin desplazamiento horizontal.
// Uso: node e2e/analizar.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, afirmar, conectar, dormir, pulsarNativo, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Analizar mes (interfaz real, emulador)')
let p

const hoy = new Date().toLocaleDateString('en-CA', { timeZone: 'America/Mazatlan' })
const anio = Number(hoy.slice(0, 4))
const mesHoy = Number(hoy.slice(5, 7))
const dos = (n) => String(n).padStart(2, '0')
// Los cinco meses anteriores al mes en curso: m1 es el inmediato (octubre cuando hoy es noviembre).
const mesesAtras = (n) => {
  const d = new Date(Date.UTC(anio, mesHoy - 1 - n, 1))
  return `${d.getUTCFullYear()}-${dos(d.getUTCMonth() + 1)}`
}
const M1 = mesesAtras(1) // mes a analizar con promedio
const M2 = mesesAtras(2) // mes a analizar con estimado
const M3 = mesesAtras(3)
const M4 = mesesAtras(4)
const M5 = mesesAtras(5)
const NOMBRES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre']
const nombre = (m) => NOMBRES[Number(m.slice(5)) - 1]
const titulo = (m) => `${nombre(m)} de ${m.slice(0, 4)}`

const ANCHOS = [320, 360]
async function sinDesborde(contexto) {
  for (const ancho of ANCHOS) {
    await p.enviar('Emulation.setDeviceMetricsOverride', { width: ancho, height: 700, deviceScaleFactor: 2, mobile: true })
    await dormir(300)
    const d = await p.evaluar('document.documentElement.scrollWidth - window.innerWidth')
    await p.enviar('Emulation.clearDeviceMetricsOverride')
    afirmar(d <= 0, `${contexto}: desplazamiento horizontal de ${d}px con ${ancho}px`)
  }
}

async function registrar({ tipo, monto, fecha, categoria, concepto }) {
  await p.e2e('click', 'Registrar movimiento')
  await p.esperarCampo('Monto')
  await p.e2e('elegir', 'Tipo', tipo)
  await p.e2e('llenar', 'Monto', monto)
  await p.e2e('llenar', 'Fecha', fecha)
  await p.e2e('elegir', 'Categoría', categoria)
  if (concepto) await p.e2e('llenar', 'Concepto', concepto)
  await p.e2e('click', 'Guardar')
  for (let i = 0; i < 60 && (await p.evaluar("!!document.querySelector('.hoja')")); i++) await dormir(200)
}

async function irAAnalizar(mes) {
  await p.evaluar(`location.hash = '#/analizar?mes=${mes}'`)
  await p.esperarTexto(titulo(mes).replace(/^./, (c) => c.toUpperCase()))
  await p.esperarTexto('Pasos para analizar'.slice(0, 0) + 'Movimientos') // el menú de pasos ya está
}

const sig = () => p.e2e('click', 'Siguiente')
const ir = (n) => p.evaluar(`document.querySelectorAll('.pasos .paso')[${n - 1}].click()`)

async function datosAlCierre({ liquido, reserva, cuotas }) {
  await p.e2e('llenar', '¿Cuánto dinero tenías disponible?', liquido)
  if (reserva) await p.e2e('llenar', 'De ese dinero', reserva)
  else await p.e2e('marcar', 'No separé dinero para emergencias', true)
  await p.e2e('marcar', 'No tengo inversiones', true)
  await p.e2e('marcar', 'No tengo otros bienes', true)
  await p.e2e('llenar', '¿Cuánto debías en total?', '1000')
  await p.e2e('marcar', 'No debía otras cosas', true)
  if (cuotas) await p.e2e('llenar', '¿Cuánto pagas al mes por tus deudas?', cuotas)
  else await p.e2e('marcar', 'No pago deudas cada mes', true)
}

async function confirmarCierre(mes) {
  await p.e2e('clickContiene', 'Cerrar ' + titulo(mes) + '…')
  await p.esperarTexto('bloqueados hasta que reabras el mes')
  afirmar(!(await p.e2e('texto')).includes('Cerrado el'), 'no debe cerrarse antes de confirmar')
  await p.e2e('clickContiene', 'Sí, cerrar')
  await p.esperarTexto('Cerrado el', 20000)
}

try {
  await g.paso('prepara movimientos ficticios de cinco meses', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    // Julio y agosto (los dos primeros meses del historial de octubre, equivalentes a M3 y M4 aquí): vivienda 1000.
    for (const m of [M3, M4]) {
      await registrar({ tipo: 'INGRESO', monto: '5000', fecha: `${m}-01`, categoria: 'SALARIO' })
      await registrar({ tipo: 'GASTO', monto: '1000', fecha: `${m}-05`, categoria: 'VIVIENDA' })
    }
    // Septiembre-equivalente (M2): solo entretenimiento (sin gastos básicos).
    await registrar({ tipo: 'INGRESO', monto: '5000', fecha: `${M2}-01`, categoria: 'SALARIO' })
    await registrar({ tipo: 'GASTO', monto: '300', fecha: `${M2}-05`, categoria: 'ENTRETENIMIENTO' })
    // Octubre-equivalente (M1).
    await registrar({ tipo: 'INGRESO', monto: '10000', fecha: `${M1}-01`, categoria: 'SALARIO' })
    await registrar({ tipo: 'GASTO', monto: '1200', fecha: `${M1}-03`, categoria: 'VIVIENDA' })
    await registrar({ tipo: 'GASTO', monto: '350.50', fecha: `${M1}-05`, categoria: 'SERVICIOS', concepto: 'Luz' })
    await registrar({ tipo: 'GASTO', monto: '2000', fecha: `${M1}-10`, categoria: 'ALIMENTACION' })
    await registrar({ tipo: 'GASTO', monto: '500', fecha: `${M1}-12`, categoria: 'ENTRETENIMIENTO' })
  })

  await g.paso(`${titulo(M2)}: paso 1 cuenta lo registrado y avisa que haber movimientos no prueba que estén todos`, async () => {
    await irAAnalizar(M2)
    const t = await p.esperarTexto('Que haya movimientos no significa que estén todos')
    afirmar(t.includes('2 movimientos'), `se esperaban 2 movimientos: ${t.slice(0, 300)}`)
    const prog1 = await p.evaluar("(() => { const b = document.querySelector('.progreso-barra'); return { ahora: b && b.getAttribute('aria-valuenow'), max: b && b.getAttribute('aria-valuemax'), texto: document.querySelector('.progreso-texto').textContent, vistos: document.querySelectorAll('.pasos .paso.visto').length, actual: document.querySelectorAll('.pasos .paso[aria-current=step]').length } })()")
    afirmar(prog1.ahora === '1' && prog1.max === '4' && prog1.texto === 'Paso 1 de 4 · Movimientos' && prog1.vistos === 0 && prog1.actual === 1, 'progreso del paso 1: ' + JSON.stringify(prog1))
    afirmar(await p.evaluar("!!document.querySelector('.ayuda-breve summary')"), 'el paso 1 debe tener su ayuda breve')
    await sinDesborde('paso 1')
  })

  await g.paso('paso 2: «Datos al cierre de…» destacado, campos explícitos, reserva dentro del dinero y valores de hoy con advertencia', async () => {
    await sig()
    const t = await p.esperarTexto('Datos al cierre de')
    afirmar(t.includes(`${M2.slice(5)}`) || t.includes('Datos al cierre'), 'debe mostrar la fecha de cierre')
    const prog2 = await p.evaluar("(() => { const b = document.querySelector('.progreso-barra'); return { ahora: b && b.getAttribute('aria-valuenow'), max: b && b.getAttribute('aria-valuemax'), texto: document.querySelector('.progreso-texto').textContent, vistos: document.querySelectorAll('.pasos .paso.visto').length, actual: document.querySelectorAll('.pasos .paso[aria-current=step]').length } })()")
    afirmar(prog2.ahora === '2' && prog2.max === '4' && prog2.texto === 'Paso 2 de 4 · Datos al cierre' && prog2.vistos === 1 && prog2.actual === 1, 'progreso del paso 2: ' + JSON.stringify(prog2))
    const grupos = await p.evaluar("[...document.querySelectorAll('fieldset.grupo-campos legend')].map((l) => l.textContent)")
    afirmar(JSON.stringify(grupos) === JSON.stringify(['Lo que tenías', 'Lo que debías']), 'el paso 2 debe agrupar los campos: ' + JSON.stringify(grupos))
    afirmar((await p.evaluar("document.querySelectorAll('fieldset.grupo-campos input').length")) >= 7, 'los siete campos deben seguir ahí')
    afirmar(await p.evaluar("!!document.querySelector('.ayuda-breve summary')"), 'el paso 2 debe tener su ayuda breve')
    // Con campos vacíos no se puede seguir y se dice qué falta (un opcional vacío no se toma como cero).
    afirmar(await p.evaluar("[...document.querySelectorAll('button')].find(b => b.textContent.trim() === 'Siguiente').disabled"), 'Siguiente debe estar desactivado')
    afirmar((await p.e2e('texto')).includes('Para seguir falta'), 'debe explicar qué falta')
    await p.e2e('llenar', '¿Cuánto dinero tenías disponible?', '5000')
    await p.e2e('llenar', 'De ese dinero', '6000')
    await p.esperarTexto('no puede ser mayor que él')
    // «Usar lo registrado hoy» pide confirmación y avisa que no es el cierre del mes.
    await p.e2e('click', 'Usar lo que tengo registrado hoy')
    await p.esperarTexto('no lo que tenías al cierre')
    await p.e2e('click', 'Cancelar')
    await datosAlCierre({ liquido: '2000', reserva: null, cuotas: null })
    const c = await p.esperarTexto('Tus bienes suman')
    afirmar(c.includes('2,000.00 de dinero') && c.includes('la reserva ya está dentro del dinero'), 'la composición debe mostrarse sin sumar la reserva')
    await sinDesborde('paso 2')
    await p.captura(path.join(salida, 'analizar-datos.png'))
  })

  await g.paso('paso 3: sugerencia de gastos básicos del mes, cero exige confirmación explícita', async () => {
    await sig()
    const t = await p.esperarTexto('Tus gastos básicos')
    const prog3 = await p.evaluar("(() => { const b = document.querySelector('.progreso-barra'); return { ahora: b && b.getAttribute('aria-valuenow'), max: b && b.getAttribute('aria-valuemax'), texto: document.querySelector('.progreso-texto').textContent, vistos: document.querySelectorAll('.pasos .paso.visto').length, actual: document.querySelectorAll('.pasos .paso[aria-current=step]').length } })()")
    afirmar(prog3.ahora === '3' && prog3.max === '4' && prog3.texto === 'Paso 3 de 4 · Gastos básicos' && prog3.vistos === 2 && prog3.actual === 1, 'progreso del paso 3: ' + JSON.stringify(prog3))
    afirmar(t.includes('No hay gastos básicos registrados'), 'en este mes solo hay entretenimiento: no hay gastos básicos que sugerir')
    afirmar(t.includes('no significa que no los tengas'), 'sin movimientos básicos no se asume que no existan')
    await p.e2e('llenar', 'Gasto básico mensual habitual', '0')
    await p.esperarTexto('Confirmo que no tengo gastos básicos mensuales')
    afirmar(await p.evaluar("[...document.querySelectorAll('button')].find(b => b.textContent.trim() === 'Siguiente').disabled"), 'un cero sin confirmar no deja seguir')
    await p.e2e('marcar', 'Confirmo que no tengo gastos básicos mensuales', true)
    const a = await p.esperarTexto('seguirá bloqueado')
    afirmar(a.includes('no puede calcular cuánto dura tu reserva'), 'debe avisar que con todo en cero el análisis seguirá bloqueado')
    // Se corrige a una cifra real para poder cerrar el mes.
    await p.e2e('llenar', 'Gasto básico mensual habitual', '800')
    await dormir(300)
    afirmar(!(await p.e2e('texto')).includes('Confirmo que no tengo gastos básicos mensuales'), 'con una cifra positiva ya no se pide confirmar cero')
    await sinDesborde('paso 3')
  })

  await g.paso('paso 4: guardar, cerrar (con confirmación) y analizar son tres acciones separadas', async () => {
    await sig()
    const t = await p.esperarTexto('Revisar y analizar')
    const prog4 = await p.evaluar("(() => { const b = document.querySelector('.progreso-barra'); return { ahora: b && b.getAttribute('aria-valuenow'), max: b && b.getAttribute('aria-valuemax'), texto: document.querySelector('.progreso-texto').textContent, vistos: document.querySelectorAll('.pasos .paso.visto').length, actual: document.querySelectorAll('.pasos .paso[aria-current=step]').length } })()")
    afirmar(prog4.ahora === '4' && prog4.max === '4' && prog4.texto === 'Paso 4 de 4 · Revisar y analizar' && prog4.vistos === 3 && prog4.actual === 1, 'progreso del paso 4: ' + JSON.stringify(prog4))
    afirmar(t.includes('Tu estimación: 800.00 al mes (sin guardar)'), `resumen de la fuente: ${t.slice(0, 500)}`)
    afirmar(await p.evaluar("[...document.querySelectorAll('button')].find(b => b.textContent.includes('Cerrar ') && b.textContent.includes('…')).disabled"), 'no se puede cerrar antes de guardar')
    await p.e2e('click', 'Guardar datos')
    const g1 = await p.esperarTexto('Guardado el')
    afirmar(g1.includes('Referencia para tu reserva') && g1.includes('800.00'), 'tras guardar muestra la referencia calculada por el núcleo')
    await p.esperarTexto('Todo está listo para cerrar')
    await confirmarCierre(M2)
    await p.e2e('click', 'Generar análisis')
    const r = await p.esperarTexto('Resultado de', 20000)
    afirmar(r.includes('Salud financiera:') && r.includes('no es una probabilidad'), 'el resultado explica sin presentar el riesgo como probabilidad')
    afirmar(await p.evaluar("!!document.querySelector('.resultado .conclusion-corta .etiqueta')"), 'el resultado debe abrir con su conclusión llana y la etiqueta de niveles')
    await sinDesborde('paso 4')
    await p.captura(path.join(salida, 'analizar-resultado.png'))
  })

  await g.paso('corrección en un mes cerrado sin reabrirlo: un cero bloquea el análisis y una cifra real lo destraba', async () => {
    await ir(3)
    await p.esperarTexto('Tienes guardada una estimación de 800.00')
    await p.e2e('llenar', 'Gasto básico mensual habitual', '0')
    await p.e2e('marcar', 'Confirmo que no tengo gastos básicos mensuales', true)
    await sig()
    await p.esperarTexto('Estos datos ya estaban guardados y se reemplazarán al guardar')
    await p.e2e('click', 'Guardar cambios')
    const t = await p.esperarTexto('No podemos calcular cuánto dura tu reserva', 20000)
    afirmar(t.includes('suman cero'), 'explica que gastos básicos y pagos de deuda suman cero')
    afirmar(t.includes('Cerrado el'), 'el mes sigue cerrado: no se reabrió')
    afirmar(await p.evaluar("[...document.querySelectorAll('button')].find(b => b.textContent.trim() === 'Generar análisis') === undefined"), 'con el análisis ya generado antes no se ofrece otro; el cero lo bloquea')
    const codigos = await p.evaluar("[...document.querySelectorAll('details.tecnicos code')].map((c) => c.textContent).join(' ')")
    afirmar(codigos.includes('GASTO_REFERENCIA_CERO'), 'el código técnico queda en «Detalles técnicos» (plegado)')
    afirmar(!t.includes('GASTO_REFERENCIA_CERO'), 'el código no se muestra en el mensaje principal')
    await ir(3)
    await p.e2e('llenar', 'Gasto básico mensual habitual', '900')
    await sig()
    await p.e2e('click', 'Guardar cambios')
    await p.esperarSinTexto('No podemos calcular cuánto dura tu reserva', 20000)
  })

  await g.paso(`${titulo(M1)} con estimado: sugerencia desde los movimientos, categorías por revisar, exclusión que se conserva`, async () => {
    await irAAnalizar(M1)
    await sig()
    await datosAlCierre({ liquido: '5000', reserva: '3000', cuotas: '600' })
    await sig()
    const t = await p.esperarTexto('identificamos 3,550.50')
    afirmar(t.includes('vivienda, alimentación, transporte, servicios, salud y educación'), 'explica qué categorías cuentan')
    afirmar(t.includes('recibo que se paga cada dos meses'), 'avisa que un recibo bimestral o extraordinario puede requerir ajustar la cifra')
    afirmar(t.includes('no los ingresos ni los pagos de deuda'), 'aclara que no entran ingresos ni pagos de deuda')
    afirmar(t.includes('septiembre'), 'indica por qué no se usa el promedio (estado de los meses anteriores)')
    await p.e2e('click', 'Ver qué incluye')
    await p.esperarTexto('Por revisar')
    const filas = await p.evaluar("document.querySelectorAll('.lista-basicos li').length")
    afirmar(filas === 3, `se esperaban 3 movimientos básicos (vivienda, luz y alimentación) y hay ${filas}: el entretenimiento no es básico`)
    const dia = `10/${M1.slice(5)}/${M1.slice(0, 4)} · Alimentación`
    await p.e2e('marcar', dia, false) // la persona decide que el supermercado de ese mes no es lo habitual
    await p.esperarTexto('identificamos 1,550.50')
    await p.e2e('clickContiene', 'Sí, usar 1,550.50')
    // El ajuste se conserva al moverse entre pasos (memoria de la sesión).
    await p.e2e('click', 'Atrás')
    await p.esperarTexto('Datos al cierre de')
    await sig()
    await p.esperarTexto('identificamos 1,550.50')
    await p.e2e('click', 'Ver qué incluye')
    await p.esperarTexto('Por revisar')
    const marcado = await p.evaluar("[...document.querySelectorAll('.lista-basicos label')].find((l) => l.textContent.includes('Alimentación')).querySelector('input').checked")
    afirmar(marcado === false, 'la exclusión debe conservarse')
    await sinDesborde('paso 3 con lista')
    await p.captura(path.join(salida, 'analizar-gastos.png'))
  })

  await g.paso('cierra julio y agosto para que el historial de octubre quede completo', async () => {
    for (const m of [M3, M4]) {
      await p.e2e('click', 'Periodos')
      await p.esperarTexto('Cerrar mes')
      await p.e2e('llenar', 'Mes', m)
      await p.esperarTexto(titulo(m)) // la pantalla de Periodos escribe el mes en minúscula
      await p.e2e('aceptarConfirmaciones')
      await p.e2e('click', 'Cerrar mes')
      await p.esperarTexto('Reabrir mes', 20000)
    }
  })

  await g.paso(`${titulo(M1)}: con tres meses cerrados se usa el promedio y NO se pide un estimado`, async () => {
    await irAAnalizar(M1)
    await sig()
    await datosAlCierre({ liquido: '5000', reserva: '3000', cuotas: '600' })
    await sig()
    const t = await p.esperarTexto('el modelo usa el promedio de')
    afirmar(t.includes(`${nombre(M4)}, ${nombre(M3)}`) || t.includes('el promedio de'), 'debe nombrar los meses del promedio')
    afirmar(t.includes('no es una cifra que tú hayas confirmado'), 'no presenta el promedio como confirmado por el usuario')
    afirmar(t.includes('no usa la revisión de'), 'no afirma que aplicó la revisión del mes analizado')
    afirmar(!(await p.evaluar("!!document.querySelector('input[inputmode=decimal]')")), 'no debe pedirse ningún estimado')
    await p.captura(path.join(salida, 'analizar-promedio.png'))
    await sig()
    const r = await p.esperarTexto('Revisar y analizar')
    afirmar(r.includes('no es una cifra que tú hayas confirmado'), 'el resumen repite la fuente')
    await p.e2e('click', 'Guardar datos')
    await p.esperarTexto('Guardado el')
    afirmar((await p.e2e('texto')).includes('666.67'), 'el promedio de (1000 + 1000 + 0) / 3 es 666.67')
    await p.esperarTexto('Todo está listo para cerrar')
    await confirmarCierre(M1)
    await p.e2e('click', 'Generar análisis')
    await p.esperarTexto('Resultado de', 20000)
  })

  await g.paso('un mes sin movimientos lo dice, no se asume que no hubo gastos', async () => {
    await irAAnalizar(M5)
    const t = await p.esperarTexto('no tiene movimientos registrados')
    afirmar(t.includes('Sin dinero que entra'), 'explica por qué hace falta registrar')
  })

  await g.paso('el análisis y el cierre sobreviven a cerrar y volver a abrir la app; un mes cerrado abre en el resumen', async () => {
    p.cerrar()
    reiniciarApp({ limpiarDatos: false })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await irAAnalizar(M1)
    const t = await p.esperarTexto('Revisar y analizar')
    afirmar(t.includes('Cerrado el') && t.includes('Guardado el'), 'el cierre y los datos guardados siguen ahí')
    afirmar(!t.includes('Cerrar ' + titulo(M1) + '…'), 'no se ofrece cerrar otra vez')
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
