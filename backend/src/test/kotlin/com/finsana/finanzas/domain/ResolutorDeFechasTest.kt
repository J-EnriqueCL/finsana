package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ResolutorDeFechasTest {

    private val mazatlan = ZoneId.of("America/Mazatlan")

    /** Reloj fijo en la instante dada; la zona del reloj es UTC a propósito: el resolutor no debe usarla. */
    private fun resolutor(instante: String) = ResolutorDeFechas(Clock.fixed(Instant.parse(instante), ZoneOffset.UTC), mazatlan)

    private val hoy29Nov = "2026-11-29T20:00:00Z"

    private fun resuelta(r: ResultadoFecha) = assertIs<ResultadoFecha.Resuelta>(r).fecha
    private fun motivo(r: ResultadoFecha) = assertIs<ResultadoFecha.NoResuelta>(r).motivo

    @Test
    fun `dos meses son meses de calendario desde hoy y no sesenta dias`() {
        val f = resuelta(resolutor(hoy29Nov).resolver(EnMeses(2)))
        assertEquals(YearMonth.of(2027, 1), f.mes)
        assertEquals(2, f.mesesDesdeHoy)
        assertEquals(LocalDate.of(2026, 11, 29), f.hoy)
    }

    @Test
    fun `cero meses es el mes en curso`() {
        val f = resuelta(resolutor(hoy29Nov).resolver(EnMeses(0)))
        assertEquals(YearMonth.of(2026, 11), f.mes)
        assertEquals(0, f.mesesDesdeHoy)
    }

    @Test
    fun `el dia de negocio sigue la zona de Mazatlan y no UTC`() {
        // 03:00 UTC del 1 de diciembre son las 20:00 del 30 de noviembre en Mazatlán (UTC-7).
        val f = resuelta(resolutor("2026-12-01T03:00:00Z").resolver(EnMeses(0)))
        assertEquals(LocalDate.of(2026, 11, 30), f.hoy)
        assertEquals(YearMonth.of(2026, 11), f.mes)
    }

    @Test
    fun `el fin de mes no desborda`() {
        val f = resuelta(resolutor("2027-01-31T18:00:00Z").resolver(EnMeses(1)))
        assertEquals(YearMonth.of(2027, 2), f.mes)
        assertEquals(1, f.mesesDesdeHoy)
    }

    @Test
    fun `cruza el cambio de anio y el anio bisiesto`() {
        assertEquals(YearMonth.of(2028, 2), resuelta(resolutor("2027-12-15T18:00:00Z").resolver(EnMeses(2))).mes)
        assertEquals(29, resuelta(resolutor("2027-12-15T18:00:00Z").resolver(EnMeses(2))).mes.lengthOfMonth())
    }

    @Test
    fun `horizonte de 24 meses se acepta y 25 se rechaza`() {
        val r = resolutor(hoy29Nov)
        assertEquals(24, resuelta(r.resolver(EnMeses(24))).mesesDesdeHoy)
        assertEquals(YearMonth.of(2028, 11), resuelta(r.resolver(EnMeses(24))).mes)
        assertEquals(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE, motivo(r.resolver(EnMeses(25))))
        assertEquals(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE, motivo(r.resolver(EnMeses(Int.MAX_VALUE))))
    }

    @Test
    fun `meses negativos y meses pasados se rechazan`() {
        val r = resolutor(hoy29Nov)
        assertEquals(MotivoFechaNoResuelta.MES_PASADO, motivo(r.resolver(EnMeses(-1))))
        assertEquals(MotivoFechaNoResuelta.MES_PASADO, motivo(r.resolver(MesCalendario(2026, 10))))
        assertEquals(MotivoFechaNoResuelta.MES_PASADO, motivo(r.resolver(MesCalendario(2025, 12))))
    }

    @Test
    fun `un mes de calendario concreto se resuelve contra hoy`() {
        val r = resolutor(hoy29Nov)
        assertEquals(0, resuelta(r.resolver(MesCalendario(2026, 11))).mesesDesdeHoy)
        assertEquals(3, resuelta(r.resolver(MesCalendario(2027, 2))).mesesDesdeHoy)
        assertEquals(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE, motivo(r.resolver(MesCalendario(2028, 12))))
    }

    @Test
    fun `un mes que no existe es invalido`() {
        val r = resolutor(hoy29Nov)
        assertEquals(MotivoFechaNoResuelta.MES_INVALIDO, motivo(r.resolver(MesCalendario(2027, 13))))
        assertEquals(MotivoFechaNoResuelta.MES_INVALIDO, motivo(r.resolver(MesCalendario(2027, 0))))
        assertEquals(MotivoFechaNoResuelta.MES_INVALIDO, motivo(r.resolver(MesCalendario(0, 5))))
    }

    @Test
    fun `el aviso fuerte aparece solo despues de dos meses`() {
        val r = resolutor(hoy29Nov)
        assertFalse(resuelta(r.resolver(EnMeses(0))).avisoFuerte)
        assertFalse(resuelta(r.resolver(EnMeses(2))).avisoFuerte)
        assertTrue(resuelta(r.resolver(EnMeses(3))).avisoFuerte)
        assertTrue(resuelta(r.resolver(EnMeses(24))).avisoFuerte)
    }
}
