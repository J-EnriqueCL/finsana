package com.finsana.app.datos

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.Movimiento
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.Pagina
import com.finsana.finanzas.domain.Periodo
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.SaldoPeriodoRepositorio
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.finanzas.domain.TotalMovimientos
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/*
 * Repositorios SQLite de movimientos, periodos y saldos. Mismas reglas que los de patrimonio (propietario siempre, importes como
 * texto, sumas en BigDecimal), más:
 * - Los totales NO usan `SUM()` de SQLite (convertiría a coma flotante): se leen los importes como texto y se suman con BigDecimal.
 * - Las fechas son texto ISO, así que `fecha >= ? AND fecha < ?` y el orden por fecha son correctos sin convertir.
 * - `obtenerOCrearBloqueado` no bloquea nada: crea la cabecera con `INSERT OR IGNORE` y la lee. La exclusión la da la transacción
 *   inmediata del hilo de datos (ver TransaccionesLocales). Solo se usa dentro de escrituras; una lectura que la llamara fallaría
 *   (la lectura es de solo lectura), no se ignoraría en silencio.
 */

private fun Cursor.texto(i: Int): String = getString(i)

private fun Cursor.textoONulo(i: Int): String? = if (isNull(i)) null else getString(i)

// ------------------------------------------------------------------------------------------------------ movimientos

class MovimientoRepositorioSqlite(private val almacen: Almacen) : MovimientoRepositorio {

    private val columnas = "id, usuario_id, tipo, categoria, deuda_id, monto, fecha, concepto, creado_en, actualizado_en"

    private fun fila(c: Cursor) = Movimiento(
        id = c.getLong(0),
        usuarioId = c.getLong(1),
        datos = DatosMovimiento(
            tipo = TipoMovimiento.valueOf(c.texto(2)),
            monto = Formatos.leerDecimal(c.texto(5)),
            fecha = Formatos.leerFecha(c.texto(6)),
            categoria = c.textoONulo(3)?.let { CategoriaMovimiento.valueOf(it) },
            deudaId = if (c.isNull(4)) null else c.getLong(4),
            concepto = c.textoONulo(7),
        ),
        creadoEn = Formatos.leerInstante(c.texto(8)),
        actualizadoEn = Formatos.leerInstante(c.texto(9)),
    )

    private fun valores(datos: DatosMovimiento) = ContentValues().apply {
        put("tipo", datos.tipo.name)
        put("categoria", datos.categoria?.name)
        val deuda = datos.deudaId // copia local: no hay smart cast sobre propiedades de clases de otro módulo
        if (deuda == null) putNull("deuda_id") else put("deuda_id", deuda)
        put("monto", Formatos.decimal(datos.monto))
        put("fecha", Formatos.fecha(datos.fecha))
        put("concepto", datos.concepto)
    }

    override fun guardar(usuarioId: Long, datos: DatosMovimiento, ahora: Instant): Movimiento {
        val instante = Formatos.instante(ahora)
        val v = valores(datos).apply {
            put("usuario_id", usuarioId)
            put("creado_en", instante)
            put("actualizado_en", instante)
        }
        val id = almacen.bd.insertOrThrow("movimiento", null, v)
        return checkNotNull(buscar(usuarioId, id)) { "El movimiento recién creado no se encuentra" }
    }

    override fun buscar(usuarioId: Long, id: Long): Movimiento? =
        almacen.consultar("SELECT $columnas FROM movimiento WHERE id = ? AND usuario_id = ?", id.toString(), usuarioId.toString(), mapa = ::fila).firstOrNull()

