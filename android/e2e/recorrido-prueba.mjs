// ETAPA 4 en el EMULADOR: el recorrido mínimo del sistema experto («cerrar un mes y analizarlo») por cuenta, en la interfaz real de la variante `prueba`,
// con un Supabase SIMULADO (sin red real ni credenciales reales). Adapta `analizar.mjs` (mes con estimado de gasto básico) a dos cuentas distintas,
// Ana y Beto, que se crean NUEVAS en cada ejecución (correos con sufijo numérico; no se borra nada: sus archivos de prueba se conservan).
// Uso: node e2e/recorrido-prueba.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import {
  S, adb, archivosDeCuentas, archivoDe, cerrarPagina, cerrarSesionNativo, conectarPrueba, entrarComo, esperarNativo, estado, hashDe, prepararTransporteSimulado,
  uidDeSimulado, PAQ,
} from './ayudas-prueba.mjs'

const g = new Guion('Recorrido del sistema experto por cuenta (interfaz real de la variante prueba, Supabase simulado, emulador)')
const n = Date.now() % 1_000_000_000 // una cuenta nueva por ejecución
const ANA = { correo: `ana${n}@ejemplo.test`, clave: 'clave-ficticia-A', uid: uidDeSimulado('ana', n) }
const BETO = { correo: `beto${n}@ejemplo.test`, clave: 'clave-ficticia-B', uid: uidDeSimulado('beto', n) }

const hoy = new Date().toLocaleDateString('en-CA', { timeZone: 'America/Mazatlan' })
const anio = Number(hoy.slice(0, 4))
const mesHoy = Number(hoy.slice(5, 7))
const dos = (v) => String(v).padStart(2, '0')
const mesesAtras = (k) => {
  const d = new Date(Date.UTC(anio, mesHoy - 1 - k, 1))
  return `${d.getUTCFullYear()}-${dos(d.getUTCMonth() + 1)}`
}
const M0 = mesesAtras(0) // mes en curso (no terminado)
const M1 = mesesAtras(1) // mes terminado a analizar
const NOMBRES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre']
const titulo = (m) => `${NOMBRES[Number(m.slice(5)) - 1]} de ${m.slice(0, 4)}`

const p = () => S.p

async function registrar({ tipo, monto, fecha, categoria, concepto }) {
  await p().e2e('click', 'Registrar movimiento')
  await p().esperarCampo('Monto')
  await p().e2e('elegir', 'Tipo', tipo)
  await p().e2e('llenar', 'Monto', monto)
  await p().e2e('llenar', 'Fecha', fecha)
  await p().e2e('elegir', 'Categoría', categoria)
  if (concepto) await p().e2e('llenar', 'Concepto', concepto)
  await p().e2e('click', 'Guardar')
  for (let i = 0; i < 60 && (await p().evaluar("!!document.querySelector('.hoja')")); i++) await dormir(200)
}

async function irAAnalizar(mes) {
  await p().evaluar(`location.hash = '#/analizar?mes=${mes}'`)
  await p().esperarTexto(titulo(mes).replace(/^./, (c) => c.toUpperCase()))
}

const sig = () => p().e2e('click', 'Siguiente')

async function datosAlCierre({ liquido, reserva, deudas, cuotas }) {
  await p().e2e('llenar', '¿Cuánto dinero tenías disponible?', liquido)
  if (reserva) await p().e2e('llenar', 'De ese dinero', reserva)
  else await p().e2e('marcar', 'No separé dinero para emergencias', true)
  await p().e2e('marcar', 'No tengo inversiones', true)
  await p().e2e('marcar', 'No tengo otros bienes', true)
  await p().e2e('llenar', '¿Cuánto debías en total?', deudas)
  await p().e2e('marcar', 'No debía otras cosas', true)
  if (cuotas) await p().e2e('llenar', '¿Cuánto pagas al mes por tus deudas?', cuotas)
  else await p().e2e('marcar', 'No pago deudas cada mes', true)
}

async function confirmarCierre(mes) {
  await p().e2e('clickContiene', 'Cerrar ' + titulo(mes) + '…')
  await p().esperarTexto('bloqueados hasta que reabras el mes')
  await p().e2e('clickContiene', 'Sí, cerrar')
  await p().esperarTexto('Cerrado el', 20000)
}

