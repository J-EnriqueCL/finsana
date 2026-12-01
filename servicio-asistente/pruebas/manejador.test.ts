import { test } from 'node:test'
import assert from 'node:assert/strict'
import { CUERPO_MAXIMO, manejarPeticion } from '../supabase/functions/_compartido/manejador.ts'
import type { DependenciasHttp } from '../supabase/functions/_compartido/manejador.ts'
import { ErrorDeProveedor } from '../supabase/functions/_compartido/proveedor.ts'
import { CONSULTAS_POR_DIA } from '../supabase/functions/_compartido/cuotas.ts'
import { CuotasMemoria, PREGUNTA_OK, PROPUESTA_OK, ProveedorSimulado, UID_A, peticion, relojFijo } from './ayudas.ts'

function montar(uid: string | null = UID_A) {
  const registros: string[] = []
  const proveedor = new ProveedorSimulado()
  const cuotas = new CuotasMemoria()
  const deps: DependenciasHttp = {
    cuotas, proveedor, ahora: relojFijo('2026-11-29T20:00:00Z'),
    autenticar: async () => uid,
    registrar: (c) => registros.push(c),
  }
  return { deps, proveedor, registros, cuotas }
}
const cuerpoDe = async (r: Response) => JSON.parse(await r.text())

test('una consulta valida: 200 con la propuesta y solo eso', async () => {
  const { deps } = montar()
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  assert.equal(r.status, 200)
  assert.equal(r.headers.get('Cache-Control'), 'no-store')
  assert.equal(r.headers.get('Content-Type'), 'application/json')
  assert.deepEqual(await cuerpoDe(r), { ...PROPUESTA_OK, consultasRestantes: 19, fallosRestantes: 5 })
})

test('solo se acepta POST', async () => {
  const { deps } = montar()
  for (const metodo of ['GET', 'PUT', 'DELETE', 'PATCH']) {
    const r = await manejarPeticion(peticion('', undefined, metodo), deps)
    assert.equal(r.status, 405, metodo)
    assert.deepEqual(await cuerpoDe(r), { codigo: 'METODO_NO_PERMITIDO' })
  }
})

test('sin sesion valida: 401 y no se gasta nada', async () => {
  const { deps, proveedor, cuotas } = montar(null)
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }, {}), deps)
  assert.equal(r.status, 401)
  assert.deepEqual(await cuerpoDe(r), { codigo: 'NO_AUTENTICADO' })
  assert.equal(proveedor.preguntas.length, 0)
  assert.equal(cuotas.filas.size, 0)
})

test('la identidad sale de la sesion y nunca del cuerpo', async () => {
  const { deps, cuotas } = montar(UID_A)
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK, uid: 'bbbbbbbb-0000-4000-8000-000000000002' }), deps)
  assert.equal(r.status, 400) // un campo de mas se rechaza
  assert.equal(cuotas.filas.size, 0)
})

test('cuerpo demasiado grande: 413', async () => {
  const { deps, proveedor } = montar()
  // Tamano LITERAL (no la constante exportada): una constante mutada no debe poder esconder el limite.
  const r = await manejarPeticion(peticion({ pregunta: 'a'.repeat(5000) }), deps)
  assert.equal(r.status, 413)
  assert.equal(proveedor.preguntas.length, 0)
  assert.equal(CUERPO_MAXIMO, 4096)
})

test('un cuerpo justo dentro del limite llega a la validacion de la pregunta', async () => {
  const { deps } = montar()
  const r = await manejarPeticion(peticion({ pregunta: 'a'.repeat(501) }), deps) // pasa el tamano, no la regla de 500 caracteres
  assert.equal(r.status, 422)
  assert.equal((await cuerpoDe(r)).motivo, 'DEMASIADO_LARGA')
})

test('cuerpos mal formados: 400', async () => {
  const { deps } = montar()
  for (const c of ['', 'no es json', '[]', 'null', '5', '{}', '{"pregunta":"x","otro":1}', '{"otro":"x"}']) {
    const r = await manejarPeticion(peticion(c), deps)
    assert.equal(r.status, 400, c)
    assert.deepEqual(await cuerpoDe(r), { codigo: 'CUERPO_INVALIDO' })
  }
})

test('pregunta invalida: 422 con el motivo y sin gastar cuota', async () => {
  const { deps, cuotas, registros } = montar()
  const r = await manejarPeticion(peticion({ pregunta: 'gastar 5000' }), deps)
  assert.equal(r.status, 422)
  assert.deepEqual(await cuerpoDe(r), { codigo: 'PREGUNTA_INVALIDA', motivo: 'CONTIENE_IMPORTE' })
  assert.equal(cuotas.filas.size, 0)
  assert.deepEqual(registros, ['ASISTENTE_PREGUNTA_INVALIDA'])
  const r2 = await manejarPeticion(peticion({ pregunta: 5 }), deps)
  assert.equal(r2.status, 422)
  assert.equal((await cuerpoDe(r2)).motivo, 'NO_ES_TEXTO')
})

