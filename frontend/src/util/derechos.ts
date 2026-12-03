import type { EstadoDerecho, FaseCompra, MotivoDerecho } from '../api/derechos'

/*
 * Textos y reglas de «Mi acceso» (alcance B, S9). TEXTOS PROVISIONALES, pero claros y honestos. Reglas de redacción que no cambian:
 *  - lo ya creado (ver, editar, exportar) NUNCA depende de tener acceso, ni de la red, ni de Google;
 *  - la renovación es acceso continuo a análisis nuevos, actualizaciones y soporte: JAMÁS un requisito para conservar o exportar los datos;
 *  - no se prometen plazos ni funciones que no existan; el precio lo muestra Google Play.
 */

export const GARANTIA_DE_DATOS =
  'Tus datos son tuyos y están solo en este teléfono. Ver, editar y exportar lo que ya registraste y analizaste funciona siempre: con o sin acceso, con o sin conexión.'

export const QUE_INCLUYE_LA_COMPRA =
  'La compra inicial incluye 12 meses de acceso para crear análisis nuevos, contados desde el día de la compra. Registrar movimientos, consultar y exportar tus datos es gratis y no depende de esto.'

export const PROMESA_DE_RENOVACION =
  'La renovación anual (opcional) da acceso continuo a análisis nuevos, actualizaciones y soporte por correo con respuesta en días hábiles. Nunca es necesaria para conservar, ver, editar ni exportar los datos que ya creaste.'

export const BORRAR_CUENTA_QUE_HACE =
  'Elimina tu cuenta de FinSana y tu acceso en nuestro servicio. No cancela tu renovación de Google Play: si tienes una, se cancela aparte desde Google Play, en «Pagos y suscripciones».'

export const BORRAR_CUENTA_TUS_DATOS =
  'Tus datos financieros están solo en este teléfono. Por omisión se conservan: podrás exportarlos. Solo se borran si tú lo eliges aquí.'

export const BORRAR_CUENTA_RESTAURAR =
  'Si ya compraste, tu compra sigue siendo tuya: con una cuenta nueva podrás usar «Restaurar mis compras» sin pagar otra vez.'

export const BORRAR_CUENTA_ADVERTENCIA_DATOS =
  'Se borrarán de este teléfono tus movimientos, deudas, activos, pasivos, periodos y análisis. No se puede deshacer. Si no los exportaste, se perderán.'

export const CUENTA_BORRADA = 'Tu cuenta se eliminó y se está cerrando tu sesión.'

export const NOTA_DE_PRECIO = 'El precio y la moneda los muestra Google Play al comprar.'

export const NOTA_DE_RESTAURAR =
  'Si ya compraste (por ejemplo, en otro teléfono o después de reinstalar), se recupera con tu cuenta: no se cobra otra vez.'

/** Días enteros que faltan hasta [hasta] (redondeando hacia arriba), o `null` si no hay fecha. */
export function diasRestantes(hasta: string | null, ahora: Date): number | null {
  if (!hasta) return null
  const t = Date.parse(hasta)
  if (!Number.isFinite(t)) return null
  return Math.ceil((t - ahora.getTime()) / 86_400_000)
}

export type NivelDeCaducidad = 30 | 7 | 1

export interface AvisoDeCaducidad {
  nivel: NivelDeCaducidad
  dias: number
  texto: string
}

/**
 * Aviso previo a la caducidad (30, 7 y 1 día). Solo con acceso vigente y fecha conocida. El nivel sube a medida que se acerca la fecha; nunca promete que algo se
 * pierda: solo dice que dejará de poder crear análisis nuevos.
 */
export function avisoDeCaducidad(e: Pick<EstadoDerecho, 'vigente' | 'vigenteHasta'>, ahora: Date): AvisoDeCaducidad | null {
  if (!e.vigente) return null
  const dias = diasRestantes(e.vigenteHasta, ahora)
  if (dias === null || dias < 1 || dias > 30) return null
  const nivel: NivelDeCaducidad = dias <= 1 ? 1 : dias <= 7 ? 7 : 30
  const cuando = dias === 1 ? 'vence mañana' : `vence en ${dias} días`
  const resto = 'Después podrás seguir viendo, editando y exportando todo; solo dejarás de poder crear análisis nuevos hasta renovar.'
  return { nivel, dias, texto: `Tu acceso para crear análisis nuevos ${cuando}. ${resto}` }
}

export interface TextoDeEstado {
  titulo: string
  detalle: string
  tono: 'ok' | 'info' | 'alerta'
}

const FECHA = new Intl.DateTimeFormat('es-MX', { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'America/Mazatlan' })
export const mostrarFechaDeAcceso = (iso: string | null) => (iso && Number.isFinite(Date.parse(iso)) ? FECHA.format(new Date(iso)) : '—')

