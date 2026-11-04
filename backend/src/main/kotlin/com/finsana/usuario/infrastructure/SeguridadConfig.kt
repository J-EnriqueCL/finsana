package com.finsana.usuario.infrastructure

import com.fasterxml.jackson.databind.ObjectMapper
import com.finsana.usuario.domain.CodificadorContrasena
import com.finsana.usuario.domain.LimitadorIntentos
import com.finsana.usuario.domain.RegistroUsuarioService
import com.finsana.usuario.domain.UsuarioRepositorio
import org.springframework.boot.autoconfigure.web.ServerProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.ProviderManager
import org.springframework.security.authentication.dao.DaoAuthenticationProvider
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.DelegatingPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.SecurityContextHolderFilter
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy
import org.springframework.security.web.csrf.CsrfTokenRepository
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler
import org.springframework.security.web.savedrequest.NullRequestCache
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import java.time.Clock

/**
 * Seguridad HTTP: sesión en memoria + cookie `HttpOnly`, CSRF por doble envío de cookie, respuestas JSON.
 * Diseño, flujos y limitaciones: docs/seguridad.md.
 *
 * Todo lo que no es público exige sesión. Orden relevante de la cadena de Spring Security: el filtro CSRF se evalúa
 * **antes** que la autorización, así que una petición que modifica datos sin token válido recibe 403 aunque
 * tampoco tenga sesión; con token válido y sin sesión recibe 401.
 */
@Configuration
@EnableConfigurationProperties(SeguridadProperties::class)
class SeguridadConfig {

    @Bean
    fun codificadorDeContrasenas(): PasswordEncoder {
        // Prefijo {bcrypt}: permite cambiar de algoritmo en el futuro sin invalidar las contraseñas guardadas.
        val delegante = DelegatingPasswordEncoder("bcrypt", mapOf("bcrypt" to BCryptPasswordEncoder()))
        // Un hash sin prefijo conocido no valida ninguna contraseña (en lugar de lanzar una excepción).
        delegante.setDefaultPasswordEncoderForMatches(object : PasswordEncoder {
            override fun encode(rawPassword: CharSequence?): String = throw UnsupportedOperationException()
            override fun matches(rawPassword: CharSequence?, encodedPassword: String?) = false
        })
        return delegante
    }

    @Bean
    fun gestorDeAutenticacion(usuarios: UserDetailsService, codificador: PasswordEncoder): AuthenticationManager {
        val proveedor = DaoAuthenticationProvider(codificador)
        proveedor.setUserDetailsService(usuarios)
        return ProviderManager(proveedor)
    }

    /** CSRF por doble envío: cookie legible por JavaScript (`XSRF-TOKEN`) + cabecera `X-XSRF-TOKEN`. No crea sesiones. */
    @Bean
    fun repositorioCsrf(servidor: ServerProperties): CsrfTokenRepository {
        val cookieSesion = servidor.servlet.session.cookie
        return CookieCsrfTokenRepository.withHttpOnlyFalse().also { repo ->
            repo.setCookieCustomizer { c ->
                c.path(cookieSesion.path ?: "/")
                    .secure(cookieSesion.secure ?: true)
                cookieSesion.sameSite?.let { c.sameSite(it.attributeValue()) }
            }
        }
    }

    @Bean
    fun repositorioDeContexto(): SecurityContextRepository = HttpSessionSecurityContextRepository()

    /** Fijación de sesión (cambio del id) y renovación del token CSRF tras autenticarse. */
    @Bean
    fun estrategiaDeSesion(repositorioCsrf: CsrfTokenRepository): SessionAuthenticationStrategy {
        val csrf = CsrfAuthenticationStrategy(repositorioCsrf).also { it.setRequestHandler(CsrfTokenRequestAttributeHandler()) }
        return CompositeSessionAuthenticationStrategy(listOf(ChangeSessionIdAuthenticationStrategy(), csrf))
    }

    @Bean
    fun limitadorDeIntentos(propiedades: SeguridadProperties, reloj: Clock) =
        LimitadorIntentos(propiedades.intentos.aParametros(), reloj)

    @Bean
    fun inicioSesionService(
        gestor: AuthenticationManager,
        limitador: LimitadorIntentos,
        estrategia: SessionAuthenticationStrategy,
        repositorioContexto: SecurityContextRepository,
    ) = InicioSesionService(gestor, limitador, estrategia, repositorioContexto)

    @Bean
    fun registroUsuarioService(
        usuarios: UsuarioRepositorio,
        codificador: CodificadorContrasena,
        limitador: LimitadorIntentos,
        propiedades: SeguridadProperties,
    ) = RegistroUsuarioService(usuarios, codificador, limitador, propiedades.registroHabilitado)

    @Bean
    fun cadenaDeSeguridad(
        http: HttpSecurity,
        usuarios: UsuarioRepositorio,
        servidor: ServerProperties,
        repositorioCsrf: CsrfTokenRepository,
        repositorioContexto: SecurityContextRepository,
        mapper: ObjectMapper,
    ): SecurityFilterChain {
        http {
            // Sin formLogin, Basic, caché de petición ni CORS: la API solo se usa desde su propio origen.
            formLogin { disable() }
            httpBasic { disable() }
            requestCache { requestCache = NullRequestCache() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.IF_REQUIRED }
            securityContext { securityContextRepository = repositorioContexto }

            csrf {
                csrfTokenRepository = repositorioCsrf
                // La cabecera X-XSRF-TOKEN se compara con la cookie sin transformar; el token no se enmascara
                // porque se entrega a un cliente JSON, no incrustado en HTML comprimido.
                csrfTokenRequestHandler = CsrfTokenRequestAttributeHandler()
            }

            exceptionHandling {
                authenticationEntryPoint = EntradaNoAutenticada(mapper)
                accessDeniedHandler = AccesoDenegadoJson(mapper)
            }

            logout {
                logoutRequestMatcher = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/v1/auth/logout")
                logoutSuccessHandler = HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)
                addLogoutHandler(ExpirarCookieSesion(servidor.servlet.session.cookie))
                invalidateHttpSession = true
                clearAuthentication = true
            }

            authorizeHttpRequests {
                authorize(HttpMethod.GET, "/api/v1/auth/csrf", permitAll)
                authorize(HttpMethod.POST, "/api/v1/auth/registro", permitAll)
                authorize(HttpMethod.POST, "/api/v1/auth/login", permitAll)
                authorize("/error", permitAll)
                authorize(anyRequest, authenticated)
            }

            addFilterAfter<SecurityContextHolderFilter>(FiltroUsuarioActivo(usuarios))
        }
        return http.build()
    }
}