/** Recorrido completo de una cuenta en la interfaz: movimientos -> datos al cierre -> gasto básico -> guardar -> cerrar -> analizar. */
async function recorrer(movimientos, datos, cuentasMovimientos) {
  await p().evaluar("location.hash = '#/'") // «Registrar movimiento» solo existe en Inicio
  await p().esperarTexto('Registrar movimiento')
  for (const m of movimientos) await registrar(m)
  await irAAnalizar(M1)
  const t1 = await p().esperarTexto('Que haya movimientos no significa que estén todos')
  afirmar(t1.includes(`${cuentasMovimientos} movimientos`), `se esperaban ${cuentasMovimientos} movimientos: ${t1.slice(0, 300)}`)
  await sig()
  await p().esperarTexto('Datos al cierre de')
  await datosAlCierre(datos)
  await sig()
  await p().esperarTexto('identificamos')
  await p().e2e('clickContiene', 'Sí, usar')
  await sig()
  await p().esperarTexto('Revisar y analizar')
  await p().e2e('click', 'Guardar datos')
  await p().esperarTexto('Guardado el')
  await p().esperarTexto('Todo está listo para cerrar')
  await confirmarCierre(M1)
  await p().e2e('click', 'Generar análisis')
  const r = await p().esperarTexto('Resultado de', 25000)
  afirmar(r.includes('Salud financiera:'), 'el resultado debe mostrar la salud financiera')
}

/** El detalle de un análisis (el id local es el mismo en cada base: ambas empiezan en 1). */
async function leerDetalle(id) {
  await p().evaluar(`location.hash = '#/analisis/${id}'`)
  return p().esperarTexto('Salud financiera', 20000)
}

let detAna
let detBeto
let archivosTrasAna