/** Qué decir del estado del acceso. */
export function textoDeEstado(e: Pick<EstadoDerecho, 'vigente' | 'motivo' | 'vigenteHasta' | 'fuente'>): TextoDeEstado {
  const hasta = mostrarFechaDeAcceso(e.vigenteHasta)
  if (e.vigente) {
    const origen = e.fuente === 'SUSCRIPCION' ? 'por tu renovación anual' : 'por tu compra inicial'
    return { titulo: 'Tienes acceso para crear análisis nuevos', detalle: `Vigente hasta el ${hasta}, ${origen}.`, tono: 'ok' }
  }
  const porMotivo: Record<MotivoDerecho, TextoDeEstado> = {
    VIGENTE: { titulo: 'Tienes acceso para crear análisis nuevos', detalle: `Vigente hasta el ${hasta}.`, tono: 'ok' },
    SIN_DERECHO: { titulo: 'Aún no tienes acceso para crear análisis nuevos', detalle: 'Puedes registrar, consultar y exportar tus datos sin costo. Para crear análisis nuevos necesitas acceso.', tono: 'info' },
    VENCIDO: { titulo: 'Tu acceso para crear análisis nuevos venció', detalle: `Venció el ${hasta}. Tus datos y tus análisis guardados siguen disponibles; para crear análisis nuevos puedes renovar.`, tono: 'alerta' },
    SIN_CONFIRMAR: { titulo: 'Falta confirmar tu acceso', detalle: 'Conéctate a internet para confirmarlo. Mientras tanto no puedes crear análisis nuevos, pero todo lo demás sigue igual.', tono: 'alerta' },
    REEMBOLSADO: { titulo: 'Tu compra fue reembolsada', detalle: 'Ya no tienes acceso para crear análisis nuevos. Tus datos y tus análisis guardados siguen disponibles y puedes exportarlos.', tono: 'alerta' },
    SUSPENDIDO: { titulo: 'Tu renovación está suspendida', detalle: 'Google Play suspendió la renovación (por ejemplo, por un pago pendiente). Resuélvelo en Google Play para recuperar el acceso; tus datos no cambian.', tono: 'alerta' },
    EN_REVISION: { titulo: 'Tu compra está en revisión', detalle: 'Google Play está revisando un cargo de tu compra. Mientras tanto no puedes crear análisis nuevos. Tus datos y tus análisis guardados siguen disponibles y puedes exportarlos.', tono: 'alerta' },
    RELOJ_ATRASADO: { titulo: 'La hora del teléfono no coincide', detalle: 'Revisa la fecha y la hora del teléfono y conéctate a internet para confirmar tu acceso.', tono: 'alerta' },
  }
  return porMotivo[e.motivo]
}

const ERRORES: Record<string, string> = {
  FIRMA_INVALIDA: 'No pudimos comprobar que la compra viene de Google Play, así que no se aplicó. Si pagaste, escríbenos a soporte.',
  CUENTA_NO_COINCIDE: 'Esa compra se hizo para otra cuenta de FinSana, así que no se puede aplicar a esta.',
  COMPRA_DE_OTRA_CUENTA: 'Esa compra ya está asociada a otra cuenta de FinSana. Una compra solo sirve para una cuenta.',
  COMPRA_NO_ENCONTRADA: 'Google Play no encontró esa compra.',
  PLAY_NO_DISPONIBLE: 'Google Play no está disponible en este momento. Inténtalo de nuevo más tarde.',
  ERROR_DE_PLAY: 'Google Play informó un problema. No se te cobró nada desde FinSana; inténtalo de nuevo.',
  SIN_CONEXION: 'No hay conexión con Google Play ni con el servicio. Inténtalo de nuevo cuando tengas internet.',
  YA_COMPRADO: 'Google Play dice que ya compraste esto. Usa «Restaurar mis compras».',
  SIN_PANTALLA: 'No se pudo abrir el pago. Vuelve a intentarlo.',
  COMPRA_EN_CURSO: 'Ya hay una compra en curso.',
}

export interface MensajeDeCompra {
  tono: 'ok' | 'info' | 'alerta'
  texto: string
}

/** Qué decir del estado de la compra en curso o de la última. `null` si no hay nada que decir. */
export function mensajeDeCompra(fase: FaseCompra, codigo: string | null): MensajeDeCompra | null {
  switch (fase) {
    case 'INACTIVO':
      return codigo === 'SIN_COMPRAS' ? { tono: 'info', texto: 'No encontramos compras para restaurar en esta cuenta.' } : null
    case 'ESPERANDO_PLAY':
      return { tono: 'info', texto: 'Esperando a Google Play…' }
    case 'VERIFICANDO':
      return { tono: 'info', texto: 'Comprobando tu compra…' }
    case 'COMPLETADA':
      return { tono: 'ok', texto: codigo === 'RESTAURADA' ? 'Listo: recuperamos tu acceso.' : 'Listo: tu compra quedó confirmada.' }
    case 'PROVISIONAL':
      return { tono: 'info', texto: 'Tu compra está registrada en Google Play. Aún no pudimos confirmarla con nuestro servicio: tienes acceso mientras tanto y se confirmará sola cuando haya conexión.' }
    case 'PENDIENTE':
      return { tono: 'info', texto: 'Tu pago está pendiente. No tienes acceso hasta que Google Play lo confirme; no hace falta repetir la compra.' }
    case 'CANCELADA':
      return { tono: 'info', texto: 'Cancelaste la compra. No se hizo ningún cobro.' }
    case 'RECHAZADA':
    case 'ERROR':
      return { tono: 'alerta', texto: ERRORES[codigo ?? ''] ?? 'No se pudo completar. No se aplicó nada; inténtalo de nuevo.' }
  }
}

export const precioDe = (e: Pick<EstadoDerecho, 'productos'>, tipo: 'COMPRA_INICIAL' | 'SUSCRIPCION') => e.productos.find((p) => p.tipo === tipo)?.precio ?? null
