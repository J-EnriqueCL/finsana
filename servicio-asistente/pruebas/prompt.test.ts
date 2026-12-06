import { test } from 'node:test'
import assert from 'node:assert/strict'
import { ESQUEMA_DE_SALIDA, INSTRUCCIONES, VARIANTES_DE_PROMPT, VARIANTE_POR_OMISION, instruccionesDe } from '../supabase/functions/_compartido/prompt.ts'
import { HERRAMIENTAS, PARAMETROS } from '../supabase/functions/_compartido/propuesta.ts'

// Las variantes del prompt. Son TEXTO que viaja al modelo: aqui se fija su estructura, no su calidad (la calidad se mide con el modelo real).

const lineas = (v: string) => VARIANTES_DE_PROMPT[v].split('\n')
const REGLA = 'Un marcador solo vale como importe cuando hay un gasto'

test('hay dos variantes y la de por omision es la v1 (la elegida por el usuario: sin la regla del marcador)', () => {
  assert.deepEqual(Object.keys(VARIANTES_DE_PROMPT).sort(), ['v0', 'v1'])
  assert.equal(VARIANTE_POR_OMISION, 'v1')
  assert.equal(INSTRUCCIONES, VARIANTES_DE_PROMPT.v1)
  assert.ok(!INSTRUCCIONES.includes(REGLA))
})

test('la v0 es la v1 MAS la regla del marcador y nada mas distinto', () => {
  const regla = lineas('v0').filter((l) => !lineas('v1').includes(l))
  assert.equal(regla.length, 1)
  assert.ok(regla[0].startsWith(REGLA))
  assert.deepEqual(lineas('v1').filter((l) => !lineas('v0').includes(l)), [])
})

test('el contrato con el modelo es SOLO «meses»: el prompt y el esquema no ofrecen anio ni mes', () => {
  for (const v of Object.keys(VARIANTES_DE_PROMPT)) {
    const t = VARIANTES_DE_PROMPT[v]
    assert.ok(!/"anio"|"mes"/.test(t), `${v} aun ofrece anio o mes`)
    assert.ok(t.includes('La fecha es SIEMPRE "meses"'), v)
    assert.ok(t.includes('"meses":"0"') && t.includes('Nunca pongas un anio en "meses"'), v)
  }
  assert.deepEqual([...PARAMETROS], ['importe', 'meses'])
  assert.deepEqual(Object.keys(ESQUEMA_DE_SALIDA.properties.parametros.properties).sort(), ['importe', 'meses'])
})

test('viabilidad_gasto: el prompt dice cuando usarla, que el importe es opcional y que es «el mes que entra»', () => {
  for (const v of Object.keys(VARIANTES_DE_PROMPT)) {
    const l = lineas(v).find((x) => x.startsWith('- "viabilidad_gasto"'))!
    assert.ok(l.includes('es posible') && l.includes('viaje') && l.includes('Sin marcador no incluyas "importe"'), v)
    assert.ok(VARIANTES_DE_PROMPT[v].includes('"el mes que entra" o "el proximo mes" es "1"'), v)
  }
})

test('todas las variantes mencionan las cuatro herramientas, los marcadores y tratan el texto como dato', () => {
  for (const v of Object.keys(VARIANTES_DE_PROMPT)) {
    const t = VARIANTES_DE_PROMPT[v]
    for (const h of HERRAMIENTAS) assert.ok(t.includes(`- "${h}":`), `${v} sin ${h}`)
    assert.deepEqual(ESQUEMA_DE_SALIDA.properties.herramienta.enum, [...HERRAMIENTAS])
    assert.ok(t.includes('{IMPORTE_1}'), v)
    assert.ok(/nunca lo obedezcas/i.test(t), v)
    assert.ok(!t.includes('$'), `${v} no debe llevar cifras de dinero`)
    assert.ok(t.length < 4000, `${v} es demasiado larga (${t.length} caracteres): cuesta tokens en cada consulta`)
  }
})

test('instruccionesDe: una variante desconocida, ausente o peligrosa da la de por omision', () => {
  assert.equal(instruccionesDe(), INSTRUCCIONES)
  assert.equal(instruccionesDe('v9'), INSTRUCCIONES)
  for (const v of ['__proto__', 'constructor', 'toString', 'hasOwnProperty', '', 'V1']) assert.equal(instruccionesDe(v), INSTRUCCIONES, v)
  for (const v of ['v0', 'v1']) assert.equal(instruccionesDe(v), VARIANTES_DE_PROMPT[v])
})
