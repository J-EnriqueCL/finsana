package com.finsana.app.derechos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** S3: el dominio de derechos es puro. Las reglas del documento, una por una. */
class DerechoTest {

    private val t0 = Instant.parse("2026-11-18T12:00:00Z")
    private fun dias(n: Long) = Duration.ofDays(n)

    private fun evaluar(datos: DatosDeDerecho, ahora: Instant) = EvaluadorDeDerecho.evaluar(datos, ahora)

    // ------------------------------------------------------------------------------------------------ compra inicial
    @Test
    fun `la compra inicial dura exactamente 365 dias desde la compra`() {
        val d = DatosDeDerecho(compra = CompraInicial(t0), ultimaConfirmacion = t0)
        assertEquals(t0.plus(dias(365)), CompraInicial(t0).vigenteHasta)
        // el último instante antes del vencimiento (confirmando a diario para aislar la fecha)
        val casiVencido = t0.plus(dias(365)).minusSeconds(1)
        assertTrue(evaluar(d.copy(ultimaConfirmacion = casiVencido), casiVencido).vigente)
        // en el instante exacto del vencimiento ya no, y sin gracia extra
        val vencido = t0.plus(dias(365))
        val r = evaluar(d.copy(ultimaConfirmacion = vencido), vencido)
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.VENCIDO, r.motivo)
        assertFalse(evaluar(d.copy(ultimaConfirmacion = vencido.plus(dias(1))), vencido.plus(dias(1))).vigente)
    }

    @Test
    fun `sin compra ni suscripcion no hay derecho`() {
        val r = evaluar(DatosDeDerecho.NINGUNO, t0)
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.SIN_DERECHO, r.motivo)
        assertNull(r.vigenteHasta)
        assertNull(r.fuente)
    }

    @Test
    fun `una compra vigente y confirmada da derecho y lo atribuye a la compra`() {
        val r = evaluar(DatosDeDerecho(CompraInicial(t0), null, t0), t0.plus(dias(2)))
        assertTrue(r.vigente)
        assertEquals(MotivoDeDerecho.VIGENTE, r.motivo)
        assertEquals(FuenteDeDerecho.COMPRA_INICIAL, r.fuente)
        assertEquals(t0.plus(dias(365)), r.vigenteHasta)
    }

    // ------------------------------------------------------------------------------------------------ gracia de 7 dias
    @Test
    fun `la confirmacion vale 7 dias exactos y despues hay que confirmar de nuevo`() {
        val d = DatosDeDerecho(CompraInicial(t0), null, t0)
        assertTrue(evaluar(d, t0.plus(dias(7))).vigente)
        val r = evaluar(d, t0.plus(dias(7)).plusSeconds(1))
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.SIN_CONFIRMAR, r.motivo)
        assertTrue(r.requiereConfirmar)
        // al confirmar de nuevo, vuelve al instante
        assertTrue(evaluar(d.copy(ultimaConfirmacion = t0.plus(dias(9))), t0.plus(dias(9))).vigente)
    }

    @Test
    fun `sin ninguna confirmacion un derecho vigente por fecha no se aplica`() {
        val r = evaluar(DatosDeDerecho(CompraInicial(t0), null, null), t0)
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.SIN_CONFIRMAR, r.motivo)
    }

    @Test
    fun `un reloj por detras de la ultima confirmacion se trata como sin confirmar`() {
        val d = DatosDeDerecho(CompraInicial(t0), null, t0.plus(dias(3)))
        val r = evaluar(d, t0.plus(dias(1)))
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.RELOJ_ATRASADO, r.motivo)
        assertTrue(r.requiereConfirmar)
    }

    @Test
    fun `vencido no tiene gracia extra aunque se haya confirmado hoy`() {
        val ahora = t0.plus(dias(400))
        val r = evaluar(DatosDeDerecho(CompraInicial(t0), null, ahora), ahora)
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.VENCIDO, r.motivo)
        assertFalse(r.requiereConfirmar)
    }

    // ------------------------------------------------------------------------------------------------ suscripcion
    @Test
    fun `una suscripcion vale hasta la fecha que informe Google`() {
        val hasta = t0.plus(dias(100))
        val d = DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.ACTIVA, hasta), t0)
        val r = evaluar(d, t0.plus(dias(5)))
        assertTrue(r.vigente)
        assertEquals(FuenteDeDerecho.SUSCRIPCION, r.fuente)
        assertEquals(hasta, r.vigenteHasta)
        assertFalse(evaluar(d.copy(ultimaConfirmacion = hasta), hasta).vigente)
    }

    @Test
    fun `cancelar conserva el acceso hasta el fin del periodo pagado`() {
        val hasta = t0.plus(dias(20))
        val d = DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.CANCELADA, hasta), t0)
        assertTrue(evaluar(d, t0.plus(dias(3))).vigente)
        assertEquals(MotivoDeDerecho.VENCIDO, evaluar(d.copy(ultimaConfirmacion = hasta), hasta).motivo)
    }

    @Test
    fun `el derecho efectivo es el maximo entre la compra y la suscripcion`() {
        val compra = CompraInicial(t0) // vence a los 365 dias
        val largaSusc = Suscripcion(EstadoSuscripcion.ACTIVA, t0.plus(dias(730)))
        val cortaSusc = Suscripcion(EstadoSuscripcion.ACTIVA, t0.plus(dias(30)))
        val ahora = t0.plus(dias(10))
        val largo = evaluar(DatosDeDerecho(compra, largaSusc, ahora), ahora)
        assertEquals(t0.plus(dias(730)), largo.vigenteHasta)
        assertEquals(FuenteDeDerecho.SUSCRIPCION, largo.fuente)
        val corto = evaluar(DatosDeDerecho(compra, cortaSusc, ahora), ahora)
        assertEquals(t0.plus(dias(365)), corto.vigenteHasta)
        assertEquals(FuenteDeDerecho.COMPRA_INICIAL, corto.fuente)
        // vencida la compra, la suscripcion sigue dando derecho
        val despues = t0.plus(dias(400))
        val r = evaluar(DatosDeDerecho(compra, largaSusc, despues), despues)
        assertTrue(r.vigente)
        assertEquals(FuenteDeDerecho.SUSCRIPCION, r.fuente)
    }

    // ------------------------------------------------------------------------------------------------ reembolso y pago fallido
    @Test
    fun `un reembolso de la compra deja sin derecho`() {
        val r = evaluar(DatosDeDerecho(CompraInicial(t0, reembolsada = true), null, t0), t0.plus(dias(1)))
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.REEMBOLSADO, r.motivo)
    }

    @Test
    fun `un reembolso de la suscripcion la anula aunque Google informe una fecha futura`() {
        val d = DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.REEMBOLSADA, t0.plus(dias(200))), t0)
        val r = evaluar(d, t0.plus(dias(1)))
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.REEMBOLSADO, r.motivo)
    }

    @Test
    fun `reembolsar la compra no quita una suscripcion vigente`() {
        val d = DatosDeDerecho(CompraInicial(t0, reembolsada = true), Suscripcion(EstadoSuscripcion.ACTIVA, t0.plus(dias(100))), t0)
        assertTrue(evaluar(d, t0.plus(dias(1))).vigente)
    }

    @Test
    fun `pago fallido en gracia conserva el acceso y en retencion lo suspende, segun Google`() {
        val hasta = t0.plus(dias(10))
        assertTrue(evaluar(DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.EN_GRACIA_DE_PAGO, hasta), t0), t0.plus(dias(2))).vigente)
        val retencion = evaluar(DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.EN_RETENCION, hasta), t0), t0.plus(dias(2)))
        assertFalse(retencion.vigente)
        assertEquals(MotivoDeDerecho.SUSPENDIDO, retencion.motivo)
        assertEquals(MotivoDeDerecho.SUSPENDIDO, evaluar(DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.PAUSADA, hasta), t0), t0.plus(dias(2))).motivo)
        // la gracia vencida (la fecha que informa Google) ya no da derecho
        assertFalse(evaluar(DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.EN_GRACIA_DE_PAGO, hasta), hasta), hasta).vigente)
    }

    @Test
    fun `la compra vigente sigue dando derecho aunque la suscripcion este en retencion`() {
        val d = DatosDeDerecho(CompraInicial(t0), Suscripcion(EstadoSuscripcion.EN_RETENCION, t0.plus(dias(5))), t0)
        val r = evaluar(d, t0.plus(dias(2)))
        assertTrue(r.vigente)
        assertEquals(FuenteDeDerecho.COMPRA_INICIAL, r.fuente)
    }

    @Test
    fun `una suscripcion vencida deja sin derecho con motivo vencido`() {
        val d = DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.VENCIDA, t0.minus(dias(1))), t0)
        assertEquals(MotivoDeDerecho.VENCIDO, evaluar(d, t0).motivo)
    }

    @Test
    fun `evaluar es una funcion pura y repetible`() {
        val d = DatosDeDerecho(CompraInicial(t0), Suscripcion(EstadoSuscripcion.ACTIVA, t0.plus(dias(50))), t0)
        assertEquals(evaluar(d, t0.plus(dias(3))), evaluar(d, t0.plus(dias(3))))
    }

    // ------------------------------------------------------------------------------------------------ contracargo en revisión
    @Test
    fun `un contracargo en revision no concede derecho aunque la compra este vigente y la confirmacion sea de ahora`() {
        val d = DatosDeDerecho(CompraInicial(t0), null, t0, enRevision = true)
        val r = evaluar(d, t0)
        assertFalse(r.vigente)
        assertEquals(MotivoDeDerecho.EN_REVISION, r.motivo)
        assertEquals(t0.plus(DURACION_COMPRA_INICIAL), r.vigenteHasta)
        assertFalse("no pide conectarse: la revision no se arregla con una confirmacion del telefono", r.requiereConfirmar)
    }

    @Test
    fun `la revision manda sobre la suscripcion vigente y sobre la compra reembolsada, y no tiene gracia`() {
        val susc = Suscripcion(EstadoSuscripcion.ACTIVA, t0.plus(dias(300)))
        assertEquals(MotivoDeDerecho.EN_REVISION, evaluar(DatosDeDerecho(null, susc, t0, enRevision = true), t0.plus(dias(1))).motivo)
        assertEquals(MotivoDeDerecho.EN_REVISION, evaluar(DatosDeDerecho(CompraInicial(t0, reembolsada = true), susc, t0, enRevision = true), t0.plus(dias(1))).motivo)
        // con el reloj atrasado o sin confirmar sigue siendo «en revision», no «sin confirmar»: el motivo honesto es el contracargo
        assertEquals(MotivoDeDerecho.EN_REVISION, evaluar(DatosDeDerecho(null, susc, null, enRevision = true), t0.plus(dias(1))).motivo)
        assertEquals(MotivoDeDerecho.EN_REVISION, evaluar(DatosDeDerecho(null, susc, t0, enRevision = true), t0.plus(dias(30))).motivo)
    }

    @Test
    fun `sin revision todo sigue igual y la marca por omision es falsa y quitarla devuelve el derecho`() {
        assertFalse(DatosDeDerecho().enRevision)
        val d = DatosDeDerecho(CompraInicial(t0), null, t0)
        assertTrue(evaluar(d, t0.plus(dias(1))).vigente)
        assertFalse(evaluar(d.copy(enRevision = true), t0.plus(dias(1))).vigente)
        assertTrue(evaluar(d.copy(enRevision = true).copy(enRevision = false), t0.plus(dias(1))).vigente)
    }

    @Test
    fun `la gracia de 7 dias solo cubre la falta de confirmacion y un reembolso confirmado termina el derecho el mismo dia`() {
        val susc = Suscripcion(EstadoSuscripcion.ACTIVA, t0.plus(dias(300)))
        // confirmada hace un dia: vigente
        assertTrue(evaluar(DatosDeDerecho(null, susc, t0), t0.plus(dias(1))).vigente)
        // la misma confirmacion reciente, pero con el reembolso ya conocido: sin derecho, sin esperar a que se agote la gracia
        val reembolsada = evaluar(DatosDeDerecho(null, Suscripcion(EstadoSuscripcion.REEMBOLSADA, t0.plus(dias(300))), t0), t0.plus(dias(1)))
        assertFalse(reembolsada.vigente)
        assertEquals(MotivoDeDerecho.REEMBOLSADO, reembolsada.motivo)
        // y sin red la gracia sigue siendo de 7 dias exactos
        assertTrue(evaluar(DatosDeDerecho(null, susc, t0), t0.plus(dias(7))).vigente)
        assertEquals(MotivoDeDerecho.SIN_CONFIRMAR, evaluar(DatosDeDerecho(null, susc, t0), t0.plus(dias(7)).plusSeconds(1)).motivo)
    }
}
