// Movimientos, saldos, cierre y reapertura de un periodo en la interfaz real, sobre la app instalada en el emulador
// (datos ficticios; parte de `pm clear`). Las fechas salen del reloj del dispositivo: el mes de trabajo es el mes anterior.
// Uso: node e2e/movimientos.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, adb, afirmar, conectar, dormir, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Movimientos y periodos (interfaz real, emulador)')
let p

// Reloj del dispositivo (la app usa su fecha de negocio): el mes anterior ya terminó y se puede cerrar.
const [anio, mesHoy, diaHoy] = adb('shell', 'date', '+%Y-%m-%d').split('-').map(Number)
const anterior = mesHoy === 1 ? { a: anio - 1, m: 12 } : { a: anio, m: mesHoy - 1 }
const dos = (n) => String(n).padStart(2, '0')
const MES = `${anterior.a}-${dos(anterior.m)}`
const fecha = (dia) => `${MES}-${dos(dia)}`
const ULTIMO_DIA = fecha(new Date(Date.UTC(anterior.a, anterior.m, 0)).getUTCDate())
console.log(`Fecha del dispositivo: ${anio}-${dos(mesHoy)}-${dos(diaHoy)}; mes de trabajo: ${MES}; último día: ${ULTIMO_DIA}`)

async function irA(enlace) {
  await p.e2e('click', enlace)
}

async function abrirMes(pestana) {
  await irA(pestana)
  await p.esperarTexto(pestana === 'Movimientos' ? 'Nuevo movimiento' : 'Periodos')
  await p.e2e('llenar', 'Mes', MES)
}

async function nuevoMovimiento({ tipo, monto, dia, categoria, deuda, concepto }) {
  await p.e2e('click', 'Nuevo movimiento')
  await p.esperarTexto('Nuevo movimiento')
  await p.e2e('elegir', 'Tipo', tipo)
  await p.e2e('llenar', 'Monto', monto)
  await p.e2e('llenar', 'Fecha', fecha(dia))
  if (deuda) await p.e2e('elegir', 'Deuda', String(deuda))
  else await p.e2e('elegir', 'Categoría', categoria)
  if (concepto) await p.e2e('llenar', 'Concepto', concepto)
  await p.e2e('click', 'Guardar')
}

