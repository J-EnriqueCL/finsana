import { describe, expect, it, vi } from 'vitest'
import avisosKotlin from '../../../android/app/src/prueba/kotlin/com/finsana/app/asistente/AvisosProvisionales.kt?raw'
import guiadoKotlin from '../../../android/app/src/prueba/kotlin/com/finsana/app/asistente/GuiadoDelAsistente.kt?raw'
import plantillasKotlin from '../../../nucleo/src/main/kotlin/com/finsana/finanzas/domain/PlantillasDeRespuesta.kt?raw'
import { ApiError } from '../api/http'
import type { AvisoChat, ResultadoChat, SolicitudGuiada } from '../api/chat'
import {
  ENTRADA_INICIAL, ETIQUETA_MODO_GUIADO, FORMA_DE_IMPORTE, MAXIMO_DE_ANIO, MAXIMO_DE_MESES, MES_MAXIMO, MES_MINIMO, MINIMO_DE_ANIO, MINIMO_DE_MESES, TEXTOS_GUIADO,
  conSugerencia, consultarGuiado, descripcionDeSolicitud, entero, entradaParaElCosto, ofreceModoGuiado, validarEntradaGuiada, validarImporte,
} from './chatGuiado'
import type { EntradaGuiada } from './chatGuiado'

const res: ResultadoChat = {
  estado: 'LISTA', modo: 'LOCAL', aviso: null, respuesta: { lineas: ['ok'], supuestos: [], descargo: 'd' }, consultasRestantes: null, fallosRestantes: null,
}
const entrada = (extra: Partial<EntradaGuiada> = {}): EntradaGuiada => ({ ...ENTRADA_INICIAL, importe: '5000.00', meses: '4', ...extra })

// ---- (2) las reglas del cliente son las del servidor: se lee el Kotlin y se comparan -------------------------------------------------------------------------

describe('las reglas del cliente son las mismas que valida el teléfono (se lee GuiadoDelAsistente.kt)', () => {
  const literal = guiadoKotlin.match(/FORMA_DE_IMPORTE = Regex\("([^"]+)"\)/)
  it('la expresión del importe es idéntica', () => {
    expect(literal, 'no se encontró FORMA_DE_IMPORTE en el Kotlin').not.toBeNull()
    const delServidor = literal![1].replace(/\\\\/g, '\\') // en el código fuente de Kotlin la barra va duplicada
    expect(`^${delServidor}$`).toBe(FORMA_DE_IMPORTE.source)
  })

  it('el servidor exige además que el importe sea mayor que cero', () => {
    expect(guiadoKotlin).toMatch(/d\.signum\(\) <= 0\) invalido\("importe"/)
  })

  it('los límites de la fecha son los mismos', () => {
    const num = (re: RegExp) => {
      const m = guiadoKotlin.match(re)
      expect(m, `no se encontró ${re}`).not.toBeNull()
      return m!.slice(1).map(Number)
    }
    expect(num(/MAXIMO_DE_MESES = (\d+)/)).toEqual([MAXIMO_DE_MESES])
    expect(num(/MAXIMO_DE_ANIO = (\d+)/)).toEqual([MAXIMO_DE_ANIO])
    expect(num(/entero\(f\["meses"\], "fecha\.meses", (\d+), MAXIMO_DE_MESES\)/)).toEqual([MINIMO_DE_MESES])
    expect(num(/entero\(f\["anio"\], "fecha\.anio", (\d+), MAXIMO_DE_ANIO\)/)).toEqual([MINIMO_DE_ANIO])
    expect(num(/entero\(f\["mes"\], "fecha\.mes", (\d+), (\d+)\)/)).toEqual([MES_MINIMO, MES_MAXIMO])
  })

  it('para una colección de importes, el cliente acepta exactamente lo que acepta el servidor', () => {
    const regla = new RegExp(`^${literal![1].replace(/\\\\/g, '\\')}$`)
    const servidor = (v: string) => regla.test(v) && Number(v) > 0 // implementación independiente: número mayor que cero
    const corpus = [
      '5000', '5000.00', '5000.5', '0.01', '0.1', '0.10', '1', '12', '123456789012', '123456789012.99', '999999999999.99',
      '0', '00', '0.0', '0.00', '000.00', '0000000000000', '1234567890123', '1234567890123.45', // 13 enteros
      '-5', '-0.01', '+5', '5,000', '5k', '5K', '$5', '5.', '.5', '5.123', '5..00', '1e3', '1E3', '0x10', 'abc', '5 000', '５０００', '٣', '5\n', 'NaN', 'Infinity',
    ]
    expect(corpus.length).toBeGreaterThanOrEqual(35)
    for (const v of corpus) {
      // El cliente recorta los espacios de los extremos antes de validar; el servidor no, por eso el corpus no los lleva (se prueba aparte).
      if (v !== v.trim()) continue
      expect(validarImporte(v).ok, `«${v}»`).toBe(servidor(v))
    }
  })

  it('el cliente recorta los espacios de los extremos y envía el valor ya recortado, así el servidor nunca ve espacios', () => {
    const v = validarImporte('  5000.50  ')
    expect(v).toEqual({ ok: true, importe: '5000.50' })
    const s = validarEntradaGuiada(entrada({ importe: '  5000.50  ' }))
    expect(s.ok && s.solicitud.opcion === 'SIMULAR_GASTO' && s.solicitud.importe).toBe('5000.50')
  })
})

