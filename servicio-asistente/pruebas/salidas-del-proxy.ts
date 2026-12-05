// Salidas REALES del proxy (procesarConsulta con un modelo simulado) para preguntas con fecha de calendario. Las lee la prueba de Kotlin de extremo a extremo
// (backend/src/test/.../ProxyYTelefonoFechasTest.kt), que alimenta con ellas al interprete y al resolutor REALES del telefono.
// Regenerar: `node pruebas/salidas-del-proxy.ts --escribir` (la prueba salidas-del-proxy.test.ts falla si el archivo JSON esta desactualizado).
import { writeFileSync } from 'node:fs'
import { procesarConsulta } from '../supabase/functions/_compartido/servicio.ts'
import { CuotasMemoria, ProveedorSimulado, UID_A, relojFijo } from './ayudas.ts'

/** Pregunta tal como la recibe el proxy (ya enmascarada) y lo que diria el modelo (con el «meses»: «0» que el prompt le pide ante una fecha de calendario). */
const CASOS: Array<{ caso: string; pregunta: string; modelo: unknown }> = [
  { caso: 'marzo de 2027', pregunta: '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: 'mes actual (noviembre de 2026)', pregunta: '¿Puedo gastar {IMPORTE_1} en noviembre de 2026?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: 'mes pasado (octubre de 2026)', pregunta: '¿Puedo gastar {IMPORTE_1} en octubre de 2026?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: 'diciembre a enero (enero de 2027)', pregunta: '¿Puedo gastar {IMPORTE_1} en enero de 2027?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: 'justo 24 meses (noviembre de 2028)', pregunta: '¿Puedo gastar {IMPORTE_1} en noviembre de 2028?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: '25 meses (diciembre de 2028)', pregunta: '¿Puedo gastar {IMPORTE_1} en diciembre de 2028?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: 'mucho mas de 24 meses (enero de 2099)', pregunta: '¿Puedo gastar {IMPORTE_1} en enero de 2099?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: 'resolver fecha (diciembre de 2026)', pregunta: '¿Qué mes es diciembre de 2026?', modelo: { herramienta: 'resolver_fecha', parametros: { meses: '0' } } },
  { caso: 'mes sin anio (ambigua)', pregunta: '¿Puedo gastar {IMPORTE_1} en marzo?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
  { caso: 'dentro de 4 meses (sin fecha de calendario)', pregunta: '¿Puedo gastar {IMPORTE_1} dentro de 4 meses?', modelo: { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '4' } } },
  { caso: 'viabilidad sin costo (el mes que entra)', pregunta: '¿es posible viajar a Miami el mes que entra?', modelo: { herramienta: 'viabilidad_gasto', parametros: { meses: '1' } } },
  { caso: 'viabilidad con costo y fecha de calendario (julio de 2027)', pregunta: '¿Es posible un viaje de {IMPORTE_1} en julio de 2027?', modelo: { herramienta: 'viabilidad_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } } },
]

export async function generarSalidas(): Promise<Array<{ caso: string; pregunta: string; propuesta: unknown }>> {
  const salidas = []
  for (const c of CASOS) {
    const proveedor = new ProveedorSimulado()
    proveedor.porOmision = c.modelo
    // El reloj del proxy es IRRELEVANTE para estas fechas; se deja uno cualquiera.
    const r = await procesarConsulta({ uid: UID_A, pregunta: c.pregunta }, { cuotas: new CuotasMemoria(), proveedor, ahora: relojFijo('2026-11-29T20:00:00Z') })
    if (r.tipo !== 'PROPUESTA') throw new Error(`el caso «${c.caso}» no dio una propuesta: ${r.tipo}`)
    salidas.push({ caso: c.caso, pregunta: c.pregunta, propuesta: r.propuesta })
  }
  return salidas
}

export const RUTA_JSON = new URL('./salidas-del-proxy.json', import.meta.url)

if (process.argv.includes('--escribir')) {
  writeFileSync(RUTA_JSON, JSON.stringify(await generarSalidas(), null, 2) + '\n')
  console.log('escrito', RUTA_JSON.pathname)
}
