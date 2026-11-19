// Repositorio del servicio sobre SQL. El ejecutor se INYECTA: en las funciones es la conexion directa de Supabase (SUPABASE_DB_URL, con el rol de servidor, que
// ignora RLS); en las pruebas, una base PostgreSQL real en memoria con la misma migracion. Solo guarda lo que dice la migracion: identificador ofuscado,
// estado, vencimiento, huella del token y, mientras un contracargo se revisa, los identificadores de pedido de Google.

import type { CompraRegistrada, Derecho, Repositorio } from './servicio.ts'

export type EjecutorSql = (texto: string, parametros: unknown[]) => Promise<Array<Record<string, any>>>

const iso = (v: unknown): string | null => (v === null || v === undefined ? null : new Date(v as string | Date).toISOString())

export class RepositorioSql implements Repositorio {
  readonly sql: EjecutorSql

  constructor(sql: EjecutorSql) {
    this.sql = sql
  }

  async derecho(id: string): Promise<Derecho | null> {
    const f = (await this.sql('select * from public.derechos where id_ofuscado = $1', [id]))[0]
    return f
      ? {
          idOfuscado: f.id_ofuscado, compraEn: iso(f.compra_en), compraReembolsada: f.compra_reembolsada === true,
          suscripcionEstado: f.suscripcion_estado ?? null, suscripcionHasta: iso(f.suscripcion_hasta), ultimaConfirmacion: iso(f.ultima_confirmacion)!,
          enRevisionDesde: iso(f.en_revision_desde), pedidosEnRevision: String(f.pedidos_en_revision ?? '').split(',').filter((p) => p.length > 0),
        }
      : null
  }

  async guardarDerecho(d: Derecho): Promise<void> {
    await this.sql(
      `insert into public.derechos (id_ofuscado, compra_en, compra_reembolsada, suscripcion_estado, suscripcion_hasta, ultima_confirmacion, en_revision_desde, pedidos_en_revision, actualizado_en)
       values ($1, $2, $3, $4, $5, $6, $7, $8, now())
       on conflict (id_ofuscado) do update set compra_en = excluded.compra_en, compra_reembolsada = excluded.compra_reembolsada,
         suscripcion_estado = excluded.suscripcion_estado, suscripcion_hasta = excluded.suscripcion_hasta,
         ultima_confirmacion = excluded.ultima_confirmacion, en_revision_desde = excluded.en_revision_desde,
         pedidos_en_revision = excluded.pedidos_en_revision, actualizado_en = now()`,
      [d.idOfuscado, d.compraEn, d.compraReembolsada, d.suscripcionEstado, d.suscripcionHasta, d.ultimaConfirmacion, d.enRevisionDesde, d.pedidosEnRevision.join(',')],
    )
  }

  async registrarCompra(huella: string, c: CompraRegistrada): Promise<'NUEVA' | 'MISMA' | 'OTRA_CUENTA'> {
    const nueva = await this.sql(
      'insert into public.compras (huella_token, id_ofuscado, tipo, producto) values ($1, $2, $3, $4) on conflict (huella_token) do nothing returning huella_token',
      [huella, c.idOfuscado, c.tipo, c.producto],
    )
    if (nueva.length > 0) return 'NUEVA'
    const existente = (await this.sql('select id_ofuscado from public.compras where huella_token = $1', [huella]))[0]
    return existente?.id_ofuscado === c.idOfuscado ? 'MISMA' : 'OTRA_CUENTA'
  }

  async compraPorHuella(huella: string): Promise<CompraRegistrada | null> {
    const f = (await this.sql('select id_ofuscado, tipo, producto from public.compras where huella_token = $1', [huella]))[0]
    return f ? { idOfuscado: f.id_ofuscado, tipo: f.tipo, producto: f.producto } : null
  }

  async registrarMensaje(idMensaje: string): Promise<boolean> {
    return (await this.sql('insert into public.notificaciones_google (id_mensaje) values ($1) on conflict (id_mensaje) do nothing returning id_mensaje', [idMensaje])).length > 0
  }

  async olvidarMensaje(idMensaje: string): Promise<void> {
    await this.sql('delete from public.notificaciones_google where id_mensaje = $1', [idMensaje])
  }

  async borrarCuenta(id: string): Promise<void> {
    await this.sql('delete from public.derechos where id_ofuscado = $1', [id]) // las compras caen en cascada
  }
}
