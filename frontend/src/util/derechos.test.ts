import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { EstadoDerecho, FaseCompra, MotivoDerecho } from '../api/derechos'
import { compraEnCurso, consultarSiHayCapacidad } from '../api/derechos'
import { AvisoDeDerecho, AvisoDeDerechoVista } from '../components/AvisoDeDerecho'
import { AvisosDeAcceso, AvisosDeAccesoVista } from '../components/AvisosDeAcceso'
import { MasVista } from '../pages/Mas'
import { BorrarCuentaVista, MiAcceso, MiAccesoVista } from '../pages/MiAcceso'
import {
  BORRAR_CUENTA_ADVERTENCIA_DATOS, BORRAR_CUENTA_QUE_HACE, BORRAR_CUENTA_RESTAURAR, CUENTA_BORRADA, GARANTIA_DE_DATOS, PROMESA_DE_RENOVACION, QUE_INCLUYE_LA_COMPRA, avisoDeCaducidad, diasRestantes, mensajeDeCompra, precioDe, textoDeEstado,
} from './derechos'

const AHORA = new Date('2026-11-18T12:00:00Z')
const enDias = (n: number) => new Date(AHORA.getTime() + n * 86_400_000).toISOString()
const estado = (c: Partial<EstadoDerecho> = {}): EstadoDerecho => ({
  vigente: false, motivo: 'SIN_DERECHO', vigenteHasta: null, fuente: null, ultimaConfirmacion: null, requiereConfirmar: false,
  compra: { fase: 'INACTIVO', codigo: null }, productos: [{ tipo: 'COMPRA_INICIAL', precio: 'MX$ 199' }, { tipo: 'SUSCRIPCION', precio: 'MX$ 99' }], ofertaPendiente: false, ...c,
})
const html = (e: React.ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
const nada = () => undefined

describe('derechos: textos y reglas', () => {
  it('los días restantes se redondean hacia arriba y sin fecha no hay cuenta', () => {
    expect(diasRestantes(enDias(30), AHORA)).toBe(30)
    expect(diasRestantes(new Date(AHORA.getTime() + 3_600_000).toISOString(), AHORA)).toBe(1)
    expect(diasRestantes(null, AHORA)).toBeNull()
    expect(diasRestantes('no es fecha', AHORA)).toBeNull()
  })

  it('el aviso de caducidad aparece a 30, 7 y 1 día, con su nivel, y no antes ni después', () => {
    const v = (n: number) => avisoDeCaducidad({ vigente: true, vigenteHasta: enDias(n) }, AHORA)
    expect(v(31)).toBeNull()
    expect(v(30)?.nivel).toBe(30)
    expect(v(8)?.nivel).toBe(30)
    expect(v(7)?.nivel).toBe(7)
    expect(v(2)?.nivel).toBe(7)
    expect(v(1)?.nivel).toBe(1)
    expect(v(1)?.texto).toContain('vence mañana')
    expect(v(5)?.texto).toContain('vence en 5 días')
    expect(v(0)).toBeNull()
    expect(v(-3)).toBeNull()
  })

  it('sin acceso vigente o sin fecha no hay aviso de caducidad', () => {
    expect(avisoDeCaducidad({ vigente: false, vigenteHasta: enDias(5) }, AHORA)).toBeNull()
    expect(avisoDeCaducidad({ vigente: true, vigenteHasta: null }, AHORA)).toBeNull()
  })

  it('el aviso de caducidad nunca promete perder datos: dice que se podrá seguir viendo, editando y exportando', () => {
    const t = avisoDeCaducidad({ vigente: true, vigenteHasta: enDias(3) }, AHORA)!.texto
    expect(t).toContain('seguir viendo, editando y exportando')
    expect(t).not.toMatch(/perder|borrar|eliminar|bloque/i)
  })

  it('cada motivo del derecho tiene un texto propio y honesto, y ninguno amenaza los datos', () => {
    const motivos: MotivoDerecho[] = ['VIGENTE', 'SIN_DERECHO', 'VENCIDO', 'SIN_CONFIRMAR', 'REEMBOLSADO', 'SUSPENDIDO', 'RELOJ_ATRASADO', 'EN_REVISION']
    const titulos = new Set<string>()
    for (const motivo of motivos) {
      const t = textoDeEstado({ vigente: false, motivo, vigenteHasta: enDias(-10), fuente: null })
      titulos.add(t.titulo)
      expect(t.detalle).not.toMatch(/perder|borrar|eliminar|bloquead/i)
    }
    expect(titulos.size).toBe(motivos.length) // cada motivo tiene su propio título
    expect(textoDeEstado({ vigente: true, motivo: 'VIGENTE', vigenteHasta: enDias(100), fuente: 'COMPRA_INICIAL' }).detalle).toContain('por tu compra inicial')
    expect(textoDeEstado({ vigente: true, motivo: 'VIGENTE', vigenteHasta: enDias(100), fuente: 'SUSCRIPCION' }).detalle).toContain('por tu renovación anual')
  })

  it('«en revisión» dice que no hay acceso para análisis nuevos y que los datos siguen disponibles y exportables, sin amenazar nada', () => {
    const t = textoDeEstado({ vigente: false, motivo: 'EN_REVISION', vigenteHasta: enDias(100), fuente: null })
    expect(t.titulo).toBe('Tu compra está en revisión')
    expect(t.tono).toBe('alerta')
    expect(t.detalle).toContain('no puedes crear análisis nuevos')
    expect(t.detalle).toContain('siguen disponibles')
    expect(t.detalle).toContain('exportarlos')
    expect(t.detalle).not.toMatch(/perder|borrar|eliminar|bloquead|@|http/i)
  })

  it('las promesas comunican la renovación como acceso continuo y nunca como requisito para conservar o exportar', () => {
    expect(PROMESA_DE_RENOVACION).toContain('acceso continuo a análisis nuevos, actualizaciones y soporte')
    expect(PROMESA_DE_RENOVACION).toContain('Nunca es necesaria para conservar, ver, editar ni exportar')
    expect(GARANTIA_DE_DATOS).toContain('con o sin acceso, con o sin conexión')
    expect(QUE_INCLUYE_LA_COMPRA).toContain('12 meses')
    for (const t of [PROMESA_DE_RENOVACION, GARANTIA_DE_DATOS, QUE_INCLUYE_LA_COMPRA]) expect(t).not.toMatch(/@|\bhttp|\d{3} ?\d{3}/)
  })

  it('cada fase de la compra tiene su mensaje, y pendiente y provisional se explican sin prometer lo que no hay', () => {
    const fases: FaseCompra[] = ['ESPERANDO_PLAY', 'VERIFICANDO', 'COMPLETADA', 'PROVISIONAL', 'PENDIENTE', 'CANCELADA', 'RECHAZADA', 'ERROR']
    for (const f of fases) expect(mensajeDeCompra(f, null), f).not.toBeNull()
    expect(mensajeDeCompra('INACTIVO', null)).toBeNull()
    expect(mensajeDeCompra('INACTIVO', 'SIN_COMPRAS')?.texto).toContain('No encontramos compras')
    expect(mensajeDeCompra('PENDIENTE', null)?.texto).toContain('No tienes acceso hasta que Google Play lo confirme')
    expect(mensajeDeCompra('PROVISIONAL', null)?.texto).toContain('se confirmará sola')
    expect(mensajeDeCompra('CANCELADA', null)?.texto).toContain('No se hizo ningún cobro')
  })

  it('cada rechazo conocido se explica y uno desconocido recibe un mensaje general que no inventa causas', () => {
    expect(mensajeDeCompra('RECHAZADA', 'COMPRA_DE_OTRA_CUENTA')?.texto).toContain('solo sirve para una cuenta')
    expect(mensajeDeCompra('RECHAZADA', 'FIRMA_INVALIDA')?.texto).toContain('no se aplicó')
    expect(mensajeDeCompra('RECHAZADA', 'CUENTA_NO_COINCIDE')?.texto).toContain('otra cuenta')
    expect(mensajeDeCompra('ERROR', 'SIN_CONEXION')?.texto).toContain('internet')
    expect(mensajeDeCompra('ERROR', 'CODIGO_NUEVO')?.texto).toContain('No se aplicó nada')
    expect(mensajeDeCompra('RECHAZADA', 'a@b.c')?.texto).not.toContain('a@b.c')
  })

  it('el precio sale de Google Play o falta, y la compra en curso se reconoce', () => {
    expect(precioDe(estado(), 'COMPRA_INICIAL')).toBe('MX$ 199')
    expect(precioDe(estado({ productos: [] }), 'SUSCRIPCION')).toBeNull()
    expect(compraEnCurso('ESPERANDO_PLAY') && compraEnCurso('VERIFICANDO')).toBe(true)
    expect(compraEnCurso('COMPLETADA') || compraEnCurso('INACTIVO')).toBe(false)
  })
})

describe('Mi acceso', () => {
  const vista = (e: EstadoDerecho, ocupado = false) => html(createElement(MiAccesoVista, { estado: e, ahora: AHORA, ocupado, alComprar: nada, alRestaurar: nada, alBorrarCuenta: nada }))

  it('muestra la garantía de los datos, la compra, la renovación y la restauración', () => {
    const h = vista(estado())
    expect(h).toContain('Mi acceso')
    expect(h).toContain(GARANTIA_DE_DATOS)
    expect(h).toContain('data-accion="comprar"')
    expect(h).toContain('data-accion="renovar"')
    expect(h).toContain('data-accion="restaurar"')
    expect(h).toContain('acceso continuo a análisis nuevos, actualizaciones y soporte')
    expect(h).toContain('href="/respaldo"')
  })

  it('muestra los precios de Google Play, o dice que los muestra Google Play', () => {
    expect(vista(estado())).toContain('Precio: MX$ 199.')
    expect(vista(estado())).toContain('Precio: MX$ 99 al año.')
    expect(vista(estado({ productos: [] }))).toContain('El precio y la moneda los muestra Google Play al comprar.')
  })

  it('con acceso vigente no ofrece comprar otra vez y avisa de la caducidad cercana', () => {
    const h = vista(estado({ vigente: true, motivo: 'VIGENTE', vigenteHasta: enDias(5), fuente: 'COMPRA_INICIAL' }))
    expect(h).toContain('Tienes acceso para crear análisis nuevos')
    expect(h).toMatch(/<button[^>]*disabled=""[^>]*data-accion="comprar"/) // «Comprar» deshabilitado con acceso vigente
    expect(vista(estado())).not.toMatch(/<button[^>]*disabled=""[^>]*data-accion="comprar"/) // y habilitado sin acceso
    expect(h).toContain('data-caducidad="7"')
    expect(h).toContain('Ya tienes acceso vigente')
  })

  it('mientras Google Play trabaja los botones se deshabilitan y se explica el estado', () => {
    const h = vista(estado({ compra: { fase: 'ESPERANDO_PLAY', codigo: null } }))
    expect(h.match(/disabled/g)?.length).toBeGreaterThanOrEqual(3)
    expect(h).toContain('Esperando a Google Play')
  })

  it('sin acceso explica el motivo y nunca amenaza los datos', () => {
    const h = vista(estado({ motivo: 'VENCIDO', vigenteHasta: enDias(-3) }))
    expect(h).toContain('Tu acceso para crear análisis nuevos venció')
    expect(h).toContain('siguen disponibles')
  })

  it('sin la capacidad, el componente contenedor no pinta nada con datos de la red (solo carga)', () => {
    vi.stubGlobal('window', {})
    expect(html(createElement(MiAcceso))).not.toContain('data-mi-acceso')
    vi.unstubAllGlobals()
  })
})

describe('avisos de acceso (Inicio y Analizar)', () => {
  afterEach(() => vi.unstubAllGlobals())
  const avisos = (e: EstadoDerecho) => html(createElement(AvisosDeAccesoVista, { estado: e, ahora: AHORA, alPosponer: nada }))

  it('la oferta aparece cuando toca, dice que lo demás es gratis y se puede posponer', () => {
    const h = avisos(estado({ ofertaPendiente: true }))
    expect(h).toContain('data-oferta-acceso')
    expect(h).toContain('gratis y siempre lo será')
    expect(h).toContain('12 meses')
    expect(h).toContain('href="/mi-acceso"')
    expect(h).toContain('data-posponer-oferta')
    expect(h).toContain('Ahora no')
  })

  it('sin oferta pendiente ni caducidad cercana no hay ningún aviso', () => {
    expect(avisos(estado())).toBe('')
    expect(avisos(estado({ vigente: true, motivo: 'VIGENTE', vigenteHasta: enDias(200) }))).toBe('')
  })

  it('con la caducidad cerca se avisa con su nivel', () => {
    expect(avisos(estado({ vigente: true, motivo: 'VIGENTE', vigenteHasta: enDias(1) }))).toContain('data-caducidad-acceso="1"')
    expect(avisos(estado({ vigente: true, motivo: 'VIGENTE', vigenteHasta: enDias(20) }))).toContain('data-caducidad-acceso="30"')
  })

  it('el asistente de Analizar avisa sin bloquear cuando no hay acceso vigente, y calla si lo hay', () => {
    const sin = html(createElement(AvisoDeDerechoVista, { estado: { vigente: false, motivo: 'SIN_DERECHO', vigenteHasta: null, fuente: null } }))
    expect(sin).toContain('data-sin-derecho="SIN_DERECHO"')
    expect(sin).toContain('Puedes seguir registrando, cerrando el mes y declarando tus saldos')
    expect(sin).toContain('href="/mi-acceso"')
    expect(sin).not.toContain('disabled')
    expect(html(createElement(AvisoDeDerechoVista, { estado: { vigente: true, motivo: 'VIGENTE', vigenteHasta: enDias(90), fuente: 'COMPRA_INICIAL' } }))).toBe('')
  })

  it('sin capacidad no se consulta a nadie y con ella se consulta una vez', async () => {
    let llamadas = 0
    const consulta = async () => { llamadas++; return estado() }
    expect(await consultarSiHayCapacidad(false, consulta)).toBeNull()
    expect(llamadas).toBe(0)
    expect((await consultarSiHayCapacidad(true, consulta))?.vigente).toBe(false)
    expect(llamadas).toBe(1)
  })

  it('SIN la capacidad todo queda inactivo: no se pinta nada', () => {
    vi.stubGlobal('window', {})
    expect(html(createElement(AvisosDeAcceso))).toBe('')
    expect(html(createElement(AvisoDeDerecho))).toBe('')
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false, exportacion: true } }) // la de `prueba` o sin `derechos`
    expect(html(createElement(AvisosDeAcceso))).toBe('')
    expect(html(createElement(AvisoDeDerecho))).toBe('')
  })

  it('«Más» ofrece «Mi acceso» solo con la capacidad derechos', () => {
    const con = html(createElement(MasVista, { perfil: null, conCapacidad: true, conDerechos: true }))
    const sin = html(createElement(MasVista, { perfil: null, conCapacidad: true }))
    expect(con).toContain('href="/mi-acceso"')
    expect(con).toContain('Mi acceso')
    expect(sin).not.toContain('/mi-acceso')
    expect(html(createElement(MasVista, { perfil: null, conCapacidad: false }))).not.toContain('/mi-acceso')
  })
})

