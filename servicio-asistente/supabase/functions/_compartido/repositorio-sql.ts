// Cuotas sobre SQL. El ejecutor se INYECTA: en la funcion es la conexion directa de Supabase (SUPABASE_DB_URL, con el rol de servidor, que ignora RLS); en
// las pruebas, una base PostgreSQL real en memoria con la misma migracion. Solo guarda lo que dice la migracion: identificador ofuscado, dia y dos contadores.

import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from './cuotas.ts'
import type { Cuotas, Reserva } from './cuotas.ts'

export type EjecutorSql = (texto: string, parametros: unknown[]) => Promise<Array<Record<string, any>>>

/** Los contadores de dias anteriores a este numero de dias se borran (solo sirven para el dia en curso). */
export const DIAS_QUE_SE_CONSERVAN = 7

export class RepositorioSql implements Cuotas {
  readonly sql: EjecutorSql

  constructor(sql: EjecutorSql) {
    this.sql = sql
  }

  async reservar(idOfuscado: string, dia: string): Promise<Reserva> {
    const nueva = await this.sql(
      'insert into public.cuota_asistente (id_ofuscado, dia) values ($1, $2) on conflict (id_ofuscado, dia) do nothing returning dia',
      [idOfuscado, dia],
    )
    // Al abrir un dia nuevo se limpian los contadores viejos: asi la tabla no crece sin limite.
    if (nueva.length > 0) await this.sql('delete from public.cuota_asistente where dia < ($1::date - $2::int)', [dia, DIAS_QUE_SE_CONSERVAN])

    // Atomico: la condicion y el incremento van en una sola sentencia; dos peticiones a la vez no pueden pasar de la cuota.
    const r = await this.sql(
      `update public.cuota_asistente set consultas = consultas + 1
       where id_ofuscado = $1 and dia = $2 and consultas < $3 and fallos < $4 returning consultas, fallos`,
      [idOfuscado, dia, CONSULTAS_POR_DIA, FALLOS_POR_DIA],
    )
    if (r.length > 0) return { estado: 'RESERVADA', consultas: Number(r[0].consultas), fallos: Number(r[0].fallos) }

    const f = (await this.sql('select consultas, fallos from public.cuota_asistente where id_ofuscado = $1 and dia = $2', [idOfuscado, dia]))[0]
    return f && Number(f.fallos) >= FALLOS_POR_DIA ? { estado: 'FALLOS_AGOTADOS' } : { estado: 'CONSULTAS_AGOTADAS' }
  }

  async devolverConsulta(idOfuscado: string, dia: string): Promise<void> {
    await this.sql('update public.cuota_asistente set consultas = greatest(consultas - 1, 0) where id_ofuscado = $1 and dia = $2', [idOfuscado, dia])
  }

  async registrarFallo(idOfuscado: string, dia: string): Promise<void> {
    await this.sql(
      `update public.cuota_asistente set consultas = greatest(consultas - 1, 0), fallos = least(fallos + 1, $3)
       where id_ofuscado = $1 and dia = $2`,
      [idOfuscado, dia, FALLOS_POR_DIA],
    )
  }
}
