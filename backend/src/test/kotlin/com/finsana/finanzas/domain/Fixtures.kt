package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** Utilidades compartidas por las pruebas unitarias de dominio. */
object Fixtures {
    val ZONA: ZoneId = ZoneId.of("America/Mazatlan")

    /** Reloj fijo en la zona de negocio (UTC-7, sin horario de verano). */
    fun reloj(instanteUtc: String): Clock = Clock.fixed(Instant.parse(instanteUtc), ZONA)

    /** 2026-11-03 12:00 en Mazatlán. Octubre 2026 ya terminó; noviembre sigue en curso. */
    const val MEDIODIA_3_NOV_2026 = "2026-11-03T19:00:00Z"

    fun bd(valor: String) = BigDecimal(valor)

    fun periodo(
        mes: YearMonth,
        estado: EstadoPeriodo = EstadoPeriodo.ABIERTO,
        id: Long = 10,
        usuarioId: Long = 1,
    ) = Periodo(id, usuarioId, mes, estado, if (estado == EstadoPeriodo.CERRADO) Instant.parse("2026-11-01T00:00:00Z") else null)

    fun posicion(
        totales: String = "100000",
        liquidos: String = "10000",
        inversiones: String = "5000",
        reserva: String = "7200",
        saldoDeudas: String = "20000",
        pasivos: String = "5000",
        cuotas: String = "900",
    ) = PosicionPatrimonial(bd(totales), bd(liquidos), bd(inversiones), bd(reserva), bd(saldoDeudas), bd(pasivos), bd(cuotas))
}