test('cuota agotada: 429 con el motivo', async () => {
  const { deps } = montar()
  for (let i = 0; i < CONSULTAS_POR_DIA; i++) await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  assert.equal(r.status, 429)
  assert.deepEqual(await cuerpoDe(r), { codigo: 'CUOTA_AGOTADA', motivo: 'CONSULTAS' })
})

test('fallo del proveedor: 502 con el tipo de fallo', async () => {
  for (const tipo of ['PROVEEDOR', 'TIEMPO_AGOTADO', 'RESPUESTA_INVALIDA'] as const) {
    const { deps, proveedor, registros } = montar()
    proveedor.cola.push(new ErrorDeProveedor(tipo))
    const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
    assert.equal(r.status, 502)
    assert.deepEqual(await cuerpoDe(r), { codigo: 'FALLO_DEL_PROVEEDOR', fallo: tipo, estadoProveedor: null })
    assert.deepEqual(registros, [`ASISTENTE_FALLO_${tipo}`])
  }
})

test('error interno inesperado: 500 generico', async () => {
  const { deps, registros } = montar()
  deps.cuotas = { reservar: async () => { throw new Error('base caida con datos privados') }, registrarFallo: async () => {} }
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  assert.equal(r.status, 500)
  assert.deepEqual(await cuerpoDe(r), { codigo: 'ERROR_INTERNO' })
  assert.deepEqual(registros, ['ASISTENTE_ERROR_INTERNO'])
})

test('si la autenticacion lanza, tambien es un 500 generico', async () => {
  const { deps } = montar()
  deps.autenticar = async () => { throw new Error('supabase caido') }
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  assert.equal(r.status, 500)
})

// ---- Privacidad: el marcador conocido (decision 19 del documento) ----------------------------------------------------------------------------------
// OJO: esta prueba demuestra que NUESTRO CODIGO no registra la pregunta, el token ni la respuesta. NO demuestra que la plataforma de Supabase no registre
// cuerpos de peticiones: eso exige ejecutar la funcion de verdad (etapa 3b).

const MARCADOR = 'zqxmarcadorconocidozqx'
const TOKEN = 'token-secreto-de-sesion-zzz'
const RESPUESTA_CON_MARCADOR = { herramienta: 'fuera_de_lista', parametros: {} }

async function capturandoSalida<T>(accion: () => Promise<T>): Promise<{ resultado: T; salida: string }> {
  const canales = ['log', 'info', 'warn', 'error', 'debug', 'trace'] as const
  const originales = canales.map((c) => (console as any)[c])
  const vistos: string[] = []
  canales.forEach((c) => { (console as any)[c] = (...a: unknown[]) => vistos.push(a.map((x) => (typeof x === 'string' ? x : JSON.stringify(x))).join(' ')) })
  try {
    return { resultado: await accion(), salida: vistos.join('\n') }
  } finally {
    canales.forEach((c, i) => { (console as any)[c] = originales[i] })
  }
}

test('un marcador conocido en la pregunta no aparece en lo que se escribe ni en la respuesta, en ningun camino', async () => {
  const pregunta = `¿Puedo gastar {IMPORTE_1} ${MARCADOR}?`
  const cabeceras = { Authorization: `Bearer ${TOKEN}` }
  const permitidos = new Set(['ASISTENTE_OK', 'ASISTENTE_PREGUNTA_INVALIDA', 'ASISTENTE_CUOTA_AGOTADA', 'ASISTENTE_ERROR_INTERNO', 'ASISTENTE_FALLO_PROVEEDOR', 'ASISTENTE_FALLO_TIEMPO_AGOTADO', 'ASISTENTE_FALLO_RESPUESTA_INVALIDA'])

  const { resultado, salida } = await capturandoSalida(async () => {
    const caminos: Response[] = []
    // 1) camino feliz
    const a = montar()
    a.proveedor.porOmision = RESPUESTA_CON_MARCADOR
    caminos.push(await manejarPeticion(peticion({ pregunta }, cabeceras), a.deps))
    // 2) pregunta invalida (lleva el marcador y ademas un importe)
    const b = montar()
    caminos.push(await manejarPeticion(peticion({ pregunta: `${pregunta} 5000` }, cabeceras), b.deps))
    // 3) fallo del proveedor cuyo error intenta colar el marcador
    const c = montar()
    c.proveedor.cola.push(new Error(`fallo con ${MARCADOR} y ${TOKEN}`))
    caminos.push(await manejarPeticion(peticion({ pregunta }, cabeceras), c.deps))
    // 4) respuesta del modelo que repite el marcador
    const d = montar()
    d.proveedor.cola.push({ herramienta: 'fuera_de_lista', parametros: { eco: MARCADOR } })
    caminos.push(await manejarPeticion(peticion({ pregunta }, cabeceras), d.deps))
    // 5) error interno que lleva el marcador en el mensaje
    const e = montar()
    e.deps.cuotas = { reservar: async () => { throw new Error(`boom ${MARCADOR} ${TOKEN}`) }, registrarFallo: async () => {} }
    caminos.push(await manejarPeticion(peticion({ pregunta }, cabeceras), e.deps))
    // 6) cuota agotada
    const f = montar()
    for (let i = 0; i < CONSULTAS_POR_DIA; i++) await manejarPeticion(peticion({ pregunta }, cabeceras), f.deps)
    caminos.push(await manejarPeticion(peticion({ pregunta }, cabeceras), f.deps))
    const registros = [...a.registros, ...b.registros, ...c.registros, ...d.registros, ...e.registros, ...f.registros]
    return { caminos, cuerpos: await Promise.all(caminos.map((r) => r.text())), registros }
  })

  assert.equal(resultado.caminos.length, 6)
  assert.ok(!salida.includes(MARCADOR), 'la salida estandar no debe contener la pregunta')
  assert.ok(!salida.includes(TOKEN), 'la salida estandar no debe contener el token de sesion')
  for (const cuerpo of resultado.cuerpos) {
    assert.ok(!cuerpo.includes(MARCADOR), `una respuesta repite la pregunta: ${cuerpo}`)
    assert.ok(!cuerpo.includes(TOKEN))
  }
  for (const codigo of resultado.registros) assert.ok(permitidos.has(codigo), `codigo de registro no permitido: ${codigo}`)
  assert.ok(resultado.registros.length >= 10)
})

