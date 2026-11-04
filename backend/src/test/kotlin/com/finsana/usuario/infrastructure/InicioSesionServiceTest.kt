package com.finsana.usuario.infrastructure

import com.finsana.RelojPrueba
import com.finsana.shared.domain.CredencialesInvalidasException
import com.finsana.shared.domain.LimiteExcedidoException
import com.finsana.usuario.domain.LimitadorIntentos
import com.finsana.usuario.domain.ParametrosLimite
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.InternalAuthenticationServiceException
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import java.time.Instant
import java.time.ZoneOffset

/** Orden de las comprobaciones del inicio de sesión: los límites van antes de cualquier trabajo con la contraseña. */
class InicioSesionServiceTest {

    private val reloj = RelojPrueba(Instant.parse("2026-11-03T19:00:00Z"), ZoneOffset.UTC)
    private val limitador = LimitadorIntentos(ParametrosLimite(fallosPorCuenta = 2, fallosPorIp = 100), reloj)
    private val gestor = mockk<AuthenticationManager>()
    private val estrategia = mockk<SessionAuthenticationStrategy>(relaxed = true)
    private val servicio = InicioSesionService(gestor, limitador, estrategia, HttpSessionSecurityContextRepository())

    private fun intentar(correo: String = "ana@x.test", password: String = "una-clave-larga-1", ip: String = "10.0.0.1") =
        servicio.iniciar(correo, password, ip, MockHttpServletRequest(), MockHttpServletResponse())

    @Test
    fun `una cuenta bloqueada no llega a verificar la contraseña`() {
        every { gestor.authenticate(any()) } throws BadCredentialsException("x")
        repeat(2) { assertThrows<CredencialesInvalidasException> { intentar() } }
        verify(exactly = 2) { gestor.authenticate(any()) }

        assertThrows<LimiteExcedidoException> { intentar() }
        // Ni siquiera con la contraseña correcta: bloqueada es bloqueada, y sin gastar bcrypt.
        assertThrows<LimiteExcedidoException> { intentar(password = "otra-clave-larga-2") }

        verify(exactly = 2) { gestor.authenticate(any()) }
    }

    @Test
    fun `el bloqueo no distingue mayusculas ni espacios del correo`() {
        every { gestor.authenticate(any()) } throws BadCredentialsException("x")
        assertThrows<CredencialesInvalidasException> { intentar(correo = "ANA@x.test") }
        assertThrows<CredencialesInvalidasException> { intentar(correo = "  Ana@X.test ") }

        assertThrows<LimiteExcedidoException> { intentar(correo = "ana@x.test") }
    }

    @Test
    fun `una contraseña de mas de 72 bytes es un fallo sin pasar por el codificador`() {
        assertThrows<CredencialesInvalidasException> { intentar(password = "ñ".repeat(37)) }
        assertThrows<CredencialesInvalidasException> { intentar(password = "") }

        verify(exactly = 0) { gestor.authenticate(any()) }
    }

    @Test
    fun `un fallo tecnico no cuenta como intento fallido del usuario`() {
        every { gestor.authenticate(any()) } throws InternalAuthenticationServiceException("base de datos caida")

        repeat(5) { assertThrows<InternalAuthenticationServiceException> { intentar() } }

        // Cinco fallos tecnicos no bloquearon la cuenta.
        limitador.verificarInicioSesion("ana@x.test", "10.0.0.1") // lanzaria LimiteExcedidoException si estuviera bloqueada
    }
}
