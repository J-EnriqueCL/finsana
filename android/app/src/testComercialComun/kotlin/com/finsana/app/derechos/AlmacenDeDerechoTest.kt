package com.finsana.app.derechos

import com.finsana.app.cuentas.CuentaId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** S4: el almacén del derecho con una firma HMAC en memoria (en el emulador, las autopruebas usan el Keystore real) y un tiempo controlado. */
class AlmacenDeDerechoTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    private class Hmac(var clave: ByteArray = ByteArray(32) { 7 }) : FirmadorDeDerecho {
        private fun mac(b: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(clave, "HmacSHA256")); doFinal(b) }
        override fun firmar(bytes: ByteArray) = mac(bytes)
        override fun verificar(bytes: ByteArray, firma: ByteArray) = MessageDigest.isEqual(mac(bytes), firma)
    }

    private class Tiempo(var ahora: Instant, var arranque: Long = 5_000_000L, var id: Long = 3L) : FuenteDeTiempo {
        override fun ahora() = ahora
        override fun relojDeArranqueMs() = arranque
        override fun idDeArranque() = id
    }

    private val uidA = CuentaId.de("aaaaaaaa-0000-4000-8000-000000000001")
    private val uidB = CuentaId.de("bbbbbbbb-0000-4000-8000-000000000002")
    private val t0 = Instant.parse("2026-11-18T12:00:00Z")
    private val datos = DatosDeDerecho(CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), Suscripcion(EstadoSuscripcion.ACTIVA, Instant.parse("2027-02-01T00:00:00Z")), t0)

    private fun almacen(cuenta: CuentaId = uidA, firmador: FirmadorDeDerecho = Hmac(), tiempo: FuenteDeTiempo = Tiempo(t0)) =
        AlmacenDeDerecho(carpeta.root, cuenta, firmador, tiempo)

    private fun archivo(cuenta: CuentaId = uidA) = File(carpeta.root, "derecho-${cuenta.huella}.dat")

    @Test
    fun `sin archivo la lectura es ausente`() {
        assertEquals(LecturaDeDerecho.Ausente, almacen().leer())
    }

    @Test
    fun `lo guardado se lee igual y el archivo es de esa cuenta`() {
        val a = almacen()
        a.guardar(datos)
        val l = a.leer()
        assertTrue(l.toString(), l is LecturaDeDerecho.Valida)
        l as LecturaDeDerecho.Valida
        assertEquals(datos, l.datos)
        assertFalse(l.relojSospechoso)
        assertTrue(archivo().exists())
        assertFalse("no deja temporales", File(carpeta.root, archivo().name + ".tmp").exists())
    }

    @Test
    fun `datos vacios tambien se guardan y se leen`() {
        val a = almacen()
        a.guardar(DatosDeDerecho.NINGUNO)
        assertEquals(DatosDeDerecho.NINGUNO, (a.leer() as LecturaDeDerecho.Valida).datos)
    }

    @Test
    fun `el archivo no contiene el UID, ni correos, ni tokens, y su carpeta no es la de las bases`() {
        almacen().guardar(datos)
        val crudo = String(archivo().readBytes(), Charsets.US_ASCII)
        val claro = String(Base64.getDecoder().decode(crudo.substringBefore('.')), Charsets.UTF_8)
        assertFalse(claro.contains(uidA.uid) || crudo.contains(uidA.uid))
        assertFalse(claro.contains("@"))
        assertFalse(claro.contains("token", ignoreCase = true))
        assertTrue(claro.contains(uidA.huella))
        assertFalse(archivo().name.endsWith(".db"))
    }

    @Test
    fun `editar cualquier parte del archivo lo deja alterado`() {
        val a = almacen()
        a.guardar(datos)
        val original = archivo().readBytes()
        for (i in listOf(0, 5, original.size / 2, original.size - 3)) {
            val editado = original.copyOf()
            editado[i] = if (editado[i] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte()
            archivo().writeBytes(editado)
            assertTrue("posicion $i: ${a.leer()}", a.leer() is LecturaDeDerecho.Alterada)
        }
        archivo().writeBytes(original)
        assertTrue("restaurado el original vuelve a ser valido", a.leer() is LecturaDeDerecho.Valida)
    }

    @Test
    fun `contenido que no es de este formato esta alterado y nunca se borra`() {
        val a = almacen()
        for (basura in listOf(ByteArray(0), "hola".toByteArray(), "a.b".toByteArray(), "%%%.%%%".toByteArray(), ByteArray(300) { it.toByte() })) {
            archivo().writeBytes(basura)
            assertTrue(a.leer() is LecturaDeDerecho.Alterada)
            assertTrue("no se borra", archivo().exists())
        }
    }

    @Test
    fun `una firma hecha con otra clave no vale (la clave del Keystore se perdio o cambio)`() {
        almacen(firmador = Hmac(ByteArray(32) { 1 })).guardar(datos)
        assertTrue(almacen(firmador = Hmac(ByteArray(32) { 2 })).leer() is LecturaDeDerecho.Alterada)
    }

    @Test
    fun `el archivo de una cuenta no sirve para otra`() {
        almacen(uidA).guardar(datos)
        archivo(uidA).copyTo(archivo(uidB))
        val l = almacen(uidB).leer()
        assertTrue(l.toString(), l is LecturaDeDerecho.Alterada)
        assertEquals("cuenta", (l as LecturaDeDerecho.Alterada).motivo)
        assertTrue(almacen(uidA).leer() is LecturaDeDerecho.Valida)
    }

    @Test
    fun `cada cuenta tiene su archivo y no se mezclan`() {
        val otros = DatosDeDerecho(CompraInicial(Instant.parse("2026-01-01T00:00:00Z")), null, t0)
        almacen(uidA).guardar(datos)
        almacen(uidB).guardar(otros)
        assertEquals(datos, (almacen(uidA).leer() as LecturaDeDerecho.Valida).datos)
        assertEquals(otros, (almacen(uidB).leer() as LecturaDeDerecho.Valida).datos)
        assertNotEquals(archivo(uidA).name, archivo(uidB).name)
    }

    @Test
    fun `borrar elimina el archivo de esa cuenta y solo ese`() {
        almacen(uidA).guardar(datos)
        almacen(uidB).guardar(datos)
        almacen(uidA).borrar()
        assertEquals(LecturaDeDerecho.Ausente, almacen(uidA).leer())
        assertTrue(almacen(uidB).leer() is LecturaDeDerecho.Valida)
    }

    // ------------------------------------------------------------------------------------------------ ancla de tiempo
    @Test
    fun `devolver el reloj hacia atras se detecta, aun despues de un reinicio`() {
        val t = Tiempo(t0)
        val a = almacen(tiempo = t)
        a.guardar(datos)
        // mismo arranque: la hora de pared retrocede mientras el reloj monótono avanza
        t.ahora = t0.minus(Duration.ofDays(2)); t.arranque += 60_000
        assertTrue((a.leer() as LecturaDeDerecho.Valida).relojSospechoso)
        // otro arranque: sin reloj monótono comparable, la mayor hora ya vista delata el retroceso
        t.id = 4L; t.arranque = 1_000L
        assertTrue((a.leer() as LecturaDeDerecho.Valida).relojSospechoso)
    }

    @Test
    fun `el paso normal del tiempo y adelantar el reloj no son sospechosos`() {
        val t = Tiempo(t0)
        val a = almacen(tiempo = t)
        a.guardar(datos)
        t.ahora = t0.plus(Duration.ofHours(3)); t.arranque += 3 * 3_600_000L
        assertFalse((a.leer() as LecturaDeDerecho.Valida).relojSospechoso)
        t.ahora = t0.plus(Duration.ofDays(60)) // reloj adelantado: solo acorta el derecho
        assertFalse((a.leer() as LecturaDeDerecho.Valida).relojSospechoso)
    }

    @Test
    fun `una diferencia pequeña entre relojes se tolera`() {
        val t = Tiempo(t0)
        val a = almacen(tiempo = t)
        a.guardar(datos)
        t.ahora = t0.minusSeconds(30)
        assertFalse((a.leer() as LecturaDeDerecho.Valida).relojSospechoso)
    }

    @Test
    fun `la mayor hora vista solo avanza y no se actualiza si el reloj parece atrasado`() {
        val t = Tiempo(t0)
        val a = almacen(tiempo = t)
        a.guardar(datos)
        t.ahora = t0.plus(Duration.ofHours(5)); t.arranque += 5 * 3_600_000L
        a.leer() // renueva la mayor hora vista
        t.ahora = t0.plus(Duration.ofHours(2)); t.arranque += 60_000L // vuelve hacia atrás
        assertTrue((a.leer() as LecturaDeDerecho.Valida).relojSospechoso)
        assertTrue("sigue sospechoso en la siguiente lectura", (a.leer() as LecturaDeDerecho.Valida).relojSospechoso)
    }

    @Test
    fun `la funcion pura del ancla distingue los casos`() {
        val ancla = AnclaDeTiempo(t0, 1_000L, 9L)
        assertFalse(AnclaDeTiempo.relojAtrasado(ancla, t0, t0.plusSeconds(10), 11_000L, 9L))
        assertTrue(AnclaDeTiempo.relojAtrasado(ancla, t0, t0.minus(Duration.ofHours(1)), 1_500L, 9L))
        // sin identificador de arranque (-1) solo cuenta la mayor hora vista
        assertFalse(AnclaDeTiempo.relojAtrasado(AnclaDeTiempo(t0, 1_000L, -1L), t0, t0.plusSeconds(1), 1_000L, -1L))
    }

    @Test
    fun `una escritura interrumpida no deja un archivo a medias que parezca valido`() {
        val a = almacen()
        a.guardar(datos)
        File(carpeta.root, archivo().name + ".tmp").writeBytes("a medias".toByteArray()) // un temporal huérfano de un corte
        assertTrue(a.leer() is LecturaDeDerecho.Valida)
        a.guardar(datos.copy(ultimaConfirmacion = t0.plusSeconds(5)))
        assertEquals(t0.plusSeconds(5), (a.leer() as LecturaDeDerecho.Valida).datos.ultimaConfirmacion)
    }

    @Test
    fun `una cuenta con carpeta inexistente se crea al guardar`() {
        val sub = File(carpeta.root, "a/b/c")
        AlmacenDeDerecho(sub, uidA, Hmac(), Tiempo(t0)).guardar(datos)
        assertTrue(File(sub, "derecho-${uidA.huella}.dat").exists())
        try {
            AlmacenDeDerecho(File(carpeta.root, "x"), uidA, Hmac(), Tiempo(t0)).leer()
        } catch (e: Exception) {
            fail("leer sin carpeta no debe lanzar")
        }
    }

    @Test
    fun `la marca de revision se guarda y se lee, y por omision es falsa`() {
        val a = almacen()
        a.guardar(datos.copy(enRevision = true))
        assertTrue((a.leer() as LecturaDeDerecho.Valida).datos.enRevision)
        a.guardar(datos)
        assertFalse((a.leer() as LecturaDeDerecho.Valida).datos.enRevision)
    }

    @Test
    fun `un archivo escrito antes de los contracargos (sin el campo) se lee como sin revision, y sigue firmado y valido`() {
        val firmador = Hmac()
        val a = almacen(firmador = firmador)
        a.guardar(datos)
        val partes = String(archivo().readBytes(), Charsets.US_ASCII).split('.')
        val payload = String(Base64.getDecoder().decode(partes[0]), Charsets.UTF_8)
        assertTrue(payload.contains("\"enRevision\":false,"))
        val antiguo = payload.replace("\"enRevision\":false,", "").toByteArray(Charsets.UTF_8)
        archivo().writeBytes(Base64.getEncoder().encode(antiguo) + '.'.code.toByte() + Base64.getEncoder().encode(firmador.firmar(antiguo)))
        val l = a.leer()
        assertTrue(l.toString(), l is LecturaDeDerecho.Valida)
        assertFalse((l as LecturaDeDerecho.Valida).datos.enRevision)
        assertEquals(datos, l.datos)
    }

    @Test
    fun `quitar o agregar la marca de revision a mano deja el archivo alterado`() {
        val firmador = Hmac()
        val a = almacen(firmador = firmador)
        a.guardar(datos.copy(enRevision = true))
        val partes = String(archivo().readBytes(), Charsets.US_ASCII).split('.')
        val payload = String(Base64.getDecoder().decode(partes[0]), Charsets.UTF_8)
        val editado = payload.replace("\"enRevision\":true", "\"enRevision\":false").toByteArray(Charsets.UTF_8)
        archivo().writeBytes(Base64.getEncoder().encode(editado) + '.'.code.toByte() + partes[1].toByteArray(Charsets.US_ASCII))
        assertTrue("quitar la marca sin la clave no vale", a.leer() is LecturaDeDerecho.Alterada)
    }
}
