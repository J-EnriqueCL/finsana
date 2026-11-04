package com.finsana.usuario.domain

import com.finsana.shared.domain.LimiteExcedidoException
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** Parámetros del MVP. No son una configuración validada contra ataques reales. */
data class ParametrosLimite(
    val fallosPorCuenta: Int = 5,
    val fallosPorIp: Int = 30,
    val ventana: Duration = Duration.ofMinutes(15),
    val registrosPorIp: Int = 10,
    val ventanaRegistro: Duration = Duration.ofHours(1),
    /** Máximo de claves distintas guardadas por contador. */
    val capacidad: Int = 10_000,
) {
    init {
        require(fallosPorCuenta > 0 && fallosPorIp > 0 && registrosPorIp > 0) { "Los máximos deben ser positivos" }
        require(!ventana.isNegative && !ventana.isZero && !ventanaRegistro.isNegative && !ventanaRegistro.isZero) {
            "Las ventanas deben ser positivas"
        }
        require(capacidad > 0) { "La capacidad debe ser positiva" }
    }
}

/**
 * Contador de eventos por clave en una ventana deslizante, **seguro entre hilos**, con memoria **acotada** y
 * entradas que **expiran**:
 * - una clave se bloquea cuando acumula [maximo] eventos dentro de [ventana]; se libera cuando el más antiguo sale de ella;
 * - las marcas viejas se descartan al consultar y, como máximo una vez por minuto, en un barrido de todo el mapa;
 * - nunca hay más de [capacidad] claves. Al llenarse se descartan primero las expiradas y después las menos usadas
 *   recientemente. Así un atacante que inventa correos no hace crecer la memoria, aunque sí puede desalojar
 *   contadores ajenos (lo frena el límite por IP; ver docs/seguridad.md).
 *
 * El tiempo viene de un [Clock] inyectable. Todo el estado es local a la instancia y se pierde al reiniciar.
 */
class VentanaDeslizante(
    private val maximo: Int,
    private val ventana: Duration,
    private val capacidad: Int,
    private val reloj: Clock,
) {
    // Orden de acceso: la primera clave es la menos usada recientemente.
    private val entradas = LinkedHashMap<String, ArrayDeque<Instant>>(16, 0.75f, true)
    private var ultimoBarrido: Instant = reloj.instant()

    /** Espera necesaria antes de poder volver a intentar, o `null` si la clave no está bloqueada. */
    @Synchronized
    fun bloqueo(clave: String): Duration? {
        val ahora = reloj.instant()
        barrerSiToca(ahora)
        val marcas = entradas[clave] ?: return null
        descartarExpiradas(marcas, ahora)
        if (marcas.isEmpty()) {
            entradas.remove(clave)
            return null
        }
        return if (marcas.size >= maximo) espera(marcas.first(), ahora) else null
    }

    @Synchronized
    fun registrar(clave: String) {
        val ahora = reloj.instant()
        barrerSiToca(ahora)
        val marcas = entradas.getOrPut(clave) { ArrayDeque() }
        descartarExpiradas(marcas, ahora)
        marcas.addLast(ahora)
        while (marcas.size > maximo) marcas.removeFirst()
        acotar(ahora)
    }

    /** Comprueba y registra de forma atómica. @return la espera si ya estaba bloqueada (y no registra), `null` si registró. */
    @Synchronized
    fun intentar(clave: String): Duration? = bloqueo(clave) ?: run { registrar(clave); null }

    @Synchronized
    fun olvidar(clave: String) {
        entradas.remove(clave)
    }

    @Synchronized
    fun tamano(): Int = entradas.size

    private fun espera(masAntigua: Instant, ahora: Instant): Duration {
        val restante = Duration.between(ahora, masAntigua.plus(ventana))
        return if (restante < Duration.ofSeconds(1)) Duration.ofSeconds(1) else restante
    }

    private fun descartarExpiradas(marcas: ArrayDeque<Instant>, ahora: Instant) {
        val limite = ahora.minus(ventana)
        while (marcas.isNotEmpty() && !marcas.first().isAfter(limite)) marcas.removeFirst()
    }

    private fun barrerSiToca(ahora: Instant) {
        if (Duration.between(ultimoBarrido, ahora) < Duration.ofMinutes(1)) return
        ultimoBarrido = ahora
        purgar(ahora)
    }

    private fun purgar(ahora: Instant) {
        val iterador = entradas.entries.iterator()
        while (iterador.hasNext()) {
            val marcas = iterador.next().value
            descartarExpiradas(marcas, ahora)
            if (marcas.isEmpty()) iterador.remove()
        }
    }

    private fun acotar(ahora: Instant) {
        if (entradas.size <= capacidad) return
        purgar(ahora)
        val iterador = entradas.entries.iterator()
        while (entradas.size > capacidad && iterador.hasNext()) {
            iterador.next()
            iterador.remove()
        }
    }
}

/**
 * Límites de intentos del MVP, **independientes** entre sí:
 * - fallos de inicio de sesión por cuenta (correo normalizado), existan o no;
 * - fallos de inicio de sesión por dirección remota;
 * - intentos de registro por dirección remota.
 *
 * Se consultan **antes** de cualquier trabajo con contraseñas. La dirección es la del socket (`remoteAddr`); no se
 * confía en `X-Forwarded-For`. Detrás de un proxy todos los clientes compartirían dirección: la confianza en proxies
 * se decide al desplegar.
 */
class LimitadorIntentos(parametros: ParametrosLimite, reloj: Clock) {
    private val porCuenta = VentanaDeslizante(parametros.fallosPorCuenta, parametros.ventana, parametros.capacidad, reloj)
    private val porIp = VentanaDeslizante(parametros.fallosPorIp, parametros.ventana, parametros.capacidad, reloj)
    private val registroPorIp =
        VentanaDeslizante(parametros.registrosPorIp, parametros.ventanaRegistro, parametros.capacidad, reloj)

    /** @throws LimiteExcedidoException si la cuenta o la dirección están bloqueadas. */
    fun verificarInicioSesion(cuenta: String, ip: String) {
        val espera = listOfNotNull(porCuenta.bloqueo(cuenta), porIp.bloqueo(ip)).maxOrNull() ?: return
        throw LimiteExcedidoException(espera)
    }

    fun registrarFallo(cuenta: String, ip: String) {
        porCuenta.registrar(cuenta)
        porIp.registrar(ip)
    }

    /** Un acceso correcto reinicia el contador de **esa cuenta**; el de la dirección no se reinicia. */
    fun registrarExito(cuenta: String) = porCuenta.olvidar(cuenta)

    /** Cada intento de registro cuenta, termine bien o mal. @throws LimiteExcedidoException si la dirección agotó su cupo. */
    fun intentarRegistro(ip: String) {
        registroPorIp.intentar(ip)?.let { throw LimiteExcedidoException(it) }
    }

    /** Claves guardadas en (cuenta, ip, registro). Para pruebas y diagnóstico; no expone los valores. */
    fun tamanos() = Triple(porCuenta.tamano(), porIp.tamano(), registroPorIp.tamano())
}
