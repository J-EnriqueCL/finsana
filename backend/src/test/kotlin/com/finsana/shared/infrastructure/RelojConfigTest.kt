package com.finsana.shared.infrastructure

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.DateTimeException
import java.time.ZoneId
import kotlin.test.assertEquals

class RelojConfigTest {

    private val config = RelojConfig()

    @Test
    fun `la zona inicial es America Mazatlan`() {
        assertEquals("America/Mazatlan", NegocioProperties().zonaHoraria)
        assertEquals(ZoneId.of("America/Mazatlan"), config.reloj(NegocioProperties()).zone)
    }

    @Test
    fun `la zona es configurable`() {
        val reloj = config.reloj(NegocioProperties(zonaHoraria = "America/Mexico_City"))

        assertEquals(ZoneId.of("America/Mexico_City"), reloj.zone)
    }

    @Test
    fun `una zona invalida hace fallar el arranque en lugar de usar otra en silencio`() {
        assertThrows<DateTimeException> { config.reloj(NegocioProperties(zonaHoraria = "Mar/Inventado")) }
    }
}