try {
  await g.paso('arranca con datos vacíos y registra una deuda para poder pagarla', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await irA('Patrimonio')
    await p.esperarTexto('Aquí registras tus saldos')
    await irA('Deudas')
    await p.e2e('click', 'Nueva deuda')
    await p.esperarTexto('Nueva deuda')
    await p.e2e('llenar', 'Nombre', 'Tarjeta E2E')
    await p.e2e('elegir', 'Tipo', 'TARJETA_CREDITO')
    await p.e2e('llenar', 'Saldo actual', '4000')
    await p.e2e('llenar', 'Cuota mensual prevista', '300')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Tarjeta E2E')
  })

  await g.paso('registra un ingreso, dos gastos y un pago de deuda del mes anterior', async () => {
    await abrirMes('Movimientos')
    await nuevoMovimiento({ tipo: 'INGRESO', monto: '15000.10', dia: 1, categoria: 'SALARIO' })
    await p.esperarTexto('15,000.10')
    await nuevoMovimiento({ tipo: 'GASTO', monto: '3000', dia: 3, categoria: 'VIVIENDA', concepto: 'Renta' })
    await p.esperarTexto('Renta')
    await nuevoMovimiento({ tipo: 'GASTO', monto: '1200.55', dia: 10, categoria: 'ALIMENTACION', concepto: 'Súper' })
    await p.esperarTexto('Súper')
    // La deuda es la primera creada: su id es 1.
    await nuevoMovimiento({ tipo: 'PAGO_DEUDA', monto: '300', dia: 15, deuda: 1 })
    for (let i = 0; i < 60 && (await p.e2e('filas')).length < 4; i++) await dormir(250) // el formulario se cierra y la fila aparece
    const filas = await p.e2e('filas')
    afirmar(filas.length === 4, `se esperaban 4 movimientos y hay ${filas.length}: ${JSON.stringify(filas)}`)
  })

  await g.paso('el listado va de la fecha más reciente a la más antigua', async () => {
    const filas = await p.e2e('filas')
    afirmar(filas[0].includes('300.00') && filas[3].includes('15,000.10'), `orden inesperado: ${JSON.stringify(filas)}`)
    const t = await p.e2e('texto')
    afirmar(t.includes('15,000.10') && t.includes('1,200.55'), 'faltan los importes')
  })

  await g.paso('edita el gasto «Súper» y el nuevo importe queda en la lista', async () => {
    const filas = await p.e2e('filas')
    const idx = filas.findIndex((f) => f.includes('Súper'))
    afirmar(idx >= 0, 'no se encontró «Súper»')
    await p.e2e('click', 'Editar', idx)
    await p.esperarTexto('Editar movimiento')
    await p.e2e('llenar', 'Monto', '1300.55')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('1,300.55')
    afirmar(!(await p.e2e('texto')).includes('1,200.55'), 'el importe anterior no debería seguir')
  })

  await g.paso('elimina el gasto «Renta» con confirmación', async () => {
    const filas = await p.e2e('filas')
    const idx = filas.findIndex((f) => f.includes('Renta'))
    await p.e2e('aceptarConfirmaciones')
    await p.e2e('click', 'Eliminar', idx)
    await p.esperarSinTexto('Renta')
    afirmar((await p.e2e('filas')).length === 3, 'debían quedar 3 movimientos')
  })

  await g.paso('Periodos: el mes está abierto y declara los saldos del último día', async () => {
    await abrirMes('Periodos')
    const t = await p.esperarTexto('Declarar saldos del periodo')
    afirmar(t.includes('Abierto'), 'el mes debía estar abierto')
    await p.e2e('llenar', 'Fecha de los saldos', ULTIMO_DIA)
    await p.e2e('llenar', 'Activos totales', '10000')
    await p.e2e('llenar', 'Activos líquidos', '5000')
    await p.e2e('llenar', 'Inversiones', '2000')
    await p.e2e('llenar', 'Reserva de emergencia', '3000')
    await p.e2e('llenar', 'Saldo de deudas', '1000')
    await p.e2e('llenar', 'Otros pasivos', '0')
    await p.e2e('llenar', 'Cuotas mensuales previstas', '100')
    await p.e2e('click', 'Guardar saldos')
    await p.esperarTexto('Saldos guardados')
    const t2 = await p.esperarTexto('Saldos declarados')
    afirmar(t2.includes('9,000.00'), 'el patrimonio declarado (10,000 − 1,000) no aparece')
  })

  await g.paso('un saldo con reserva mayor a los líquidos se rechaza con un mensaje de la app', async () => {
    await p.e2e('llenar', 'Reserva de emergencia', '6000')
    await p.e2e('click', 'Guardar saldos')
    // Mensaje de la regla de negocio del núcleo (422 SALDOS_INVALIDOS), mostrado por la pantalla.
    await p.esperarTexto('no puede superarlos')
    await p.e2e('llenar', 'Reserva de emergencia', '3000')
  })

  await g.paso('cierra el mes con confirmación y los movimientos de ese mes quedan bloqueados', async () => {
    await p.e2e('aceptarConfirmaciones')
    await p.e2e('click', 'Cerrar mes')
    await p.esperarTexto('Reabrir mes')
    afirmar((await p.e2e('texto')).includes('Cerrado'), 'el mes debía mostrarse cerrado')
    await abrirMes('Movimientos')
    await nuevoMovimiento({ tipo: 'GASTO', monto: '10', dia: 20, categoria: 'SALUD' })
    await p.esperarTexto('Ese mes está cerrado')
    await p.e2e('click', 'Cancelar')
    afirmar((await p.e2e('filas')).length === 3, 'no debía guardarse en un mes cerrado')
  })

  await g.paso('los datos y el cierre siguen ahí tras cerrar la app y volver a abrirla', async () => {
    p.cerrar()
    reiniciarApp({ limpiarDatos: false })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await abrirMes('Periodos')
    const t = await p.esperarTexto('Reabrir mes')
    afirmar(t.includes('Cerrado') && t.includes('9,000.00'), 'faltan el cierre o los saldos tras reabrir la app')
    await abrirMes('Movimientos')
    await p.esperarTexto('Súper')
    afirmar((await p.e2e('filas')).length === 3, 'faltan movimientos tras reabrir la app')
    await p.captura(path.join(salida, 'movimientos-cerrado.png'))
  })

  await g.paso('reabre el mes: pide reconfirmar los saldos y vuelve a permitir movimientos', async () => {
    await abrirMes('Periodos')
    await p.e2e('aceptarConfirmaciones')
    await p.e2e('click', 'Reabrir mes')
    await p.esperarTexto('Reabriste este mes')
    afirmar((await p.e2e('texto')).includes('Abierto'), 'el mes debía estar abierto')
    await abrirMes('Movimientos')
    await nuevoMovimiento({ tipo: 'GASTO', monto: '10', dia: 20, categoria: 'SALUD' })
    await p.esperarTexto('10.00')
    afirmar((await p.e2e('filas')).length === 4, 'debía permitirse registrar tras reabrir')
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