// ---- importe ------------------------------------------------------------------------------------------------------------------------------------------------------------------

describe('validación del importe', () => {
  it('motivos: vacío, formato y cero', () => {
    for (const t of ['', '   ']) expect(validarImporte(t)).toEqual({ ok: false, motivo: 'VACIO' })
    for (const t of ['-5', '+5', '5,000', '5k', '$5', '1e3', '5.', '.5', '5.123', 'abc', '1234567890123']) expect(validarImporte(t), t).toEqual({ ok: false, motivo: 'FORMATO' })
    for (const t of ['0', '0.0', '0.00', '000.00']) expect(validarImporte(t), t).toEqual({ ok: false, motivo: 'CERO' })
  })

  it('12 enteros y 2 decimales valen; 13 enteros o 3 decimales no', () => {
    expect(validarImporte('999999999999.99').ok).toBe(true)
    expect(validarImporte('1234567890123').ok).toBe(false)
    expect(validarImporte('1.234').ok).toBe(false)
    expect(validarImporte('0.01').ok).toBe(true)
  })
})

// ---- fecha y formulario -------------------------------------------------------------------------------------------------------------------------------------------------------

describe('enteros', () => {
  it('solo dígitos dentro del rango', () => {
    expect(entero('0', 0, 9999)).toBe(0)
    expect(entero(' 12 ', 0, 9999)).toBe(12)
    expect(entero('9999', 0, 9999)).toBe(9999)
    for (const t of ['10000', '-1', '-0', '+0', '1.5', '1e2', '', 'a', '+1', '123456']) expect(entero(t, 0, 9999), t).toBeNull()
    expect(entero('0', 1, 12)).toBeNull()
    expect(entero('13', 1, 12)).toBeNull()
  })
})

describe('el formulario arma la solicitud exacta que espera el teléfono', () => {
  it('simular con meses', () => {
    expect(validarEntradaGuiada(entrada())).toEqual({ ok: true, solicitud: { opcion: 'SIMULAR_GASTO', importe: '5000.00', fecha: { meses: 4 } } })
  })

  it('simular con un mes concreto', () => {
    const v = validarEntradaGuiada(entrada({ modoFecha: 'CALENDARIO', anio: '2027', mes: '3' }))
    expect(v).toEqual({ ok: true, solicitud: { opcion: 'SIMULAR_GASTO', importe: '5000.00', fecha: { anio: 2027, mes: 3 } } })
  })

  it('resolver una fecha no lleva importe, aunque haya algo escrito en ese campo', () => {
    const v = validarEntradaGuiada(entrada({ opcion: 'RESOLVER_FECHA', importe: 'basura', meses: '0' }))
    expect(v).toEqual({ ok: true, solicitud: { opcion: 'RESOLVER_FECHA', fecha: { meses: 0 } } })
    expect(v.ok && 'importe' in v.solicitud).toBe(false)
  })

  it('los límites válidos se aceptan', () => {
    for (const meses of ['0', '9999']) expect(validarEntradaGuiada(entrada({ meses })).ok).toBe(true)
    for (const [anio, mes] of [['1', '1'], ['9999', '12']]) expect(validarEntradaGuiada(entrada({ modoFecha: 'CALENDARIO', anio, mes })).ok).toBe(true)
  })

  it('cada error es por campo y con un texto fijo', () => {
    const a = validarEntradaGuiada(entrada({ importe: '', meses: '' }))
    expect(a).toEqual({ ok: false, errores: { importe: TEXTOS_GUIADO.importeVacio, fecha: TEXTOS_GUIADO.mesesInvalido } })
    expect(validarEntradaGuiada(entrada({ importe: '0' }))).toEqual({ ok: false, errores: { importe: TEXTOS_GUIADO.importeCero } })
    expect(validarEntradaGuiada(entrada({ importe: '5,000' }))).toEqual({ ok: false, errores: { importe: TEXTOS_GUIADO.importeFormato } })
    expect(validarEntradaGuiada(entrada({ meses: '10000' }))).toEqual({ ok: false, errores: { fecha: TEXTOS_GUIADO.mesesInvalido } })
    expect(validarEntradaGuiada(entrada({ modoFecha: 'CALENDARIO', anio: '0', mes: '3' }))).toEqual({ ok: false, errores: { fecha: TEXTOS_GUIADO.anioInvalido } })
    expect(validarEntradaGuiada(entrada({ modoFecha: 'CALENDARIO', anio: '2027', mes: '13' }))).toEqual({ ok: false, errores: { fecha: TEXTOS_GUIADO.mesInvalido } })
    expect(validarEntradaGuiada(entrada({ modoFecha: 'CALENDARIO', anio: '2027', mes: '' }))).toEqual({ ok: false, errores: { fecha: TEXTOS_GUIADO.mesInvalido } })
  })

  it('resolver una fecha no valida el importe', () => {
    expect(validarEntradaGuiada(entrada({ opcion: 'RESOLVER_FECHA', importe: '' })).ok).toBe(true)
  })
})

