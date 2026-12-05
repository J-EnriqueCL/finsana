import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from '../supabase/functions/_compartido/cuotas.ts'
import { aplicarFechaCalendario } from '../supabase/functions/_compartido/fecha-calendario.ts'
import { HERRAMIENTAS, LONGITUD_MAXIMA_VALOR, PARAMETROS } from '../supabase/functions/_compartido/propuesta.ts'
import { LONGITUD_MAXIMA, PATRON_MARCADOR } from '../supabase/functions/_compartido/pregunta.ts'
import { ZONA_DE_NEGOCIO } from '../supabase/functions/_compartido/dia.ts'

// El proxy (TypeScript) y el nucleo del telefono (Kotlin) deben decir lo mismo. Estas pruebas leen los archivos Kotlin y comparan; si alguien cambia un
// numero o un nombre de un lado y no del otro, una prueba falla. No ejecutan Kotlin: leen su texto.

const NUCLEO = path.resolve(import.meta.dirname, '..', '..', 'nucleo', 'src', 'main', 'kotlin', 'com', 'finsana', 'finanzas', 'domain')
const kotlin = (n: string) => readFileSync(path.join(NUCLEO, n), 'utf8')
const constante = (texto: string, nombre: string) => {
  const m = texto.match(new RegExp(`const val ${nombre} = ("?)([^"\\n]+)\\1`))
  assert.ok(m, `no se encontro ${nombre} en el codigo Kotlin`)
  return m![2]
}

test('las cuotas diarias coinciden con CuotasDelAsistente', () => {
  const k = kotlin('AsistenteGuiado.kt')
  assert.equal(Number(constante(k, 'CONSULTAS_POR_DIA')), CONSULTAS_POR_DIA)
  assert.equal(Number(constante(k, 'FALLOS_POR_DIA')), FALLOS_POR_DIA)
  assert.equal(CONSULTAS_POR_DIA, 20)
  assert.equal(FALLOS_POR_DIA, 5)
})

test('los nombres de las herramientas coinciden con el interprete del telefono', () => {
  const k = kotlin('InterpreteDeLlamadaPropuesta.kt')
  assert.deepEqual(
    [constante(k, 'RESOLVER_FECHA'), constante(k, 'SIMULAR_GASTO'), constante(k, 'VIABILIDAD_GASTO'), constante(k, 'FUERA_DE_LISTA')].sort(),
    [...HERRAMIENTAS].sort(),
  )
})

test('los nombres de los parametros coinciden con el interprete del telefono', () => {
  const k = kotlin('InterpreteDeLlamadaPropuesta.kt')
  // El MODELO solo puede pedir importe y meses. El CODIGO del proxy puede ademas entregar anio y mes (fechas de calendario, fecha-calendario.ts); el telefono entiende los cuatro.
  const delTelefono = [constante(k, 'P_IMPORTE'), constante(k, 'P_MESES'), constante(k, 'P_ANIO'), constante(k, 'P_MES')]
  for (const nombre of PARAMETROS) assert.ok(delTelefono.includes(nombre), 'el telefono no entiende el parametro ' + nombre)
  assert.deepEqual([...PARAMETROS].sort(), ['importe', 'meses'])
  const salida = aplicarFechaCalendario('¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?', { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } })
  assert.deepEqual(Object.keys(salida.parametros).sort(), [constante(k, 'P_ANIO'), constante(k, 'P_IMPORTE'), constante(k, 'P_MES')].sort())
})

test('la longitud maxima de valores coincide con MAX_TEXTO del interprete', () => {
  assert.equal(Number(constante(kotlin('InterpreteDeLlamadaPropuesta.kt'), 'MAX_TEXTO')), LONGITUD_MAXIMA_VALOR)
})

test('la longitud maxima del mensaje coincide con la del nucleo', () => {
  assert.equal(Number(constante(kotlin('ResolutorDeFechas.kt'), 'LONGITUD_MAXIMA_MENSAJE')), LONGITUD_MAXIMA)
  assert.equal(LONGITUD_MAXIMA, 500)
})

test('el formato del marcador es el mismo texto en las dos partes', () => {
  const k = kotlin('InterpreteDeLlamadaPropuesta.kt')
  // El telefono escapa ademas la llave de cierre (el motor de expresiones de Android la rechaza suelta): `\}` y `}` significan lo mismo, y es la unica diferencia admitida.
  const m = k.match(/Regex\("""(\\\{IMPORTE_\\d\{1,2\})\\\}"""\)/)
  assert.ok(m, 'no se encontro la expresion del marcador en el interprete')
  assert.equal(m![1] + '}', PATRON_MARCADOR)
  const e = kotlin('ExtractorDeImportes.kt')
  assert.ok(e.includes('{IMPORTE_${importes.size + 1}}'), 'el extractor genera marcadores {IMPORTE_n}')
})

test('el dia de las cuotas es el de la zona de negocio documentada', () => {
  assert.equal(ZONA_DE_NEGOCIO, 'America/Mazatlan')
  const doc = readFileSync(path.resolve(import.meta.dirname, '..', '..', 'docs', 'asistente-chat.md'), 'utf8')
  assert.ok(doc.includes('America/Mazatlan'))
})

test('los textos de cuota agotada del telefono mencionan los mismos numeros', () => {
  const p = kotlin('PlantillasDeRespuesta.kt')
  assert.ok(p.includes('CuotasDelAsistente.CONSULTAS_POR_DIA'))
  assert.ok(p.includes('CuotasDelAsistente.FALLOS_POR_DIA'))
})