try {
  await g.paso('arranque limpio: transporte simulado y entrada en la pantalla de acceso', async () => {
    await prepararTransporteSimulado()
  })

  await g.paso(`Ana (cuenta nueva) entra y recorre el análisis de ${titulo(M1)} con sus datos`, async () => {
    await entrarComo(ANA.correo, ANA.clave, ANA.uid)
    await recorrer(
      [
        { tipo: 'INGRESO', monto: '10000', fecha: `${M1}-01`, categoria: 'SALARIO' },
        { tipo: 'GASTO', monto: '1200', fecha: `${M1}-03`, categoria: 'VIVIENDA' },
        { tipo: 'GASTO', monto: '350.50', fecha: `${M1}-05`, categoria: 'SERVICIOS', concepto: 'Luz' },
        { tipo: 'GASTO', monto: '2000', fecha: `${M1}-10`, categoria: 'ALIMENTACION' },
        { tipo: 'GASTO', monto: '500', fecha: `${M1}-12`, categoria: 'ENTRETENIMIENTO' },
      ],
      { liquido: '5000', reserva: '3000', deudas: '1000', cuotas: '600' },
      5,
    )
    detAna = await leerDetalle(1)
    afirmar(archivosDeCuentas().includes(archivoDe(ANA.uid)), 'debe existir la base de Ana')
    archivosTrasAna = Object.fromEntries(archivosDeCuentas().map((f) => [f, hashDe(f)]))
  })

  await g.paso('solo se analiza un mes terminado: el mes en curso lo dice y no ofrece generar el análisis', async () => {
    await p().evaluar(`location.hash = '#/analizar?mes=${M0}'`)
    const t = await p().esperarTexto('todavía no termina', 15000)
    afirmar(t.includes('Podrás analizarlo cuando termine el mes'), `texto inesperado: ${t.slice(0, 300)}`)
    afirmar(!(await p().e2e('existe', 'Generar análisis')), 'no debe ofrecerse «Generar análisis» en un mes sin terminar')
  })

  await g.paso('Ana cierra sesión; Beto (cuenta nueva) entra y NO ve nada de Ana: ni movimientos ni análisis', async () => {
    await cerrarSesionNativo()
    await entrarComo(BETO.correo, BETO.clave, BETO.uid)
    await irAAnalizar(M1)
    const t = await p().esperarTexto('no tiene movimientos registrados', 15000)
    afirmar(!t.includes('Resultado de') && !t.includes('Cerrado el'), `Beto no debe ver el cierre ni el análisis de Ana: ${t.slice(0, 300)}`)
    await p().evaluar("location.hash = '#/analisis'")
    await dormir(800)
    const lista = await p().e2e('texto')
    // Los nombres de los meses están siempre en el selector: se cuentan los análisis listados.
    const listados = await p().evaluar(`document.querySelectorAll('a[href^="#/analisis/"]').length`)
    afirmar(listados === 0, `la lista de análisis de Beto no debe traer el de Ana (${listados}): ${lista.slice(0, 300)}`)
    afirmar(archivosDeCuentas().includes(archivoDe(BETO.uid)), 'debe existir la base de Beto, distinta de la de Ana')
  })

  await g.paso(`Beto recorre el análisis de ${titulo(M1)} con entradas DISTINTAS y obtiene un resultado distinto`, async () => {
    await recorrer(
      [
        { tipo: 'INGRESO', monto: '6000', fecha: `${M1}-01`, categoria: 'SALARIO' },
        { tipo: 'GASTO', monto: '3000', fecha: `${M1}-03`, categoria: 'VIVIENDA' },
        { tipo: 'GASTO', monto: '800', fecha: `${M1}-10`, categoria: 'ALIMENTACION' },
        { tipo: 'GASTO', monto: '200', fecha: `${M1}-12`, categoria: 'ENTRETENIMIENTO' },
      ],
      { liquido: '800', reserva: null, deudas: '20000', cuotas: '2500' },
      4,
    )
    detBeto = await leerDetalle(1)
    afirmar(detBeto !== detAna, 'entradas distintas deben dar un detalle distinto (el id local 1 es de cada cuenta)')
    console.log(`      detalle de Ana (${detAna.length} caracteres) != detalle de Beto (${detBeto.length} caracteres), ambos con id local 1`)
  })

  await g.paso('Ana vuelve: su cierre y su análisis siguen exactamente igual, sin nada de Beto', async () => {
    await cerrarSesionNativo()
    await entrarComo(ANA.correo, ANA.clave, ANA.uid)
    const otra = await leerDetalle(1)
    afirmar(otra === detAna, 'el análisis de Ana debe ser idéntico al de antes de pasar por la cuenta de Beto')
    await irAAnalizar(M1)
    const t = await p().esperarTexto('Revisar y analizar')
    afirmar(t.includes('Cerrado el') && t.includes('Guardado el'), 'el cierre y los datos de Ana siguen ahí')
  })

  await g.paso('app terminada (am force-stop) con la sesión de Ana activa: vuelve a la entrada, sin servicios activos y con las bases de Ana y Beto intactas', async () => {
    const antes = Object.fromEntries(archivosDeCuentas().map((f) => [f, hashDe(f)]))
    afirmar(antes[archivoDe(ANA.uid)] && antes[archivoDe(BETO.uid)], 'ambas bases deben existir')
    afirmar(antes[archivoDe(ANA.uid)] !== antes[archivoDe(BETO.uid)], 'las bases de Ana y Beto deben tener contenido distinto')
    cerrarPagina()
    adb('shell', 'am', 'force-stop', PAQ)
    await dormir(1000)
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
    const { texto } = await esperarNativo((_x, t) => t.includes('Acceso (prueba técnica)'), 'la pantalla de acceso tras reiniciar')
    afirmar(!texto.includes('ID técnico') && !texto.includes('Cerrar sesión'), 'tras morir el proceso no debe haber sesión ni datos')
    const e = await estado()
    afirmar(e.estado === 'SIN_SESION' && e.pantallaDeDatos === 'false', `estado inesperado: ${JSON.stringify(e)}`)
    afirmar(e.composicionServiciosInicializado === 'false', 'la finsana.db heredada nunca se inicializa')
    const despues = Object.fromEntries(archivosDeCuentas().map((f) => [f, hashDe(f)]))
    for (const f of Object.keys(antes)) afirmar(antes[f] === despues[f], 'el contenido de una base cambió al terminar la app')
    afirmar(Object.keys(antes).length === Object.keys(despues).length, 'no deben aparecer ni desaparecer bases')
    console.log(`      EVIDENCIA: ${Object.keys(despues).length} bases de cuentas, todas byte a byte iguales antes y después; la de Ana (${despues[archivoDe(ANA.uid)].slice(0, 12)}…) y la de Beto (${despues[archivoDe(BETO.uid)].slice(0, 12)}…) difieren`)
  })

  await g.paso('tras morir la app, Ana vuelve a iniciar sesión y su análisis sigue idéntico', async () => {
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`, '--es', 'modo', 'transporte-falso')
    await dormir(2000)
    adb('shell', 'am', 'start', '-n', `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`)
    await entrarComo(ANA.correo, ANA.clave, ANA.uid)
    const otra = await leerDetalle(1)
    afirmar(otra === detAna, 'el análisis de Ana debe seguir idéntico tras reiniciar la app')
    await cerrarSesionNativo()
  })
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