    override fun reemplazar(usuarioId: Long, id: Long, datos: DatosMovimiento, ahora: Instant): Movimiento? {
        // El propietario no se toca: solo cambian los datos del movimiento.
        val v = valores(datos).apply { put("actualizado_en", Formatos.instante(ahora)) }
        if (almacen.bd.update("movimiento", v, "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) == 0) return null
        return buscar(usuarioId, id)
    }

    override fun eliminar(usuarioId: Long, id: Long): Boolean =
        almacen.bd.delete("movimiento", "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) > 0

    /** Condiciones comunes del listado y de los totales filtrados: siempre incluyen al propietario. */
    private class Condiciones(val sql: String, val argumentos: Array<String>)

    private fun condiciones(usuarioId: Long, filtro: FiltroMovimientos): Condiciones {
        val partes = mutableListOf("usuario_id = ?")
        val args = mutableListOf(usuarioId.toString())
        filtro.mes?.let {
            partes += "fecha >= ?"
            args += Formatos.fecha(it.atDay(1))
            partes += "fecha < ?"
            args += Formatos.fecha(it.plusMonths(1).atDay(1))
        }
        filtro.tipo?.let { partes += "tipo = ?"; args += it.name }
        filtro.categoria?.let { partes += "categoria = ?"; args += it.name }
        return Condiciones(partes.joinToString(" AND "), args.toTypedArray())
    }

    override fun listar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int, tamano: Int): Pagina<Movimiento> {
        val c = condiciones(usuarioId, filtro)
        val total = almacen.consultar("SELECT COUNT(*) FROM movimiento WHERE ${c.sql}", *c.argumentos) { it.getLong(0) }.single()
        // LIMIT/OFFSET son enteros ya validados por el llamador; se escriben en la sentencia (no como parámetros de texto).
        require(pagina >= 0 && tamano >= 1) { "Paginación no válida" }
        val offset = pagina.toLong() * tamano
        val elementos = almacen.consultar(
            "SELECT $columnas FROM movimiento WHERE ${c.sql} ORDER BY fecha DESC, id DESC LIMIT $tamano OFFSET $offset",
            *c.argumentos, mapa = ::fila,
        )
        return Pagina(elementos, total, pagina, tamano)
    }

    private class FilaTotal(val tipo: TipoMovimiento, val categoria: CategoriaMovimiento?, val monto: BigDecimal)

    private fun agrupar(filas: List<FilaTotal>): List<TotalMovimientos> =
        filas.groupBy { it.tipo to it.categoria }.map { (clave, grupo) ->
            TotalMovimientos(clave.first, clave.second, grupo.fold(BigDecimal.ZERO) { a, f -> a + f.monto }, grupo.size.toLong())
        }

    private fun filasTotal(c: Cursor) =
        FilaTotal(TipoMovimiento.valueOf(c.texto(0)), c.textoONulo(1)?.let { CategoriaMovimiento.valueOf(it) }, Formatos.leerDecimal(c.texto(2)))

    override fun totales(usuarioId: Long, desde: LocalDate, hastaExclusivo: LocalDate): List<TotalMovimientos> = agrupar(
        almacen.consultar(
            "SELECT tipo, categoria, monto FROM movimiento WHERE usuario_id = ? AND fecha >= ? AND fecha < ?",
            usuarioId.toString(), Formatos.fecha(desde), Formatos.fecha(hastaExclusivo), mapa = ::filasTotal,
        ),
    )

    override fun totalesFiltrados(usuarioId: Long, filtro: FiltroMovimientos): List<TotalMovimientos> {
        val c = condiciones(usuarioId, filtro)
        return agrupar(almacen.consultar("SELECT tipo, categoria, monto FROM movimiento WHERE ${c.sql}", *c.argumentos, mapa = ::filasTotal))
    }
}

// ------------------------------------------------------------------------------------------------------ periodos

class PeriodoRepositorioSqlite(private val almacen: Almacen) : PeriodoRepositorio {

    private val columnas = "id, usuario_id, periodo, estado, cerrado_en"

    private fun fila(c: Cursor) = Periodo(
        id = c.getLong(0),
        usuarioId = c.getLong(1),
        mes = Formatos.leerMes(c.texto(2)),
        estado = EstadoPeriodo.valueOf(c.texto(3)),
        cerradoEn = c.textoONulo(4)?.let { Formatos.leerInstante(it) },
    )

    override fun obtenerOCrearBloqueado(usuarioId: Long, mes: YearMonth, ahora: Instant): Periodo {
        val instante = Formatos.instante(ahora)
        val v = ContentValues().apply {
            put("usuario_id", usuarioId)
            put("periodo", Formatos.mes(mes))
            put("estado", EstadoPeriodo.ABIERTO.name)
            putNull("cerrado_en")
            put("creado_en", instante)
            put("actualizado_en", instante)
        }
        // IGNORE: si la cabecera ya existe no cambia nada (ni el estado ni las fechas).
        almacen.bd.insertWithOnConflict("registro_mensual", null, v, SQLiteDatabase.CONFLICT_IGNORE)
        return checkNotNull(buscar(usuarioId, mes)) { "La cabecera del periodo $mes debería existir tras crearla" }
    }

    // Sin bloqueo de fila en SQLite: equivale a `buscar` (la exclusión la da la transacción).
    override fun buscarBloqueado(usuarioId: Long, mes: YearMonth): Periodo? = buscar(usuarioId, mes)

    override fun buscar(usuarioId: Long, mes: YearMonth): Periodo? =
        almacen.consultar("SELECT $columnas FROM registro_mensual WHERE usuario_id = ? AND periodo = ?", usuarioId.toString(), Formatos.mes(mes), mapa = ::fila).firstOrNull()

    override fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo> {
        if (meses.isEmpty()) return emptyMap()
        val lugares = meses.joinToString(",") { "?" }
        return almacen.consultar(
            "SELECT periodo, estado FROM registro_mensual WHERE usuario_id = ? AND periodo IN ($lugares)",
            usuarioId.toString(), *meses.map { Formatos.mes(it) }.toTypedArray(),
        ) { Formatos.leerMes(it.texto(0)) to EstadoPeriodo.valueOf(it.texto(1)) }.toMap()
    }

    override fun guardarEstado(periodo: Periodo, estado: EstadoPeriodo, cerradoEn: Instant?, ahora: Instant): Periodo {
        val v = ContentValues().apply {
            put("estado", estado.name)
            if (cerradoEn == null) putNull("cerrado_en") else put("cerrado_en", Formatos.instante(cerradoEn))
            put("actualizado_en", Formatos.instante(ahora))
        }
        val n = almacen.bd.update("registro_mensual", v, "id = ? AND usuario_id = ?", arrayOf(periodo.id.toString(), periodo.usuarioId.toString()))
        check(n == 1) { "La cabecera ${periodo.id} desapareció durante la transacción" }
        return checkNotNull(buscar(periodo.usuarioId, periodo.mes))
    }
}

// ------------------------------------------------------------------------------------------------------ saldos del periodo

class SaldoPeriodoRepositorioSqlite(private val almacen: Almacen) : SaldoPeriodoRepositorio {

    private val columnas = "s.registro_id, s.fecha_saldo, s.capturado_en, s.procedencia, s.requiere_reconfirmacion, s.activos_totales, " +
        "s.activos_liquidos, s.inversiones, s.reserva_emergencia, s.saldo_deudas, s.pasivos_registrados, s.cuotas_previstas, s.gasto_esencial_estimado"

    private fun fila(c: Cursor) = SaldoPeriodo(
        periodoId = c.getLong(0),
        fechaSaldo = Formatos.leerFecha(c.texto(1)),
        capturadoEn = Formatos.leerInstante(c.texto(2)),
        procedencia = ProcedenciaSaldos.valueOf(c.texto(3)),
        posicion = PosicionPatrimonial(
            activosTotales = Formatos.leerDecimal(c.texto(5)),
            activosLiquidos = Formatos.leerDecimal(c.texto(6)),
            inversiones = Formatos.leerDecimal(c.texto(7)),
            reservaEmergencia = Formatos.leerDecimal(c.texto(8)),
            saldoDeudas = Formatos.leerDecimal(c.texto(9)),
            pasivosRegistrados = Formatos.leerDecimal(c.texto(10)),
            cuotasPrevistas = Formatos.leerDecimal(c.texto(11)),
        ),
        gastoEsencialEstimado = c.textoONulo(12)?.let { Formatos.leerDecimal(it) },
        requiereReconfirmacion = c.getInt(4) != 0,
    )

    /** Acceso indirecto: por usuario y mes, a través de la cabecera. */
    override fun buscar(usuarioId: Long, mes: YearMonth): SaldoPeriodo? = almacen.consultar(
        "SELECT $columnas FROM saldo_periodo s JOIN registro_mensual r ON r.id = s.registro_id WHERE r.usuario_id = ? AND r.periodo = ?",
        usuarioId.toString(), Formatos.mes(mes), mapa = ::fila,
    ).firstOrNull()

    override fun guardar(periodo: Periodo, declaracion: DeclaracionSaldos, ahora: Instant): SaldoPeriodo {
        // `periodo` proviene de una consulta ya filtrada por propietario.
        val p = declaracion.posicion
        val v = ContentValues().apply {
            put("registro_id", periodo.id)
            put("fecha_saldo", Formatos.fecha(declaracion.fechaSaldo))
            put("capturado_en", Formatos.instante(ahora))
            put("procedencia", declaracion.procedencia.name)
            put("requiere_reconfirmacion", 0)
            put("activos_totales", Formatos.decimal(p.activosTotales))
            put("activos_liquidos", Formatos.decimal(p.activosLiquidos))
            put("inversiones", Formatos.decimal(p.inversiones))
            put("reserva_emergencia", Formatos.decimal(p.reservaEmergencia))
            put("saldo_deudas", Formatos.decimal(p.saldoDeudas))
            put("pasivos_registrados", Formatos.decimal(p.pasivosRegistrados))
            put("cuotas_previstas", Formatos.decimal(p.cuotasPrevistas))
            put("gasto_esencial_estimado", declaracion.gastoEsencialEstimado?.let { Formatos.decimal(it) })
        }
        almacen.bd.insertWithOnConflict("saldo_periodo", null, v, SQLiteDatabase.CONFLICT_REPLACE)
        return checkNotNull(buscar(periodo.usuarioId, periodo.mes)) { "Los saldos recién guardados no se encuentran" }
    }

    override fun marcarReconfirmacion(periodo: Periodo) {
        val v = ContentValues().apply { put("requiere_reconfirmacion", 1) }
        almacen.bd.update("saldo_periodo", v, "registro_id = ?", arrayOf(periodo.id.toString()))
    }
}
