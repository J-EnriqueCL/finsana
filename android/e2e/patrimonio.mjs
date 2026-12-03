// Flujo de patrimonio en la interfaz real, sobre la app instalada en el emulador (datos ficticios; parte de `pm clear`).
// Uso: node e2e/patrimonio.mjs [carpeta-de-capturas]
import path from 'node:path'
import { Guion, afirmar, conectar, reiniciarApp } from './cdp.mjs'

const salida = process.argv[2] ?? '.'
const g = new Guion('Patrimonio (interfaz real, emulador)')
let p

try {
  await g.paso('arranca la app con datos vacíos y abre sin pedir sesión', async () => {
    reiniciarApp({ limpiarDatos: true })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    const t = await p.e2e('texto')
    afirmar(t.includes('Mi perfil'), 'no aparece el acceso a Mi perfil (antes, el nombre local «Yo»; Alcance E)')
    afirmar(!t.includes('Salir'), 'no debe haber botón Salir en la app')
    afirmar(!t.includes('Iniciar sesión'), 'no debe pedir inicio de sesión')
  })

  await g.paso('Patrimonio → Activos: registra un activo líquido y lo marca como reserva', async () => {
    await p.e2e('click', 'Patrimonio')
    await p.esperarTexto('Aquí registras tus saldos')
    await p.e2e('click', 'Activos y reserva')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarTexto('Nuevo activo')
    await p.e2e('llenar', 'Nombre', 'Cuenta de nómina')
    await p.e2e('elegir', 'Tipo', 'LIQUIDO')
    await p.e2e('llenar', 'Valor', '12500.50')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Cuenta de nómina')
    await p.e2e('click', 'Marcar como reserva')
    await p.esperarTexto('Reserva de emergencia')
  })

  await g.paso('registra un inmueble y la lista queda ordenada por nombre', async () => {
    await p.e2e('click', 'Nuevo activo')
    await p.e2e('llenar', 'Nombre', 'Casa')
    await p.e2e('elegir', 'Tipo', 'INMUEBLE')
    await p.e2e('llenar', 'Valor', '800000')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Casa')
    const filas = await p.e2e('filas')
    afirmar(filas.length === 2, `se esperaban 2 activos y hay ${filas.length}`)
    afirmar(filas[0].startsWith('Casa') && filas[1].startsWith('Cuenta'), `orden inesperado: ${JSON.stringify(filas)}`)
  })

  await g.paso('un valor no válido muestra un error comprensible y no guarda', async () => {
    await p.e2e('click', 'Nuevo activo')
    await p.e2e('llenar', 'Nombre', 'Mala')
    await p.e2e('llenar', 'Valor', '1.234')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('importe válido')
    await p.e2e('click', 'Cancelar')
    const filas = await p.e2e('filas')
    afirmar(filas.length === 2, 'no debía guardarse el activo inválido')
  })

  await g.paso('Deudas: registra una deuda con tasa y actualiza su saldo', async () => {
    await p.e2e('click', 'Deudas')
    await p.e2e('click', 'Nueva deuda')
    await p.esperarTexto('Nueva deuda')
    await p.e2e('llenar', 'Nombre', 'Tarjeta Azul')
    await p.e2e('elegir', 'Tipo', 'TARJETA_CREDITO')
    await p.e2e('llenar', 'Saldo actual', '9000')
    await p.e2e('llenar', 'Cuota mensual prevista', '450.25')
    await p.e2e('llenar', 'Tasa de interés anual', '36')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Tarjeta Azul')
    await p.e2e('click', 'Actualizar saldo')
    await p.esperarTexto('Actualizar saldo de')
    await p.e2e('llenar', 'Saldo actual', '8500.75')
    await p.e2e('click', 'Guardar saldo')
    await p.esperarTexto('8,500.75')
  })

  await g.paso('Otros pasivos: alta, edición y baja con confirmación', async () => {
    await p.e2e('click', 'Otros pasivos')
    await p.e2e('click', 'Nuevo pasivo')
    await p.e2e('llenar', 'Nombre', 'Préstamo familiar')
    await p.e2e('llenar', 'Monto', '300')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Préstamo familiar')
    await p.e2e('aceptarConfirmaciones')
    await p.e2e('click', 'Eliminar')
    await p.esperarTexto('No hay otros pasivos')
  })

  await g.paso('los datos siguen ahí tras cerrar la app y volver a abrirla', async () => {
    p.cerrar()
    reiniciarApp({ limpiarDatos: false })
    p = await conectar()
    await p.esperarTexto('Registrar movimiento')
    await p.e2e('click', 'Patrimonio')
    await p.e2e('click', 'Activos y reserva')
    const t = await p.esperarTexto('Cuenta de nómina')
    afirmar(t.includes('Casa') && t.includes('Reserva de emergencia'), 'faltan activos o la marca de reserva tras reabrir')
    await p.e2e('click', 'Deudas')
    await p.esperarTexto('Tarjeta Azul')
    afirmar((await p.e2e('texto')).includes('8,500.75'), 'el saldo actualizado no se conservó')
    await p.captura(path.join(salida, 'patrimonio-deudas.png'))
  })
} finally {
  const ok = g.resumen()
  p?.cerrar()
  process.exit(ok ? 0 : 1)
}