// ---- (4) los mensajes no repiten lo escrito ----------------------------------------------------------------------------------------------------------------------------

describe('privacidad: ni los errores ni la consola ven el importe escrito', () => {
  it('ningún texto de error contiene lo que se escribió', () => {
    const escrito = { importe: '9876543210987', meses: '77777', anio: '88888', mes: '99' }
    const casos: EntradaGuiada[] = [
      entrada({ importe: escrito.importe, meses: escrito.meses }),
      entrada({ importe: '98765.4321', modoFecha: 'CALENDARIO', anio: escrito.anio, mes: escrito.mes }),
      entrada({ importe: '-98765.43', meses: escrito.meses }),
    ]
    for (const c of casos) {
      const v = validarEntradaGuiada(c)
      expect(v.ok).toBe(false)
      if (!v.ok) {
        const texto = JSON.stringify(v.errores)
        for (const secreto of ['9876543210987', '98765', '77777', '88888']) expect(texto, secreto).not.toContain(secreto)
      }
    }
    for (const t of Object.values(TEXTOS_GUIADO)) expect(t).not.toMatch(/\d{5,}/)
  })

  it('un error de la consulta devuelve solo un código, nunca un mensaje que pueda repetir el importe', async () => {
    const consola = (['log', 'info', 'warn', 'error', 'debug'] as const).map((m) => vi.spyOn(console, m).mockImplementation(() => undefined))
    try {
      const conMensaje = await consultarGuiado(entrada({ importe: '98765.43' }), async () => {
        throw new Error('fallo con el importe 98765.43')
      })
      const deLaApi = await consultarGuiado(entrada({ importe: '98765.43' }), async () => {
        throw new ApiError(400, 'CUERPO_INVALIDO', 'el importe 98765.43 no vale')
      })
      expect(conMensaje).toMatchObject({ tipo: 'ERROR', codigo: 'DESCONOCIDO' })
      expect(deLaApi).toMatchObject({ tipo: 'ERROR', codigo: 'CUERPO_INVALIDO' })
      // El resultado de error no lleva el mensaje original (solo el código); la descripción es lo que la pantalla ya muestra en la conversación.
      expect(JSON.stringify({ ...conMensaje, descripcion: undefined })).not.toContain('fallo con el importe')
      expect(JSON.stringify({ ...deLaApi, descripcion: undefined })).not.toContain('no vale')
      for (const e of consola) expect(e).not.toHaveBeenCalled()
    } finally {
      consola.forEach((e) => e.mockRestore())
    }
  })
})

// ---- cómo se muestra la pregunta -----------------------------------------------------------------------------------------------------------------------------------------

