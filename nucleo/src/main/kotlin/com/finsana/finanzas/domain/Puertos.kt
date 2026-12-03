package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/*
 * Puertos de persistencia del módulo. Toda operación sobre un recurso recibe el `usuarioId` propietario:
 * no existe una consulta por identificador a secas.
 */

interface MovimientoRepositorio {
    fun guardar(usuarioId: Long, datos: DatosMovimiento, ahora: Instant): Movimiento

    /** `null` si no existe o es de otro usuario. */
    fun buscar(usuarioId: Long, id: Long): Movimiento?

    /** `null` si no existe o es de otro usuario. */
    fun reemplazar(usuarioId: Long, id: Long, datos: DatosMovimiento, ahora: Instant): Movimiento?

    /** `false` si no existe o es de otro usuario. */
    fun eliminar(usuarioId: Long, id: Long): Boolean

    /** Orden: fecha descendente, luego id descendente. `pagina` empieza en 0. */
    fun listar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int, tamano: Int): Pagina<Movimiento>

    /** Totales por tipo y categoría con `desde <= fecha < hastaExclusivo`. */
    fun totales(usuarioId: Long, desde: LocalDate, hastaExclusivo: LocalDate): List<TotalMovimientos>

    /** Totales por tipo y categoría de TODO el conjunto que cumple el filtro (sin paginar). */
    fun totalesFiltrados(usuarioId: Long, filtro: FiltroMovimientos): List<TotalMovimientos>
}

interface PeriodoRepositorio {
    /** Devuelve la cabecera del mes (creándola abierta si no existe) con un bloqueo de escritura hasta el fin de la transacción. */
    fun obtenerOCrearBloqueado(usuarioId: Long, mes: YearMonth, ahora: Instant): Periodo

    /** Como [obtenerOCrearBloqueado] pero sin crear; `null` si no existe. */
    fun buscarBloqueado(usuarioId: Long, mes: YearMonth): Periodo?

    fun buscar(usuarioId: Long, mes: YearMonth): Periodo?

    /** Estado de los meses que tengan cabecera; los que no aparecen en el mapa no están confirmados. */
    fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo>

    fun guardarEstado(periodo: Periodo, estado: EstadoPeriodo, cerradoEn: Instant?, ahora: Instant): Periodo
}

interface SaldoPeriodoRepositorio {
    /** Acceso indirecto: se resuelve por usuario y mes a través de la cabecera. */
    fun buscar(usuarioId: Long, mes: YearMonth): SaldoPeriodo?

    fun guardar(periodo: Periodo, declaracion: DeclaracionSaldos, ahora: Instant): SaldoPeriodo

    /** Marca los saldos del periodo (si existen) como pendientes de reconfirmar. No los borra. */
    fun marcarReconfirmacion(periodo: Periodo)
}

interface PosicionPatrimonialRepositorio {
    /** Posición con los datos vivos actuales. */
    fun actual(usuarioId: Long): PosicionActual
}

interface DeudaRepositorio {
    fun buscar(usuarioId: Long, id: Long): Deuda?

    /** Orden estable: nombre y luego id. `activa = null` devuelve todas. */
    fun listar(usuarioId: Long, activa: Boolean?): List<Deuda>

    fun crear(usuarioId: Long, datos: DatosDeuda, ahora: Instant): Deuda

    /** `null` si no existe o es de otro usuario. No cambia el propietario ni el saldo. */
    fun editar(usuarioId: Long, id: Long, edicion: EdicionDeuda, ahora: Instant): Deuda?

    /** `false` si no existe o es de otro usuario. */
    fun actualizarSaldo(usuarioId: Long, id: Long, nuevoSaldo: BigDecimal, ahora: Instant): Boolean
}

interface ActivoRepositorio {
    fun buscar(usuarioId: Long, id: Long): Activo?

    /** Orden estable: nombre y luego id. */
    fun listar(usuarioId: Long): List<Activo>

    fun crear(usuarioId: Long, datos: DatosActivo, ahora: Instant): Activo

    /** `null` si no existe o es de otro usuario. No cambia el propietario ni el tipo. */
    fun editar(usuarioId: Long, id: Long, edicion: EdicionActivo, ahora: Instant): Activo?

    /** `false` si no existe o es de otro usuario. */
    fun eliminar(usuarioId: Long, id: Long): Boolean

    /** `false` si no existe o es de otro usuario. */
    fun definirReservaEmergencia(usuarioId: Long, id: Long, esReserva: Boolean, ahora: Instant): Boolean
}

interface PasivoRepositorio {
    fun buscar(usuarioId: Long, id: Long): Pasivo?

    /** Orden estable: nombre y luego id. */
    fun listar(usuarioId: Long): List<Pasivo>

    fun crear(usuarioId: Long, datos: DatosPasivo, ahora: Instant): Pasivo

    /** `null` si no existe o es de otro usuario. No cambia el propietario. */
    fun editar(usuarioId: Long, id: Long, datos: DatosPasivo, ahora: Instant): Pasivo?

    /** `false` si no existe o es de otro usuario. */
    fun eliminar(usuarioId: Long, id: Long): Boolean
}
