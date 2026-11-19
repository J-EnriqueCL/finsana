package com.finsana.app.compras

import android.app.Activity
import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Solicitud
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.derechos.AlmacenDeDerecho
import com.finsana.app.derechos.CompraInicial
import com.finsana.app.derechos.DatosDeDerecho
import com.finsana.app.derechos.EstadoSuscripcion
import com.finsana.app.derechos.EvaluadorDeDerecho
import com.finsana.app.derechos.FirmadorDeDerecho
import com.finsana.app.derechos.FuenteDeTiempo
import com.finsana.app.derechos.IdentificadorDeCuenta
import com.finsana.app.derechos.LecturaDeDerecho
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.Executor
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** S8: la compra con Google Play, la validación de firma, el cliente del servicio y las reglas de derecho provisional, pendiente y rechazo. */
class ComprasTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    private val ahora = Instant.parse("2026-11-18T12:00:00Z")
    private val reloj = Clock.fixed(ahora, ZoneOffset.UTC)
    private val cuenta = CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001")
    private val idOfuscado = IdentificadorDeCuenta.ofuscado(cuenta)
    private val pares = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val claveBase64 = Base64.getEncoder().encodeToString(pares.public.encoded)
    private val validador = ValidadorDeFirmaPlay(claveBase64)

    private fun firmar(datos: String, clave: java.security.PrivateKey = pares.private) =
        Base64.getEncoder().encodeToString(Signature.getInstance("SHA1withRSA").run { initSign(clave); update(datos.toByteArray()); sign() })

    private fun compra(
        tipo: TipoDeCompra = TipoDeCompra.COMPRA_INICIAL, estado: EstadoDeCompraDePlay = EstadoDeCompraDePlay.COMPRADA, cuentaOfuscada: String? = idOfuscado,
        reconocida: Boolean = false, firmaValida: Boolean = true, token: String = "tok-secreto-de-compra-123",
    ): CompraDePlay {
        val json = """{"productId":"p","purchaseToken":"$token"}"""
        val firma = if (firmaValida) firmar(json) else firmar(json, KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private)
        return CompraDePlay(token, "p", tipo, estado, reconocida, cuentaOfuscada, ahora.minusSeconds(60).toEpochMilli(), json, firma)
    }

    // ------------------------------------------------------------------------------------------------ fakes
    private class Play : ClienteDeCompras {
        var siguiente: ResultadoDeCompra = ResultadoDeCompra.Cancelada
        var existentes: List<CompraDePlay>? = emptyList()
        var cuentaPedida: String? = null
        val reconocidas = mutableListOf<String>()
        override fun productos(alTerminar: (List<ProductoDePlay>) -> Unit) = alTerminar(listOf(ProductoDePlay(TipoDeCompra.COMPRA_INICIAL, "p", "MX$ 100")))
        override fun comprar(actividad: Activity?, tipo: TipoDeCompra, cuentaOfuscada: String, alTerminar: (ResultadoDeCompra) -> Unit) {
            cuentaPedida = cuentaOfuscada
            alTerminar(siguiente)
        }
        override fun comprasExistentes(alTerminar: (List<CompraDePlay>?) -> Unit) = alTerminar(existentes)
        override fun reconocer(compra: CompraDePlay, alTerminar: (Boolean) -> Unit) { reconocidas += compra.producto; alTerminar(true) }
        override fun cerrar() = Unit
    }

    private class Servidor : TransporteHttp {
        var respuesta: () -> RespuestaHttp = { RespuestaHttp(200, derecho(null)) }
        val solicitudes = mutableListOf<SolicitudHttp>()
        override fun enviar(solicitud: SolicitudHttp): RespuestaHttp { solicitudes += solicitud; return respuesta() }
        companion object {
            fun derecho(compra: String?, susc: String? = null, confirmada: String = "2026-11-18T12:00:00Z") =
                """{"compraInicial":${compra?.let { """{"compradaEn":"$it","reembolsada":false}""" } ?: "null"},"suscripcion":${susc?.let { """{"estado":"ACTIVA","vigenteHasta":"$it"}""" } ?: "null"},"ultimaConfirmacion":"$confirmada"}"""
        }
    }

    private class Hmac : FirmadorDeDerecho {
        private fun mac(b: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(ByteArray(32) { 3 }, "HmacSHA256")); doFinal(b) }
        override fun firmar(bytes: ByteArray) = mac(bytes)
        override fun verificar(bytes: ByteArray, firma: ByteArray) = MessageDigest.isEqual(mac(bytes), firma)
    }

    private class Tiempo(val ahora: Instant) : FuenteDeTiempo {
        override fun ahora() = ahora
        override fun relojDeArranqueMs() = 1L
        override fun idDeArranque() = 1L
    }

    private val play = Play()
    private val servidor = Servidor()
    private var accesos = mutableListOf<Boolean>()
    private var sesion: String? = "acceso-de-prueba"
    private val almacen by lazy { AlmacenDeDerecho(carpeta.root, cuenta, Hmac(), Tiempo(ahora)) }
    private val directo = Executor { it.run() }
    private fun servicioHttp() = ClienteDelServicio("https://abc.supabase.co", "sb_publishable_clave", servidor) { renovar -> accesos += renovar; sesion }
    private fun servicio() = ServicioDeCompras(play, servicioHttp(), almacen, validador, reloj, idOfuscado, directo)
    private fun datos() = (almacen.leer() as? LecturaDeDerecho.Valida)?.datos
    private fun vigente() = datos()?.let { EvaluadorDeDerecho.evaluar(it, ahora).vigente } ?: false

    // ------------------------------------------------------------------------------------------------ validación de firma
    @Test
    fun `una firma de la clave correcta se valida y cualquier otra cosa no`() {
        val c = compra()
        assertTrue(validador.validar(c.datosFirmados, c.firma))
        assertFalse("datos distintos", validador.validar(c.datosFirmados + " ", c.firma))
        assertFalse("firma de otra clave", validador.validar(c.datosFirmados, compra(firmaValida = false).firma))
        assertFalse("firma basura", validador.validar(c.datosFirmados, "no-es-base64!!"))
        assertFalse("firma vacia", validador.validar(c.datosFirmados, ""))
    }

    @Test
    fun `sin clave configurada, o con una clave ilegible, ninguna firma se acepta (falla cerrado)`() {
        val c = compra()
        for (clave in listOf(null, "", "   ", "no-es-una-clave")) {
            val v = ValidadorDeFirmaPlay(clave)
            assertFalse(v.configurado)
            assertFalse(v.validar(c.datosFirmados, c.firma))
        }
        assertTrue(validador.configurado)
    }

    // ------------------------------------------------------------------------------------------------ cliente del servicio
    @Test
    fun `la peticion lleva solo el token, el tipo y el producto, con la clave publica y la sesion, y nada de correo ni UID`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:00:00Z")) }
        servicioHttp().verificar(compra())
        val s = servidor.solicitudes.single()
        assertEquals("https://abc.supabase.co/functions/v1/verificar", s.url)
        assertEquals("POST", s.metodo)
        assertEquals("Bearer acceso-de-prueba", s.cabeceras["Authorization"])
        assertEquals("sb_publishable_clave", s.cabeceras["apikey"])
        val cuerpo = com.finsana.app.json.Json.leer(s.cuerpo!!) as Map<*, *>
        assertEquals(setOf("tokenDeCompra", "tipo", "producto"), cuerpo.keys)
        assertFalse(s.cuerpo!!.contains("@") || s.cuerpo!!.contains(cuenta.uid) || s.cuerpo!!.contains(idOfuscado))
    }

    @Test
    fun `200 trae el derecho, 202 es pendiente y los rechazos del servicio llevan su codigo fijo`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:00:00Z", "2027-11-18T00:00:00Z")) }
        val d = (servicioHttp().verificar(compra()) as ResultadoDelServicio.Concedido).datos
        assertEquals(Instant.parse("2026-11-18T11:00:00Z"), d.compra?.compradaEn)
        assertEquals(EstadoSuscripcion.ACTIVA, d.suscripcion?.estado)
        assertEquals(Instant.parse("2026-11-18T12:00:00Z"), d.ultimaConfirmacion)
        servidor.respuesta = { RespuestaHttp(202, "{}") }
        assertTrue(servicioHttp().verificar(compra()) === ResultadoDelServicio.Pendiente)
        for ((estado, codigo) in listOf(409 to "COMPRA_DE_OTRA_CUENTA", 403 to "CUENTA_NO_COINCIDE", 404 to "COMPRA_NO_ENCONTRADA", 400 to "CUERPO_INVALIDO")) {
            servidor.respuesta = { RespuestaHttp(estado, """{"codigo":"$codigo"}""") }
            val r = servicioHttp().verificar(compra()) as ResultadoDelServicio.Rechazada
            assertEquals(estado, r.estado)
            assertEquals(codigo, r.codigo)
        }
        servidor.respuesta = { RespuestaHttp(409, """{"codigo":"con texto raro y datos@ejemplo.test"}""") }
        assertEquals("un codigo que no es de los fijos se descarta", "RECHAZADA", (servicioHttp().verificar(compra()) as ResultadoDelServicio.Rechazada).codigo)
    }

    @Test
    fun `la red caida, un 5xx, un 429 o una respuesta ilegible NO son un rechazo`() {
        servidor.respuesta = { throw IOException("sin red") }
        assertTrue(servicioHttp().verificar(compra()) === ResultadoDelServicio.NoDisponible)
        for (estado in listOf(500, 502, 503, 429, 302)) {
            servidor.respuesta = { RespuestaHttp(estado, "{}") }
            assertTrue("estado $estado", servicioHttp().verificar(compra()) === ResultadoDelServicio.NoDisponible)
        }
        for (cuerpo in listOf("no es json", "[]", """{"compraInicial":{"compradaEn":"ayer"}}""", """{"suscripcion":{"estado":"INVENTADO","vigenteHasta":"2027-01-01T00:00:00Z"}}""")) {
            servidor.respuesta = { RespuestaHttp(200, cuerpo) }
            assertTrue(cuerpo, servicioHttp().verificar(compra()) === ResultadoDelServicio.NoDisponible)
        }
    }

    @Test
    fun `un 401 se reintenta una sola vez con un acceso renovado, y sin sesion no se llama al servicio`() {
        var n = 0
        servidor.respuesta = { if (++n == 1) RespuestaHttp(401, "{}") else RespuestaHttp(200, Servidor.derecho("2026-11-18T11:00:00Z")) }
        assertTrue(servicioHttp().verificar(compra()) is ResultadoDelServicio.Concedido)
        assertEquals(listOf(false, true), accesos)
        servidor.solicitudes.clear(); accesos.clear()
        servidor.respuesta = { RespuestaHttp(401, "{}") }
        assertTrue(servicioHttp().verificar(compra()) === ResultadoDelServicio.SinSesion)
        assertEquals(2, servidor.solicitudes.size)
        servidor.solicitudes.clear(); sesion = null
        assertTrue(servicioHttp().verificar(compra()) === ResultadoDelServicio.SinSesion)
        assertTrue(servidor.solicitudes.isEmpty())
    }

    @Test
    fun `consultar usa su propia funcion`() {
        servicioHttp().consultar()
        assertEquals("https://abc.supabase.co/functions/v1/consultar", servidor.solicitudes.single().url)
    }

    // ------------------------------------------------------------------------------------------------ comprar
    @Test
    fun `comprar usa el identificador ofuscado, y con el servicio de acuerdo se guarda el derecho y se reconoce la compra`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:59:00Z")) }
        play.siguiente = ResultadoDeCompra.Exitosa(compra())
        val s = servicio()
        assertTrue(s.comprar(TipoDeCompra.COMPRA_INICIAL, null))
        assertEquals(idOfuscado, play.cuentaPedida)
        assertTrue("64 hexadecimales, sin correo ni UID", play.cuentaPedida!!.matches(Regex("^[0-9a-f]{64}$")))
        assertEquals(FaseDeCompra.COMPLETADA, s.estado.fase)
        assertTrue(vigente())
        assertFalse(datos()!!.sincronizacionPendiente)
        assertEquals(listOf("p"), play.reconocidas)
    }

    @Test
    fun `una compra pendiente de pago no concede derecho, no se reconoce y no llama al servicio`() {
        for (r in listOf(ResultadoDeCompra.Pendiente, ResultadoDeCompra.Exitosa(compra(estado = EstadoDeCompraDePlay.PENDIENTE)))) {
            play.siguiente = r
            val s = servicio()
            s.comprar(TipoDeCompra.COMPRA_INICIAL, null)
            assertEquals(FaseDeCompra.PENDIENTE, s.estado.fase)
        }
        assertNull(datos())
        assertTrue(play.reconocidas.isEmpty())
        assertTrue(servidor.solicitudes.isEmpty())
    }

    @Test
    fun `cancelar o un error de Play no conceden nada`() {
        play.siguiente = ResultadoDeCompra.Cancelada
        servicio().also { it.comprar(TipoDeCompra.COMPRA_INICIAL, null); assertEquals(FaseDeCompra.CANCELADA, it.estado.fase) }
        play.siguiente = ResultadoDeCompra.Error("PLAY_NO_DISPONIBLE")
        servicio().also { it.comprar(TipoDeCompra.COMPRA_INICIAL, null); assertEquals(FaseDeCompra.ERROR, it.estado.fase); assertEquals("PLAY_NO_DISPONIBLE", it.estado.codigo) }
        assertNull(datos())
    }

    @Test
    fun `una firma que no es de Google se rechaza sin conceder, reconocer ni llamar al servicio`() {
        play.siguiente = ResultadoDeCompra.Exitosa(compra(firmaValida = false))
        val s = servicio()
        s.comprar(TipoDeCompra.COMPRA_INICIAL, null)
        assertEquals(FaseDeCompra.RECHAZADA, s.estado.fase)
        assertEquals("FIRMA_INVALIDA", s.estado.codigo)
        assertNull(datos()); assertTrue(play.reconocidas.isEmpty()); assertTrue(servidor.solicitudes.isEmpty())
    }

    @Test
    fun `una compra hecha para OTRA cuenta (o sin identificador) se rechaza localmente`() {
        for (otra in listOf(IdentificadorDeCuenta.ofuscado(CuentaId.de("bbbbbbbb-0000-4000-8000-000000000002")), null)) {
            play.siguiente = ResultadoDeCompra.Exitosa(compra(cuentaOfuscada = otra))
            val s = servicio()
            s.comprar(TipoDeCompra.COMPRA_INICIAL, null)
            assertEquals("CUENTA_NO_COINCIDE", s.estado.codigo)
        }
        assertNull(datos()); assertTrue(servidor.solicitudes.isEmpty()); assertTrue(play.reconocidas.isEmpty())
    }

    @Test
    fun `una compra ya atada a otra cuenta en el servicio se rechaza sin derecho ni reconocimiento`() {
        servidor.respuesta = { RespuestaHttp(409, """{"codigo":"COMPRA_DE_OTRA_CUENTA"}""") }
        play.siguiente = ResultadoDeCompra.Exitosa(compra())
        val s = servicio()
        s.comprar(TipoDeCompra.COMPRA_INICIAL, null)
        assertEquals(FaseDeCompra.RECHAZADA, s.estado.fase)
        assertEquals("COMPRA_DE_OTRA_CUENTA", s.estado.codigo)
        assertNull(datos()); assertTrue("sin reconocer: Google la reembolsa sola a los 3 dias", play.reconocidas.isEmpty())
    }

    @Test
    fun `si el servicio cae al comprar hay derecho PROVISIONAL, compra reconocida y sincronizacion pendiente`() {
        servidor.respuesta = { throw IOException("sin red") }
        play.siguiente = ResultadoDeCompra.Exitosa(compra())
        val s = servicio()
        s.comprar(TipoDeCompra.COMPRA_INICIAL, null)
        assertEquals(FaseDeCompra.PROVISIONAL, s.estado.fase)
        assertTrue("tiene derecho provisional", vigente())
        assertTrue(datos()!!.sincronizacionPendiente)
        assertEquals(ahora, datos()!!.ultimaConfirmacion)
        assertEquals(listOf("p"), play.reconocidas)
        assertFalse("el token de la compra no se guarda", String(java.io.File(carpeta.root, "derecho-${cuenta.huella}.dat").readBytes()).contains("secreto"))
    }

    @Test
    fun `sin sesion tambien es provisional, y la suscripcion provisional dura como mucho un ano desde la compra`() {
        sesion = null
        play.siguiente = ResultadoDeCompra.Exitosa(compra(tipo = TipoDeCompra.SUSCRIPCION))
        val s = servicio()
        s.comprar(TipoDeCompra.SUSCRIPCION, null)
        assertEquals(FaseDeCompra.PROVISIONAL, s.estado.fase)
        assertEquals(ahora.minusSeconds(60).plus(Duration.ofDays(365)), datos()!!.suscripcion!!.vigenteHasta)
    }

    @Test
    fun `al sincronizar, el servicio confirma el derecho provisional y se apaga la marca`() {
        servidor.respuesta = { throw IOException("sin red") }
        play.siguiente = ResultadoDeCompra.Exitosa(compra())
        servicio().comprar(TipoDeCompra.COMPRA_INICIAL, null)
        assertTrue(datos()!!.sincronizacionPendiente)
        // vuelve el servicio; Play entrega la misma compra al restaurar
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:59:00Z")) }
        play.existentes = listOf(compra(reconocida = true))
        val s = servicio()
        s.sincronizarSiHaceFalta()
        assertEquals(FaseDeCompra.COMPLETADA, s.estado.fase)
        assertFalse(datos()!!.sincronizacionPendiente)
        assertTrue(vigente())
    }

    @Test
    fun `sin nada pendiente, sincronizar no hace nada ni llama a nadie`() {
        servicio().sincronizarSiHaceFalta()
        assertTrue(servidor.solicitudes.isEmpty())
    }

    @Test
    fun `una compra ya reconocida no se vuelve a reconocer`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:59:00Z")) }
        play.siguiente = ResultadoDeCompra.Exitosa(compra(reconocida = true))
        servicio().comprar(TipoDeCompra.COMPRA_INICIAL, null)
        assertTrue(play.reconocidas.isEmpty())
    }

    @Test
    fun `mientras hay una compra en curso no se admite otra`() {
        val s = ServicioDeCompras(object : ClienteDeCompras by play {
            override fun comprar(actividad: Activity?, tipo: TipoDeCompra, cuentaOfuscada: String, alTerminar: (ResultadoDeCompra) -> Unit) = Unit // Play no contesta aún
        }, servicioHttp(), almacen, validador, reloj, idOfuscado, directo)
        assertTrue(s.comprar(TipoDeCompra.COMPRA_INICIAL, null))
        assertEquals(FaseDeCompra.ESPERANDO_PLAY, s.estado.fase)
        assertFalse(s.comprar(TipoDeCompra.SUSCRIPCION, null))
        assertFalse(s.restaurar())
    }

    // ------------------------------------------------------------------------------------------------ restaurar
    @Test
    fun `restaurar con una compra de esta cuenta en Play la verifica y concede`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:59:00Z")) }
        play.existentes = listOf(compra(reconocida = true))
        val s = servicio()
        s.restaurar()
        assertEquals(FaseDeCompra.COMPLETADA, s.estado.fase)
        assertTrue(vigente())
    }

    @Test
    fun `restaurar en un telefono nuevo (Play sin compras) toma lo que el servicio tiene de ESTA cuenta`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-06-01T00:00:00Z", confirmada = "2026-11-18T12:00:00Z")) }
        play.existentes = emptyList()
        val s = servicio()
        s.restaurar()
        assertEquals(FaseDeCompra.COMPLETADA, s.estado.fase)
        assertEquals("RESTAURADA", s.estado.codigo)
        assertTrue(vigente())
        assertEquals("/consultar", "/" + servidor.solicitudes.single().url.substringAfterLast('/'))
    }

    @Test
    fun `restaurar sin compras ni derecho en el servicio no concede nada y lo dice`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho(null)) }
        val s = servicio()
        s.restaurar()
        assertEquals("SIN_COMPRAS", s.estado.codigo)
        assertNull(datos())
    }

    @Test
    fun `una compra de otra cuenta en Play no concede aunque Play la entregue, y no tapa la compra propia`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:59:00Z")) }
        val ajena = compra(cuentaOfuscada = IdentificadorDeCuenta.ofuscado(CuentaId.de("bbbbbbbb-0000-4000-8000-000000000002")), token = "tok-ajeno-0000000001")
        play.existentes = listOf(ajena, compra(reconocida = true))
        val s = servicio()
        s.restaurar()
        assertEquals(FaseDeCompra.COMPLETADA, s.estado.fase)
        assertEquals("solo se pregunto al servicio por la compra propia", 1, servidor.solicitudes.size)
    }

    @Test
    fun `restaurar sin Play y sin servicio es un error de conexion y no concede`() {
        servidor.respuesta = { throw IOException("sin red") }
        play.existentes = null
        val s = servicio()
        s.restaurar()
        assertEquals(FaseDeCompra.ERROR, s.estado.fase)
        assertEquals("SIN_CONEXION", s.estado.codigo)
        assertNull(datos())
    }

    @Test
    fun `restaurar sin Play pero con el servicio devuelve el derecho de la cuenta`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-06-01T00:00:00Z")) }
        play.existentes = null
        val s = servicio()
        s.restaurar()
        assertEquals(FaseDeCompra.COMPLETADA, s.estado.fase)
        assertTrue(vigente())
    }

    @Test
    fun `lo que se envia al servicio nunca contiene correo, UID ni identificadores`() {
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-18T11:59:00Z")) }
        play.existentes = listOf(compra())
        servicio().restaurar()
        for (s in servidor.solicitudes) {
            val todo = (s.cuerpo ?: "") + s.url
            assertFalse(todo.contains("@") || todo.contains(cuenta.uid) || todo.contains(idOfuscado) || todo.contains(cuenta.huella))
        }
    }

    // ------------------------------------------------------------------------------------------------ oferta y rutas
    @Test
    fun `la oferta se muestra sin derecho y Mas tarde la oculta una semana sin perder nada`() {
        val oferta = AlmacenDeOferta(carpeta.root, cuenta, reloj)
        assertTrue(oferta.debeMostrar(tieneDerecho = false))
        assertFalse("con derecho no se ofrece", oferta.debeMostrar(tieneDerecho = true))
        oferta.posponer()
        assertFalse(oferta.debeMostrar(false))
        assertTrue("tras una semana vuelve", AlmacenDeOferta(carpeta.root, cuenta, Clock.fixed(ahora.plus(Duration.ofDays(7)), ZoneOffset.UTC)).debeMostrar(false))
        assertFalse("antes de una semana no", AlmacenDeOferta(carpeta.root, cuenta, Clock.fixed(ahora.plus(Duration.ofDays(6)), ZoneOffset.UTC)).debeMostrar(false))
    }

    @Test
    fun `un archivo de oferta danado se trata como sin posponer`() {
        java.io.File(carpeta.root, "oferta-${cuenta.huella}.json").writeText("{ no es json")
        assertTrue(AlmacenDeOferta(carpeta.root, cuenta, reloj).debeMostrar(false))
    }

    private fun api(pantalla: Activity? = null) = ApiLocal(rutasDeCompras(servicio(), AlmacenDeOferta(carpeta.root, cuenta, reloj)) { pantalla }, ControlAbierto)
    private fun post(a: ApiLocal, ruta: String, cuerpo: Map<String, Any?>? = null) = a.manejar(Solicitud("n", "POST", ruta, emptyMap(), cuerpo))

    @Test
    fun `comprar sin pantalla es 409, con un tipo invalido es 400, y la oferta se pospone con 204`() {
        val a = api()
        assertEquals(409, post(a, "/derecho/comprar", mapOf("tipo" to "COMPRA_INICIAL")).estado)
        assertEquals(400, post(a, "/derecho/comprar", mapOf("tipo" to "REGALO")).estado)
        assertEquals(400, post(a, "/derecho/comprar", mapOf("tipo" to "COMPRA_INICIAL", "correo" to "x@y.z")).estado)
        assertEquals(400, post(a, "/derecho/comprar").estado)
        assertEquals(204, post(a, "/derecho/oferta/posponer").estado)
        assertEquals(202, post(a, "/derecho/restaurar").estado)
    }

    @Test
    fun `GET derecho trae el estado de la compra, los productos con su precio y si toca la oferta`() {
        val s = servicio()
        s.cargarProductos()
        val extra = extrasDeDerecho(s, AlmacenDeOferta(carpeta.root, cuenta, reloj)) { false }
        assertEquals(mapOf("fase" to FaseDeCompra.INACTIVO, "codigo" to null), extra["compra"])
        assertEquals(true, extra["ofertaPendiente"])
        assertEquals("MX$ 100", ((extra["productos"] as List<*>).single() as Map<*, *>)["precio"])
        assertEquals(false, extrasDeDerecho(s, AlmacenDeOferta(carpeta.root, cuenta, reloj)) { true }["ofertaPendiente"])
        assertNotNull(extra["productos"])
    }

    @Test
    fun `el derecho provisional se guarda y se lee con su marca de sincronizacion`() {
        val d = DatosDeDerecho(ultimaConfirmacion = ahora, sincronizacionPendiente = true)
        almacen.guardar(d)
        assertEquals(d, datos())
        almacen.guardar(d.copy(sincronizacionPendiente = false))
        assertFalse(datos()!!.sincronizacionPendiente)
    }

    @Test
    fun `la respuesta del servicio trae la marca de revision y si falta o no es verdadera no hay revision`() {
        val con = { extra: String -> """{"compraInicial":{"compradaEn":"2026-11-18T11:59:00Z","reembolsada":false},"suscripcion":null,"ultimaConfirmacion":"2026-11-18T12:00:00Z"$extra}""" }
        for ((extra, esperado) in listOf("" to false, ",\"enRevision\":false" to false, ",\"enRevision\":true" to true, ",\"enRevision\":\"true\"" to false, ",\"enRevision\":1" to false)) {
            servidor.respuesta = { RespuestaHttp(200, con(extra)) }
            val r = servicioHttp().consultar()
            assertTrue(r.toString(), r is ResultadoDelServicio.Concedido)
            assertEquals(extra, esperado, (r as ResultadoDelServicio.Concedido).datos.enRevision)
        }
    }

    @Test
    fun `sincronizar con una cuenta en revision pregunta al servicio y aplica lo que confirme, sin tocar el estado de compra`() {
        val s = servicio()
        almacen.guardar(DatosDeDerecho(CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), null, ahora.minusSeconds(60), enRevision = true))
        servidor.respuesta = { RespuestaHttp(200, Servidor.derecho("2026-11-01T00:00:00Z")) } // Google ya confirmo: sin revision
        s.sincronizarSiHaceFalta()
        assertEquals(1, servidor.solicitudes.size)
        assertTrue(servidor.solicitudes[0].url.endsWith("/functions/v1/consultar"))
        assertFalse(datos()!!.enRevision)
        assertEquals(FaseDeCompra.INACTIVO, s.estado.fase)
    }

    @Test
    fun `una respuesta vacia, una caida o la falta de sesion no cambian nada ni renuevan la gracia`() {
        val antes = DatosDeDerecho(CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), null, ahora.minusSeconds(3 * 86_400), enRevision = true)
        for (caso in 0..2) {
            almacen.guardar(antes)
            servidor.solicitudes.clear()
            when (caso) {
                0 -> servidor.respuesta = { RespuestaHttp(200, Servidor.derecho(null)) }
                1 -> servidor.respuesta = { throw IOException("sin red") }
                else -> sesion = null
            }
            servicio().sincronizarSiHaceFalta()
            assertEquals("caso $caso: sigue igual", antes, datos())
            sesion = "acceso-de-prueba"
        }
    }

    @Test
    fun `la sincronizacion respeta el limite de una vez al dia y no se hace sin compras`() {
        val s = servicio()
        s.sincronizarSiHaceFalta() // sin nada guardado
        assertTrue(servidor.solicitudes.isEmpty())
        almacen.guardar(DatosDeDerecho(CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), null, ahora.minusSeconds(23 * 3600)))
        s.sincronizarSiHaceFalta()
        assertTrue("confirmada hace 23 horas: no hace falta", servidor.solicitudes.isEmpty())
        almacen.guardar(DatosDeDerecho(CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), null, ahora.minusSeconds(24 * 3600)))
        s.sincronizarSiHaceFalta()
        assertEquals("confirmada hace 24 horas: toca", 1, servidor.solicitudes.size)
        almacen.guardar(DatosDeDerecho(null, null, ahora.minusSeconds(10 * 86_400)))
        servidor.solicitudes.clear()
        s.sincronizarSiHaceFalta()
        assertTrue("sin compra ni suscripcion no hay nada que confirmar", servidor.solicitudes.isEmpty())
    }
}