describe('descripción de la pregunta en la conversación', () => {
  const s = (x: SolicitudGuiada) => descripcionDeSolicitud(x)
  it('dice qué se pidió', () => {
    expect(s({ opcion: 'SIMULAR_GASTO', importe: '5000.00', fecha: { meses: 4 } })).toBe('Simular un gasto de 5000.00 dentro de 4 meses')
    expect(s({ opcion: 'SIMULAR_GASTO', importe: '5000.00', fecha: { meses: 0 } })).toBe('Simular un gasto de 5000.00 este mes')
    expect(s({ opcion: 'SIMULAR_GASTO', importe: '5000.00', fecha: { meses: 1 } })).toBe('Simular un gasto de 5000.00 dentro de 1 mes')
    expect(s({ opcion: 'SIMULAR_GASTO', importe: '12.50', fecha: { anio: 2027, mes: 3 } })).toBe('Simular un gasto de 12.50 en marzo de 2027')
    expect(s({ opcion: 'RESOLVER_FECHA', fecha: { anio: 2026, mes: 12 } })).toBe('Resolver una fecha: en diciembre de 2026')
    expect(s({ opcion: 'RESOLVER_FECHA', fecha: { meses: 3 } })).toBe('Resolver una fecha: dentro de 3 meses')
  })
})

// ---- (5) los textos «usa el modo guiado» llevan a algo real ----------------------------------------------------------------------------------------------------------

describe('los textos que dicen «modo guiado» llevan a un control real', () => {
  const todos: AvisoChat[] = ['MENSAJE_RECHAZADO', 'CUOTA_CONSULTAS', 'CUOTA_FALLOS', 'SIN_RED', 'SESION', 'SERVICIO_NO_DISPONIBLE', 'RESPUESTA_INVALIDA', 'FALTA_FECHA', 'FUERA_DE_LISTA']
  // se cuentan solo los textos, no los comentarios del código (un comentario puede explicar el modo guiado sin ser un texto de la pantalla)
  const sinComentarios = (t: string) => t.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '')
  const menciones = (t: string) => (sinComentarios(t).match(/modo guiado/gi) ?? []).length

  it('el nombre en pantalla es el mismo que usan los textos', () => {
    expect(ETIQUETA_MODO_GUIADO.toLowerCase()).toBe('modo guiado')
  })

  // (bloque 4.6) cada función de AvisosProvisionales.kt produce un aviso del chat; el límite de uso comparte aviso con el servicio no disponible
  const porFuncion: Record<string, AvisoChat> = {
    sesionVencida: 'SESION', sinConexion: 'SIN_RED', servicioNoDisponible: 'SERVICIO_NO_DISPONIBLE', limiteDeUso: 'SERVICIO_NO_DISPONIBLE',
    caracteresNoPermitidos: 'MENSAJE_RECHAZADO',
  }

  it('exactamente los avisos cuyo texto lo menciona ofrecen el botón (7 menciones en Kotlin, 6 avisos)', () => {
    const enKotlin = menciones(avisosKotlin) + menciones(plantillasKotlin)
    expect(menciones(avisosKotlin), 'AvisosProvisionales: sesión vencida, sin conexión, servicio no disponible y límite de uso').toBe(4)
    expect(menciones(plantillasKotlin), 'PlantillasDeRespuesta: cuota de consultas, cuota de fallos y respuesta inválida (la fecha que falta ofrece botones)').toBe(3)
    const remiten = todos.filter((a) => ofreceModoGuiado(a))
    expect(remiten.sort()).toEqual(['CUOTA_CONSULTAS', 'CUOTA_FALLOS', 'RESPUESTA_INVALIDA', 'SERVICIO_NO_DISPONIBLE', 'SESION', 'SIN_RED'])
    // textos de Kotlin que repiten un aviso que ya tiene otro texto: solo puede haber uno (servicioNoDisponible y limiteDeUso)
    const conBoton = Object.values(porFuncion).filter((a) => ofreceModoGuiado(a))
    const compartidos = conBoton.length - new Set(conBoton).size
    expect(compartidos).toBe(1)
    expect(remiten.length).toBe(enKotlin - compartidos)
  })

  it('aviso por aviso: el texto de Kotlin de cada función menciona el modo guiado si y solo si ese aviso ofrece el botón', () => {
    // se separa el cuerpo de cada función y se mira su propio texto
    const cuerpos = avisosKotlin.split(/override fun /).slice(1)
    expect(cuerpos.length).toBe(Object.keys(porFuncion).length)
    for (const cuerpo of cuerpos) {
      const nombre = cuerpo.match(/^(\w+)\(\)/)![1]
      expect(porFuncion[nombre], `función sin aviso asignado: ${nombre}`).toBeDefined()
      expect(menciones(cuerpo) > 0, `${nombre}`).toBe(ofreceModoGuiado(porFuncion[nombre]))
    }
  })

  it('una respuesta normal, el mensaje rechazado y la ausencia de aviso no lo ofrecen', () => {
    expect(ofreceModoGuiado(null)).toBe(false)
    expect(ofreceModoGuiado('MENSAJE_RECHAZADO')).toBe(false)
  })
})

