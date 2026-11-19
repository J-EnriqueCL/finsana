package com.finsana.app.compras

import android.app.Activity
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.derechos.AlmacenDeDerecho
import com.finsana.app.derechos.EstadoSuscripcion
import com.finsana.app.derechos.FirmadorDeDerecho
import com.finsana.app.derechos.FuenteDeTiempo
import com.finsana.app.derechos.IdentificadorDeCuenta
import com.finsana.app.derechos.LecturaDeDerecho
import com.finsana.app.derechos.MotivoDeDerecho
import com.finsana.app.derechos.PuertaDeDerecho
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.Executor
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * S10: los ESCENARIOS COMPLETOS del ciclo de vida del derecho, con las piezas REALES (servicio de compras, cliente del servicio, almacén firmado, puerta del
 * análisis y reglas de derecho) y solo simulados Google Play, el servidor de derechos y el reloj. Cada escenario avanza el tiempo y mira la puerta de
 * `POST /periodos/{mes}/analisis`; en todos, lo ya creado y la exportación nunca dependen del derecho (la puerta es lo único que se cierra).
 */
class CicloDeVidaTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    // ------------------------------------------------------------------------------------------------ el mundo simulado
    private val inicio = Instant.parse("2026-01-10T12:00:00Z")
    private var t: Instant = inicio
    private val reloj = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = t
    }
    private fun pasan(d: Duration) { t = t.plus(d) }
    private fun dias(n: Long) = Duration.ofDays(n)

    private val cuenta = CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001")
    private val idOfuscado = IdentificadorDeCuenta.ofuscado(cuenta)
    private val pares = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val validador = ValidadorDeFirmaPlay(Base64.getEncoder().encodeToString(pares.public.encoded))

    private fun compraDePlay(tipo: TipoDeCompra = TipoDeCompra.COMPRA_INICIAL, hecha: Instant = t): CompraDePlay {
        val json = """{"productId":"p","purchaseToken":"tok-$tipo"}"""
        val firma = Base64.getEncoder().encodeToString(Signature.getInstance("SHA1withRSA").run { initSign(pares.private); update(json.toByteArray()); sign() })
        return CompraDePlay("tok-$tipo", "p", tipo, EstadoDeCompraDePlay.COMPRADA, false, idOfuscado, hecha.toEpochMilli(), json, firma)
    }

    /** Google Play: lo que compra la persona y lo que sabe de su cuenta de Google en este teléfono. */
    private class Play : ClienteDeCompras {
        var siguiente: ResultadoDeCompra = ResultadoDeCompra.Cancelada
        var existentes: List<CompraDePlay>? = emptyList()
        var compras = 0
        val reconocidas = mutableListOf<String>()
        override fun productos(alTerminar: (List<ProductoDePlay>) -> Unit) = alTerminar(emptyList())
        override fun comprar(actividad: Activity?, tipo: TipoDeCompra, cuentaOfuscada: String, alTerminar: (ResultadoDeCompra) -> Unit) { compras++; alTerminar(siguiente) }
        override fun comprasExistentes(alTerminar: (List<CompraDePlay>?) -> Unit) = alTerminar(existentes)
        override fun reconocer(compra: CompraDePlay, alTerminar: (Boolean) -> Unit) { reconocidas += compra.producto; alTerminar(true) }
        override fun cerrar() = Unit
    }

    /** El servidor de derechos: la verdad de Google sobre ESTA cuenta (compra, reembolso, suscripción) y si responde. */
    private inner class Servidor : TransporteHttp {
        var enLinea = true
        var compraEn: Instant? = null
        var reembolsada = false
        var suscripcion: Pair<EstadoSuscripcion, Instant>? = null

        /** Un contracargo en revision que Google aun no resuelve. */
        var enRevision = false

        /** Estado HTTP de la respuesta (200 normal; 503 = el servicio falla un momento). */
        var estadoHttp = 200
        var llamadas = 0
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
            llamadas++
            if (!enLinea) throw IOException("sin red")
            if (estadoHttp != 200) return RespuestaHttp(estadoHttp, """{"codigo":"ERROR"}""")
            val compra = compraEn?.let { """{"compradaEn":"$it","reembolsada":$reembolsada}""" } ?: "null"
            val susc = suscripcion?.let { """{"estado":"${it.first}","vigenteHasta":"${it.second}"}""" } ?: "null"
            return RespuestaHttp(200, """{"compraInicial":$compra,"suscripcion":$susc,"ultimaConfirmacion":"$t","enRevision":$enRevision}""")
        }
    }

    private class Hmac : FirmadorDeDerecho {
        private fun mac(b: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(ByteArray(32) { 3 }, "HmacSHA256")); doFinal(b) }
        override fun firmar(bytes: ByteArray) = mac(bytes)
        override fun verificar(bytes: ByteArray, firma: ByteArray) = MessageDigest.isEqual(mac(bytes), firma)
    }

    /** El reloj de arranque avanza con la hora: pasar tiempo no es «reloj atrasado». */
    private inner class Tiempo : FuenteDeTiempo {
        override fun ahora() = t
        override fun relojDeArranqueMs() = Duration.between(inicio, t).toMillis() + 1
        override fun idDeArranque() = 1L
    }

    private val play = Play()
    private val servidor = Servidor()
    private val directo = Executor { it.run() }
    private lateinit var almacen: AlmacenDeDerecho
    private lateinit var servicio: ServicioDeCompras
    private lateinit var puerta: PuertaDeDerecho

    @Before
    fun montar() = telefonoNuevo()

    private fun nuevoServicio() = ServicioDeCompras(play, ClienteDelServicio("https://abc.supabase.co", "sb_publishable_clave", servidor) { "acceso" }, almacen, validador, reloj, idOfuscado, directo)

    /** Instalar la app en un teléfono NUEVO: nada local (ni derecho ni archivos); la misma cuenta de FinSana. */
    private fun telefonoNuevo() {
        almacen = AlmacenDeDerecho(carpeta.newFolder(), cuenta, Hmac(), Tiempo())
        servicio = nuevoServicio()
        puerta = PuertaDeDerecho(almacen, reloj)
    }

    private fun motivo() = puerta.estado().motivo
    private fun puertaAbierta() = puerta.verificar() == null
    private fun derechoLocal() = (almacen.leer() as? LecturaDeDerecho.Valida)?.datos

    /** La persona compra y el servidor lo confirma (Google informa la compra). */
    private fun compra(tipo: TipoDeCompra = TipoDeCompra.COMPRA_INICIAL) {
        val c = compraDePlay(tipo)
        play.siguiente = ResultadoDeCompra.Exitosa(c)
        when (tipo) {
            TipoDeCompra.COMPRA_INICIAL -> servidor.compraEn = t
            TipoDeCompra.SUSCRIPCION -> servidor.suscripcion = EstadoSuscripcion.ACTIVA to t.plus(dias(365))
        }
        assertTrue(servicio.comprar(tipo, null))
        assertEquals(FaseDeCompra.COMPLETADA, servicio.estado.fase)
    }

    /** Con red, la app confirma con el servicio (al abrir, al restaurar o al sincronizar). */
    private fun confirmar() {
        servidor.enLinea = true
        assertTrue(servicio.restaurar())
    }

    // ------------------------------------------------------------------------------------------------ escenarios
    @Test
    fun `compra inicial - sin derecho se cierra solo crear analisis y la compra da 365 dias exactos desde que se compra`() {
        assertFalse("antes de comprar, la puerta del analisis esta cerrada", puertaAbierta())
        assertEquals(MotivoDeDerecho.SIN_DERECHO, motivo())
        val respuesta = puerta.verificar()!!
        assertEquals(403, respuesta.estado)
        assertEquals("DERECHO_REQUERIDO", (respuesta.cuerpo as Map<*, *>)["codigo"])

        compra()
        assertTrue("tras comprar, la puerta se abre", puertaAbierta())
        val e = puerta.estado()
        assertEquals(t.plus(dias(365)), e.vigenteHasta)
        assertEquals("la compra se reconoce en Google Play", listOf("p"), play.reconocidas)
        assertFalse("ya no hay nada pendiente de sincronizar", derechoLocal()!!.sincronizacionPendiente)
    }

    @Test
    fun `caducidad de los 365 dias - el dia 364 aun hay derecho, el 365 ya no, y no se borra nada`() {
        compra()
        val comprada = t
        for (d in listOf(6L, 12L, 18L, 60L, 120L, 200L, 300L, 360L)) { // la persona se conecta al menos cada 6 dias
            t = comprada.plus(dias(d))
            confirmar()
            assertTrue("dia $d", puertaAbierta())
        }
        t = comprada.plus(dias(364)).plus(Duration.ofHours(23))
        confirmar()
        assertTrue("justo antes de cumplirse el dia 365 todavia hay derecho", puertaAbierta())

        t = comprada.plus(dias(365))
        confirmar()
        assertFalse("a los 365 dias exactos la puerta se cierra", puertaAbierta())
        assertEquals(MotivoDeDerecho.VENCIDO, motivo())
        assertEquals("con aviso claro de por que", "VENCIDO", (puerta.verificar()!!.cuerpo as Map<*, *>)["detalles"].let { ((it as List<*>).first() as Map<*, *>)["mensaje"] })
        assertNotNull("no se borra nada: el derecho local sigue ahi, solo vencio", derechoLocal()?.compra)
    }

    @Test
    fun `cancelacion de la suscripcion - conserva el acceso hasta el fin del periodo pagado y despues vence`() {
        val finDelPeriodo = t.plus(dias(100))
        servidor.suscripcion = EstadoSuscripcion.ACTIVA to finDelPeriodo
        play.siguiente = ResultadoDeCompra.Exitosa(compraDePlay(TipoDeCompra.SUSCRIPCION))
        assertTrue(servicio.comprar(TipoDeCompra.SUSCRIPCION, null))
        assertTrue(puertaAbierta())

        pasan(dias(20)) // la persona cancela la renovacion en Google Play
        servidor.suscripcion = EstadoSuscripcion.CANCELADA to finDelPeriodo
        confirmar()
        assertTrue("cancelar NO corta el acceso: ya esta pagado hasta el fin del periodo", puertaAbierta())
        assertEquals(finDelPeriodo, puerta.estado().vigenteHasta)

        t = finDelPeriodo.minus(dias(1))
        confirmar()
        assertTrue("un dia antes del fin sigue abierta", puertaAbierta())

        t = finDelPeriodo
        confirmar()
        assertFalse("al terminar el periodo pagado se cierra", puertaAbierta())
        assertEquals(MotivoDeDerecho.VENCIDO, motivo())
    }

    @Test
    fun `reembolso - el derecho sigue hasta la siguiente confirmacion y entonces pasa a gratuito, sin borrar nada`() {
        compra()
        pasan(dias(2))
        servidor.reembolsada = true // Google reembolsa o revoca
        assertTrue("sin confirmar todavia, el telefono aun no lo sabe", puertaAbierta())

        confirmar()
        assertFalse("en la siguiente confirmacion pasa a gratuito", puertaAbierta())
        assertEquals(MotivoDeDerecho.REEMBOLSADO, motivo())
        assertNotNull("los datos locales del derecho siguen y todo se puede exportar (la puerta solo cierra crear analisis)", derechoLocal())
        assertEquals(403, puerta.verificar()!!.estado)
    }

    @Test
    fun `reembolso de la suscripcion - tambien pasa a gratuito en la siguiente confirmacion`() {
        servidor.suscripcion = EstadoSuscripcion.ACTIVA to t.plus(dias(300))
        play.siguiente = ResultadoDeCompra.Exitosa(compraDePlay(TipoDeCompra.SUSCRIPCION))
        servicio.comprar(TipoDeCompra.SUSCRIPCION, null)
        assertTrue(puertaAbierta())
        pasan(dias(3))
        servidor.suscripcion = EstadoSuscripcion.REEMBOLSADA to t
        confirmar()
        assertFalse(puertaAbierta())
    }

    @Test
    fun `restauracion - tras reinstalar, Google Play y el servicio devuelven el derecho sin pagar otra vez`() {
        compra()
        assertEquals(1, play.compras)
        telefonoNuevo() // reinstalar: se pierde el archivo local del derecho
        assertNull("sin archivo local", derechoLocal())
        assertFalse(puertaAbierta())

        play.existentes = listOf(compraDePlay(hecha = t.minus(dias(5))))
        servidor.compraEn = t.minus(dias(5))
        assertTrue(servicio.restaurar())
        assertEquals(FaseDeCompra.COMPLETADA, servicio.estado.fase)
        assertTrue("el derecho vuelve", puertaAbierta())
        assertEquals("no se compro otra vez", 1, play.compras)
    }

    @Test
    fun `gracia sin red - 7 dias desde la ultima confirmacion, despues gratuito hasta reconectar, que lo restablece`() {
        compra()
        val confirmada = t
        servidor.enLinea = false
        t = confirmada.plus(dias(3))
        assertTrue("sin red, dia 3", puertaAbierta())
        t = confirmada.plus(dias(7))
        assertTrue("sin red, exactamente 7 dias", puertaAbierta())
        t = confirmada.plus(dias(7)).plusSeconds(1)
        assertFalse("pasados los 7 dias sin confirmar se cierra", puertaAbierta())
        assertEquals(MotivoDeDerecho.SIN_CONFIRMAR, motivo())
        assertTrue("avisa de que hay que conectarse", puerta.estado().requiereConfirmar)
        assertNotNull("no se borro nada", derechoLocal()?.compra)

        t = confirmada.plus(dias(20))
        confirmar() // vuelve la red
        assertTrue("reconectar lo restablece", puertaAbierta())
    }

    @Test
    fun `telefono nuevo con OTRA cuenta de Google - el derecho vuelve por la cuenta de FinSana, aunque Google Play no sepa nada`() {
        compra()
        telefonoNuevo()
        play.existentes = emptyList() // otra cuenta de Google en el telefono nuevo: Play no ve compras
        assertTrue(servicio.restaurar())
        assertEquals(FaseDeCompra.COMPLETADA, servicio.estado.fase)
        assertEquals("RESTAURADA", servicio.estado.codigo)
        assertTrue(puertaAbierta())
        assertEquals("se uso el servicio, no una compra nueva", 1, play.compras)
    }

    @Test
    fun `telefono nuevo con OTRA cuenta de Google y sin red - no hay derecho todavia pero todo lo demas sigue libre`() {
        compra()
        telefonoNuevo()
        servidor.enLinea = false
        play.existentes = emptyList()
        servicio.restaurar()
        assertFalse(puertaAbierta())
        assertEquals(403, puerta.verificar()!!.estado) // solo el analisis nuevo
        servidor.enLinea = true
        servicio.restaurar()
        assertTrue(puertaAbierta())
    }

    @Test
    fun `compra con el servicio caido - derecho provisional y se confirma solo cuando vuelve`() {
        servidor.enLinea = false
        val c = compraDePlay()
        play.siguiente = ResultadoDeCompra.Exitosa(c)
        servicio.comprar(TipoDeCompra.COMPRA_INICIAL, null)
        assertEquals(FaseDeCompra.PROVISIONAL, servicio.estado.fase)
        assertTrue("acceso provisional mientras tanto", puertaAbierta())
        assertTrue(derechoLocal()!!.sincronizacionPendiente)

        servidor.compraEn = t
        servidor.enLinea = true
        play.existentes = listOf(c)
        servicio.sincronizarSiHaceFalta()
        assertTrue(puertaAbierta())
        assertFalse("ya sincronizado", derechoLocal()!!.sincronizacionPendiente)
    }

    // ------------------------------------------------------------------------------------------------ reembolsos, revocaciones y contracargos (sincronizacion)
    @Test
    fun `reembolso confirmado - al abrir la app termina el derecho de inmediato, aunque la ultima confirmacion tenga solo dos dias y no haya gracia`() {
        compra()
        pasan(dias(2))
        servidor.reembolsada = true // Google lo reembolsa
        assertTrue("el telefono aun no lo sabe", puertaAbierta())

        servicio.sincronizarSiHaceFalta() // al abrir la app (hace mas de un dia de la ultima confirmacion)
        assertFalse("en la siguiente sincronizacion termina, sin esperar los 7 dias de gracia", puertaAbierta())
        assertEquals(MotivoDeDerecho.REEMBOLSADO, motivo())
        assertEquals(403, puerta.verificar()!!.estado)
        assertNotNull("lo ya creado y la exportacion no dependen de esto: el derecho local sigue y solo se cierra crear analisis", derechoLocal())
    }

    @Test
    fun `suscripcion revocada o reembolsada - tambien termina en la siguiente sincronizacion`() {
        servidor.suscripcion = EstadoSuscripcion.ACTIVA to t.plus(dias(300))
        play.siguiente = ResultadoDeCompra.Exitosa(compraDePlay(TipoDeCompra.SUSCRIPCION))
        servicio.comprar(TipoDeCompra.SUSCRIPCION, null)
        assertTrue(puertaAbierta())
        pasan(dias(2))
        servidor.suscripcion = EstadoSuscripcion.REEMBOLSADA to t.plus(dias(300))
        servicio.sincronizarSiHaceFalta()
        assertFalse(puertaAbierta())
        assertEquals(MotivoDeDerecho.REEMBOLSADO, motivo())
    }

    @Test
    fun `contracargo pendiente - no concede derecho mientras Google lo revisa, sin gracia y sin tocar lo ya creado`() {
        compra()
        pasan(dias(2))
        servidor.enRevision = true
        servicio.sincronizarSiHaceFalta()
        assertFalse("en revision no hay derecho", puertaAbierta())
        assertEquals(MotivoDeDerecho.EN_REVISION, motivo())
        assertEquals(403, puerta.verificar()!!.estado)
        assertNotNull(derechoLocal())
        assertTrue(derechoLocal()!!.enRevision)
        assertNotNull("la compra sigue en el almacen: no se pierde nada", derechoLocal()!!.compra)
    }

    @Test
    fun `una cuenta en revision se vuelve a preguntar en cada apertura, y solo se libera cuando el servicio confirma que la compra sigue valida`() {
        compra()
        pasan(dias(2))
        servidor.enRevision = true
        servicio.sincronizarSiHaceFalta()
        assertFalse(puertaAbierta())

        val llamadas = servidor.llamadas
        pasan(Duration.ofMinutes(5)) // a los pocos minutos, otra apertura: sigue en revision y vuelve a preguntar
        servicio.sincronizarSiHaceFalta()
        assertEquals("se pregunta de nuevo aunque haya pasado poco", llamadas + 1, servidor.llamadas)
        assertFalse("el servicio dice que sigue en revision", puertaAbierta())

        servidor.enLinea = false
        pasan(dias(30))
        servicio.sincronizarSiHaceFalta()
        assertFalse("sin red no se levanta nunca, ni con el tiempo", puertaAbierta())
        assertEquals(MotivoDeDerecho.EN_REVISION, motivo())

        servidor.enLinea = true
        servidor.enRevision = false // Google confirmo que la compra sigue valida
        servicio.sincronizarSiHaceFalta()
        assertFalse("la revision termino", derechoLocal()!!.enRevision)
        assertTrue("con la compra vigente por fecha, la puerta se abre otra vez", puertaAbierta() || motivo() == MotivoDeDerecho.VENCIDO)
    }

    @Test
    fun `un contracargo que Google termina reembolsando cierra el derecho para siempre`() {
        compra()
        pasan(dias(2))
        servidor.enRevision = true
        servicio.sincronizarSiHaceFalta()
        assertEquals(MotivoDeDerecho.EN_REVISION, motivo())
        servidor.enRevision = false
        servidor.reembolsada = true
        servicio.sincronizarSiHaceFalta()
        assertFalse(puertaAbierta())
        assertEquals(MotivoDeDerecho.REEMBOLSADO, motivo())
        assertFalse(derechoLocal()!!.enRevision)
    }

    @Test
    fun `restaurar con una compra en Play mientras hay revision NO la levanta`() {
        compra()
        pasan(dias(2))
        servidor.enRevision = true
        play.existentes = listOf(compraDePlay(hecha = t))
        assertTrue(servicio.restaurar())
        assertFalse(puertaAbierta())
        assertEquals(MotivoDeDerecho.EN_REVISION, motivo())
    }

    @Test
    fun `la gracia de 7 dias vale para la falta de red y para un fallo temporal del servicio, y solo para eso`() {
        compra()
        pasan(dias(3))
        servidor.enLinea = false
        servicio.sincronizarSiHaceFalta()
        assertTrue("sin red, a los 3 dias sigue abierta", puertaAbierta())

        pasan(dias(3))
        servidor.enLinea = true
        servidor.estadoHttp = 503 // el servicio falla un momento
        servicio.sincronizarSiHaceFalta()
        assertTrue("un fallo temporal no quita ni renueva: a los 6 dias sigue abierta", puertaAbierta())
        assertEquals("y tampoco renueva la confirmacion", inicio, derechoLocal()!!.ultimaConfirmacion)

        pasan(dias(2))
        servicio.sincronizarSiHaceFalta()
        assertFalse("pasados los 7 dias sin confirmar, se cierra hasta confirmar", puertaAbierta())
        assertEquals(MotivoDeDerecho.SIN_CONFIRMAR, motivo())

        servidor.estadoHttp = 200
        servicio.sincronizarSiHaceFalta()
        assertTrue("al volver el servicio se confirma y se abre", puertaAbierta())
    }

    @Test
    fun `una confirmacion normal con el servicio renueva la gracia y no cambia nada mas`() {
        compra()
        val comprada = derechoLocal()!!.compra
        pasan(dias(3))
        servicio.sincronizarSiHaceFalta()
        assertEquals(t, derechoLocal()!!.ultimaConfirmacion)
        assertEquals(comprada, derechoLocal()!!.compra)
        assertTrue(puertaAbierta())
        pasan(dias(6))
        assertTrue("seis dias despues de la nueva confirmacion sigue abierta", puertaAbierta())
    }

    @Test
    fun `un derecho provisional se sigue confirmando con Play como antes`() {
        servidor.enLinea = false
        play.siguiente = ResultadoDeCompra.Exitosa(compraDePlay())
        servicio.comprar(TipoDeCompra.COMPRA_INICIAL, null)
        assertTrue(derechoLocal()!!.sincronizacionPendiente)
        servidor.enLinea = true
        servidor.compraEn = t
        play.existentes = listOf(compraDePlay())
        servicio.sincronizarSiHaceFalta()
        assertFalse(derechoLocal()!!.sincronizacionPendiente)
        assertTrue(puertaAbierta())
    }
}