// ---- limite del proveedor, estado HTTP, modo experimentos -----------------------------------------------------------------------------------------

test('el limite del proveedor (429): 503 PROVEEDOR_SATURADO, sin gastar consulta ni fallo', async () => {
  const { deps, proveedor, registros, cuotas } = montar()
  proveedor.cola.push(new ErrorDeProveedor('LIMITE_PROVEEDOR', 429))
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  assert.equal(r.status, 503)
  assert.deepEqual(await cuerpoDe(r), { codigo: 'PROVEEDOR_SATURADO', estadoProveedor: 429 })
  assert.deepEqual(registros, ['ASISTENTE_FALLO_LIMITE_PROVEEDOR'])
  for (const f of cuotas.filas.values()) assert.deepEqual(f, { consultas: 0, fallos: 0 })
})

test('un fallo del proveedor expone solo el numero de estado HTTP', async () => {
  const { deps, proveedor } = montar()
  proveedor.cola.push(new ErrorDeProveedor('PROVEEDOR', 500))
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  assert.deepEqual(await cuerpoDe(r), { codigo: 'FALLO_DEL_PROVEEDOR', fallo: 'PROVEEDOR', estadoProveedor: 500 })
})

test('sin modo experimentos: la cabecera de variante se ignora y la respuesta no trae uso', async () => {
  const { deps, proveedor } = montar()
  proveedor.uso = { entrada: 1, salida: 2, razonamiento: 3, total: 6 }
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }, { Authorization: 'Bearer t', 'X-Variante-Prompt': 'v0' }), deps)
  assert.deepEqual(await cuerpoDe(r), { ...PROPUESTA_OK, consultasRestantes: 19, fallosRestantes: 5 })
  assert.deepEqual(proveedor.opciones, [undefined])
})

test('con modo experimentos: la variante se pasa al proveedor y la respuesta trae el uso (solo numeros)', async () => {
  const { deps, proveedor } = montar()
  deps.experimentos = true
  proveedor.uso = { entrada: 700, salida: 40, razonamiento: 5, total: 745 }
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }, { Authorization: 'Bearer t', 'X-Variante-Prompt': 'v0' }), deps)
  assert.deepEqual(await cuerpoDe(r), { ...PROPUESTA_OK, consultasRestantes: 19, fallosRestantes: 5, uso: { entrada: 700, salida: 40, razonamiento: 5, total: 745 } })
  assert.deepEqual(proveedor.opciones, [{ variante: 'v0' }])
})

test('con modo experimentos: una cabecera de variante rara se ignora', async () => {
  const { deps, proveedor } = montar()
  deps.experimentos = true
  for (const v of ['V0', 'v0;x', 'variante-muy-larga-123', '', 'v 2']) await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }, { Authorization: 'Bearer t', 'X-Variante-Prompt': v }), deps)
  assert.deepEqual(proveedor.opciones, [undefined, undefined, undefined, undefined, undefined])
})

test('con modo experimentos pero sin uso informado: no hay campo uso', async () => {
  const { deps } = montar()
  deps.experimentos = true
  const r = await manejarPeticion(peticion({ pregunta: PREGUNTA_OK }), deps)
  assert.equal('uso' in (await cuerpoDe(r)), false)
})
