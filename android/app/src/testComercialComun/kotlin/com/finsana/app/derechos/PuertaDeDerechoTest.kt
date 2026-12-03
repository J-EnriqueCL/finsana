package com.finsana.app.derechos

import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.CuentaId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** S5: la puerta de derecho y `GET /derecho`. */
class PuertaDeDerechoTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    private class Hmac(var clave: ByteArray = ByteArray(32) { 7 }) : FirmadorDeDerecho {
        private fun mac(b: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(clave, "HmacSHA256")); doFinal(b) }
        override fun firmar(bytes: ByteArray) = mac(bytes)
        override fun verificar(bytes: ByteArray, firma: ByteArray) = MessageDigest.isEqual(mac(bytes), firma)
    }

    private class Tiempo(var ahora: Instant) : FuenteDeTiempo {
        override fun ahora() = ahora
        override fun relojDeArranqueMs() = 1_000L
        override fun idDeArranque() = 1L
    }

    private val t0 = Instant.parse("2026-11-18T12:00:00Z")
    private val cuenta = CuentaId.de("cccccccc-0000-4000-8000-000000000001")
    private val tiempo = Tiempo(t0)
    private val firmador = Hmac()
    private val almacen by lazy { AlmacenDeDerecho(carpeta.root, cuenta, firmador, tiempo) }
    private fun puerta(ahora: Instant = t0) = PuertaDeDerecho(almacen, Clock.fixed(ahora, ZoneOffset.UTC))

    private fun codigo(r: com.finsana.app.api.Respuesta?) = ((r?.cuerpo as? Map<*, *>)?.get("codigo"))

    @Test
    fun `sin archivo no hay derecho y la respuesta es 403 DERECHO_REQUERIDO con el motivo`() {
        val r = puerta().verificar()!!
        assertEquals(403, r.estado)
        assertEquals("DERECHO_REQUERIDO", codigo(r))
        val detalles = (r.cuerpo as Map<*, *>)["detalles"] as List<*>
        assertTrue(detalles.any { (it as Map<*, *>)["campo"] == "motivo" && it["mensaje"] == "SIN_DERECHO" })
    }

    @Test
    fun `con derecho vigente y confirmado la puerta se abre`() {
        almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(10))), null, t0))
        assertNull(puerta().verificar())
    }

    @Test
    fun `sin confirmar hace mas de 7 dias, 403 con motivo SIN_CONFIRMAR`() {
        almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(20))), null, t0.minus(Duration.ofDays(8))))
        val r = puerta().verificar()!!
        assertEquals(403, r.estado)
        assertTrue((r.cuerpo as Map<*, *>)["detalles"].toString().contains("SIN_CONFIRMAR"))
    }

    @Test
    fun `vencido, 403 con motivo VENCIDO y la fecha de vencimiento`() {
        val compra = t0.minus(Duration.ofDays(400))
        almacen.guardar(DatosDeDerecho(CompraInicial(compra), null, t0))
        val r = puerta().verificar()!!
        val detalles = (r.cuerpo as Map<*, *>)["detalles"].toString()
        assertTrue(detalles, detalles.contains("VENCIDO") && detalles.contains(compra.plus(Duration.ofDays(365)).toString()))
    }

    @Test
    fun `un archivo alterado cierra la puerta (falla cerrado) sin borrar nada`() {
        almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(2))), null, t0))
        firmador.clave = ByteArray(32) { 9 } // la clave cambio: la firma ya no vale
        val p = puerta()
        assertEquals(MotivoDeDerecho.SIN_CONFIRMAR, p.estado().motivo)
        assertEquals(403, p.verificar()!!.estado)
        assertTrue(java.io.File(carpeta.root, "derecho-${cuenta.huella}.dat").exists())
    }

    @Test
    fun `un reloj atrasado invalida la confirmacion`() {
        almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(2))), null, t0))
        tiempo.ahora = t0.minus(Duration.ofDays(3)) // el reloj de pared retrocedió: la mayor hora vista es t0
        assertEquals(MotivoDeDerecho.SIN_CONFIRMAR, puerta(t0.minus(Duration.ofDays(3))).estado().motivo)
        assertEquals(403, puerta(t0.minus(Duration.ofDays(3))).verificar()!!.estado)
    }

    @Test
    fun `GET derecho describe el estado sin correo ni identificadores`() {
        almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(10))), null, t0))
        val api = ApiLocal(rutasDerecho(puerta()), ControlAbierto)
        val r = api.manejar(Solicitud("n1", "GET", "/derecho", emptyMap(), null))
        assertEquals(200, r.estado)
        val c = r.cuerpo as Map<*, *>
        assertEquals(true, c["vigente"])
        assertEquals("VIGENTE", c["motivo"].toString())
        assertEquals(t0.minus(Duration.ofDays(10)).plus(Duration.ofDays(365)).toString(), c["vigenteHasta"])
        val texto = com.finsana.app.json.Json.escribir(c)
        assertFalse(texto.contains("@") || texto.contains(cuenta.uid) || texto.contains(cuenta.huella))
    }

    @Test
    fun `GET derecho tambien responde sin derecho (consultar siempre es libre)`() {
        val api = ApiLocal(rutasDerecho(puerta()), ControlAbierto)
        val r = api.manejar(Solicitud("n1", "GET", "/derecho", emptyMap(), null))
        assertEquals(200, r.estado)
        assertEquals(false, (r.cuerpo as Map<*, *>)["vigente"])
    }

    @Test
    fun `GET derecho lee primero lo extra y despues el derecho, asi nunca informa una fase mas nueva que el derecho`() {
        almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(10))), null, t0))
        // «lo extra» es el estado de la compra: justo al leerlo termina una restauracion que guarda un contracargo en revision
        val api = ApiLocal(rutasDerecho(puerta()) { almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(10))), null, t0, enRevision = true)); mapOf("compra" to "COMPLETADA") }, ControlAbierto)
        val c = api.manejar(Solicitud("n1", "GET", "/derecho", emptyMap(), null)).cuerpo as Map<*, *>
        assertEquals("COMPLETADA", c["compra"])
        assertEquals("el derecho se lee despues, asi que ya trae lo que guardo la restauracion", "EN_REVISION", c["motivo"].toString())
        assertEquals(false, c["vigente"])
    }

    @Test
    fun `un contracargo en revision cierra solo crear analisis con 403 y motivo EN_REVISION y el derecho guardado intacto`() {
        val datos = DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(10))), null, t0, enRevision = true)
        almacen.guardar(datos)
        val r = puerta().verificar()!!
        assertEquals(403, r.estado)
        assertEquals("DERECHO_REQUERIDO", codigo(r))
        assertTrue((r.cuerpo as Map<*, *>)["detalles"].toString().contains("EN_REVISION"))
        assertEquals(datos, (almacen.leer() as LecturaDeDerecho.Valida).datos)
    }

    @Test
    fun `un reembolso confirmado cierra la puerta aunque la confirmacion sea de hoy, con motivo REEMBOLSADO`() {
        almacen.guardar(DatosDeDerecho(CompraInicial(t0.minus(Duration.ofDays(10)), reembolsada = true), null, t0))
        val r = puerta().verificar()!!
        assertEquals(403, r.estado)
        assertTrue((r.cuerpo as Map<*, *>)["detalles"].toString().contains("REEMBOLSADO"))
    }
}
