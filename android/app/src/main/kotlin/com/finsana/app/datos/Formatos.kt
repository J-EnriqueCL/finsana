package com.finsana.app.datos

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoUnit

/**
 * Representación de valores en el almacenamiento local, sin pérdida:
 *
 * - **Dinero y ratios: texto decimal plano** ("1234.50"), NUNCA `REAL`/`double`. Las sumas se hacen en Kotlin con `BigDecimal`,
 *   no con `SUM()` de SQLite (que convertiría a coma flotante). La base además exige `typeof(...) = 'text'` y solo dígitos y punto.
 * - **Fechas: texto ISO** `YYYY-MM-DD` (ordenable). Meses: `YYYY-MM-01`.
 * - **Instantes: texto ISO-8601 UTC con SIEMPRE 6 decimales** (`2026-11-05T19:00:00.123456Z`, precisión de microsegundos como
 *   `timestamptz` de PostgreSQL), de modo que el orden alfabético es el cronológico.
 */
object Formatos {

    private val INSTANTE: DateTimeFormatter = DateTimeFormatterBuilder().appendInstant(6).toFormatter()

    /** Importe o ratio con exactamente 2 decimales (el dominio ya validó que no hay más de 2 significativos). */
    fun decimal(valor: BigDecimal): String = valor.setScale(2).toPlainString()

    /** Decimal con una escala fija (los puntajes originales del motor llevan 6 decimales). Rechaza una pérdida de precisión. */
    fun decimalFijo(valor: BigDecimal, escala: Int): String = valor.setScale(escala).toPlainString()

    fun leerDecimal(texto: String): BigDecimal = BigDecimal(texto)

    fun instante(i: Instant): String = INSTANTE.format(i.truncatedTo(ChronoUnit.MICROS))

    fun leerInstante(texto: String): Instant = Instant.parse(texto)

    fun fecha(f: LocalDate): String = f.toString()

    fun leerFecha(texto: String): LocalDate = LocalDate.parse(texto)

    fun mes(m: YearMonth): String = m.atDay(1).toString()

    fun leerMes(texto: String): YearMonth = YearMonth.from(LocalDate.parse(texto))
}
