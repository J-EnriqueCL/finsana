package com.finsana.app.datos

import android.content.ContentValues
import android.database.Cursor
import com.finsana.finanzas.domain.DatosPerfil
import com.finsana.finanzas.domain.EnfoqueFinanciero
import com.finsana.finanzas.domain.NivelExplicacion
import com.finsana.finanzas.domain.PerfilFinanciero
import com.finsana.finanzas.domain.PerfilRepositorio
import com.finsana.finanzas.domain.VistaPreferida
import java.time.Instant

/**
 * Perfil financiero sobre SQLite. La clave es el propio usuario: no existe una búsqueda por un identificador ajeno. El reemplazo
 * conserva `creado_en` y renueva `actualizado_en`. Sin fila = comportamiento actual de la app (nunca se crea una por omisión).
 */
class PerfilRepositorioSqlite(private val almacen: Almacen) : PerfilRepositorio {

    private val columnas =
        "usuario_id, enfoque, vista, explicacion, mod_gastos, mod_deudas, mod_reserva, mod_inversiones, mod_analisis, creado_en, actualizado_en"

    private fun fila(c: Cursor) = PerfilFinanciero(
        c.getLong(0),
        DatosPerfil(
            EnfoqueFinanciero.valueOf(c.getString(1)),
            VistaPreferida.valueOf(c.getString(2)),
            NivelExplicacion.valueOf(c.getString(3)),
            c.getInt(4) == 1, c.getInt(5) == 1, c.getInt(6) == 1, c.getInt(7) == 1, c.getInt(8) == 1,
        ),
        Formatos.leerInstante(c.getString(9)),
        Formatos.leerInstante(c.getString(10)),
    )

    override fun buscar(usuarioId: Long): PerfilFinanciero? =
        almacen.consultar("SELECT $columnas FROM perfil_financiero WHERE usuario_id = ?", usuarioId.toString(), mapa = ::fila).firstOrNull()

    override fun guardar(usuarioId: Long, datos: DatosPerfil, ahora: Instant): PerfilFinanciero {
        val instante = Formatos.instante(ahora)
        val valores = ContentValues().apply {
            put("enfoque", datos.enfoque.name)
            put("vista", datos.vista.name)
            put("explicacion", datos.explicacion.name)
            put("mod_gastos", if (datos.gastos) 1 else 0)
            put("mod_deudas", if (datos.deudas) 1 else 0)
            put("mod_reserva", if (datos.reserva) 1 else 0)
            put("mod_inversiones", if (datos.inversiones) 1 else 0)
            put("mod_analisis", if (datos.analisis) 1 else 0)
            put("actualizado_en", instante)
        }
        val actualizadas = almacen.bd.update("perfil_financiero", valores, "usuario_id = ?", arrayOf(usuarioId.toString()))
        if (actualizadas == 0) {
            valores.put("usuario_id", usuarioId)
            valores.put("creado_en", instante)
            almacen.bd.insertOrThrow("perfil_financiero", null, valores)
        }
        return checkNotNull(buscar(usuarioId)) { "El perfil recién guardado no se encuentra" }
    }
}