describe('Borrar mi cuenta (criterio 20)', () => {
  const borrar = (c: Partial<Parameters<typeof BorrarCuentaVista>[0]> = {}) =>
    html(createElement(BorrarCuentaVista, { confirmando: false, borrarDatos: false, ocupado: false, borrada: false, alPedir: nada, alCancelar: nada, alElegir: nada, alConfirmar: nada, ...c }))

  /** La etiqueta de una de las dos opciones (sin depender del orden de los atributos). */
  const opcion = (h: string, cual: string) => h.match(new RegExp('<input[^>]*data-datos="' + cual + '"[^>]*>'))?.[0] ?? ''

  it('«Mi acceso» ofrece borrar la cuenta y avisa de que la suscripción de Google Play se cancela aparte', () => {
    const h = html(createElement(MiAccesoVista, { estado: estado(), ahora: AHORA, ocupado: false, alComprar: nada, alRestaurar: nada, alBorrarCuenta: nada }))
    expect(h).toContain('data-borrar-cuenta')
    expect(h).toContain('data-accion="borrar-cuenta"')
    expect(h).toContain(BORRAR_CUENTA_QUE_HACE)
    expect(BORRAR_CUENTA_QUE_HACE).toContain('No cancela tu renovación de Google Play')
    expect(BORRAR_CUENTA_QUE_HACE).toContain('se cancela aparte')
    expect(h).toContain(BORRAR_CUENTA_RESTAURAR)
  })

  it('el primer paso solo pide borrar: no hay confirmación ni se ofrece borrar nada todavía', () => {
    const h = borrar()
    expect(h).toContain('data-accion="borrar-cuenta"')
    expect(h).not.toContain('data-accion="confirmar-borrado"')
    expect(h).not.toContain('data-confirmar-borrado')
  })

  it('la confirmación explícita pide elegir qué pasa con los datos, y por omisión se CONSERVAN', () => {
    const h = borrar({ confirmando: true })
    expect(h).toContain('data-accion="confirmar-borrado"')
    expect(h).toContain('data-accion="cancelar-borrado"')
    expect(h).toMatch(/data-datos="conservar"/)
    expect(opcion(h, 'conservar')).toContain('checked=""')
    expect(opcion(h, 'borrar')).not.toContain('checked=""')
    expect(h).not.toContain('data-advertencia-datos')
    expect(h).not.toContain(BORRAR_CUENTA_ADVERTENCIA_DATOS)
  })

  it('elegir borrar los datos locales lo advierte con claridad (no se puede deshacer)', () => {
    const h = borrar({ confirmando: true, borrarDatos: true })
    expect(opcion(h, 'borrar')).toContain('checked=""')
    expect(opcion(h, 'conservar')).not.toContain('checked=""')
    expect(h).toContain('data-advertencia-datos')
    expect(BORRAR_CUENTA_ADVERTENCIA_DATOS).toContain('No se puede deshacer')
  })

  it('mientras trabaja se deshabilita, y al terminar solo dice que la cuenta se eliminó', () => {
    expect(borrar({ confirmando: true, ocupado: true })).toMatch(/<fieldset[^>]*disabled=""/)
    expect(borrar({ ocupado: true })).toMatch(/<button[^>]*disabled=""[^>]*data-accion="borrar-cuenta"/)
    const h = borrar({ confirmando: true, borrada: true })
    expect(h).toContain(CUENTA_BORRADA)
    expect(h).not.toContain('data-accion="confirmar-borrado"')
    expect(h).not.toContain('data-accion="borrar-cuenta"')
  })

  it('ningún texto del borrado condiciona la exportación ni lo ya creado a nada', () => {
    const h = borrar({ confirmando: true })
    expect(h).toContain('podrás exportarlos')
    expect(h).not.toMatch(/necesari[oa] para (conservar|exportar)/i)
  })
})