// ---- una consulta de punta a punta ---------------------------------------------------------------------------------------------------------------------------------------------

describe('consultarGuiado', () => {
  it('una entrada inválida no llama a nadie', async () => {
    const consulta = vi.fn(async (_s: SolicitudGuiada) => res)
    const r = await consultarGuiado(entrada({ importe: '-1' }), consulta)
    expect(r).toEqual({ tipo: 'INVALIDO', errores: { importe: TEXTOS_GUIADO.importeFormato } })
    expect(consulta).not.toHaveBeenCalled()
  })

  it('una entrada válida llama con la solicitud exacta y devuelve la respuesta con su descripción', async () => {
    const consulta = vi.fn(async (_s: SolicitudGuiada) => res)
    const r = await consultarGuiado(entrada(), consulta)
    expect(consulta).toHaveBeenCalledTimes(1)
    expect(consulta).toHaveBeenCalledWith({ opcion: 'SIMULAR_GASTO', importe: '5000.00', fecha: { meses: 4 } })
    expect(r).toEqual({ tipo: 'RESPUESTA', resultado: res, descripcion: 'Simular un gasto de 5000.00 dentro de 4 meses' })
  })

  it('un error del teléfono es un error con su código y no se propaga', async () => {
    const r = await consultarGuiado(entrada(), async () => {
      throw new ApiError(500, 'ERROR_INTERNO', 'x')
    })
    expect(r).toMatchObject({ tipo: 'ERROR', codigo: 'ERROR_INTERNO' })
  })
})

describe('¿cabe un gasto?', () => {
  const v = (extra: Partial<EntradaGuiada>) => validarEntradaGuiada(entrada({ opcion: 'VIABILIDAD_GASTO', ...extra }))

  it('el costo es opcional: vacío no se envía; escrito, se valida como al simular', () => {
    expect(v({ importe: '  ' })).toEqual({ ok: true, solicitud: { opcion: 'VIABILIDAD_GASTO', fecha: { meses: 4 } } })
    expect(v({ importe: ' 5000.50 ' })).toEqual({ ok: true, solicitud: { opcion: 'VIABILIDAD_GASTO', importe: '5000.50', fecha: { meses: 4 } } })
    expect(v({ importe: '0' })).toEqual({ ok: false, errores: { importe: TEXTOS_GUIADO.importeCero } })
    expect(v({ importe: '5,000' })).toEqual({ ok: false, errores: { importe: TEXTOS_GUIADO.importeFormato } })
  })

  it('la pregunta se describe con o sin costo', () => {
    expect(descripcionDeSolicitud({ opcion: 'VIABILIDAD_GASTO', fecha: { meses: 1 } })).toBe('¿Cuánto hay disponible dentro de 1 mes?')
    expect(descripcionDeSolicitud({ opcion: 'VIABILIDAD_GASTO', importe: '5000', fecha: { anio: 2027, mes: 1 } })).toBe('¿Cabe un gasto de 5000 en enero de 2027?')
  })

  it('indicar el costo conserva el mes ya resuelto, de calendario', () => {
    const e = { ...entrada({ importe: '' }), ...entradaParaElCosto({ anio: 2027, mes: 1 }) }
    expect(validarEntradaGuiada({ ...e, importe: '5000' })).toEqual({ ok: true, solicitud: { opcion: 'VIABILIDAD_GASTO', importe: '5000', fecha: { anio: 2027, mes: 1 } } })
  })

  it('«Otro importe» no saca de «¿Cabe un gasto?»; elegir otra cosa sí', () => {
    const e = entrada({ opcion: 'VIABILIDAD_GASTO' })
    expect(conSugerencia(e, { opcion: 'SIMULAR_GASTO', importe: '' })).toMatchObject({ opcion: 'VIABILIDAD_GASTO', importe: '' })
    expect(conSugerencia(e, { opcion: 'SIMULAR_GASTO', importe: '', modoFecha: 'MESES', meses: '1' }).opcion).toBe('SIMULAR_GASTO')
    expect(conSugerencia(entrada({ opcion: 'RESOLVER_FECHA' }), { opcion: 'SIMULAR_GASTO', importe: '' }).opcion).toBe('SIMULAR_GASTO')
  })
})
