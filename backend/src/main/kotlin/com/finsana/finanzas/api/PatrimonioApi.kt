package com.finsana.finanzas.api

import com.finsana.finanzas.domain.Activo
import com.finsana.finanzas.domain.ActivoService
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.Deuda
import com.finsana.finanzas.domain.DeudaService
import com.finsana.finanzas.domain.EdicionActivo
import com.finsana.finanzas.domain.EdicionDeuda
import com.finsana.finanzas.domain.Pasivo
import com.finsana.finanzas.domain.PasivoService
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import com.finsana.shared.api.Importe
import com.finsana.shared.domain.UsuarioActual
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.math.BigDecimal

/*
 * Gestión mínima de deudas, activos y otros pasivos. Ningún cuerpo de solicitud incluye propietario ni
 * permite cambiarlo; una propiedad desconocida (p. ej. `usuarioId`) se rechaza con 400.
 */

// ---------------------------------------------------------------------------------------------- deudas

data class DeudaRequest(
    @field:NotBlank(message = "es obligatorio") @field:Size(max = 120, message = "no puede exceder 120 caracteres")
    val nombre: String?,
    @field:NotNull(message = "es obligatorio")
    val tipo: TipoDeuda?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val saldoActual: BigDecimal?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val pagoMensual: BigDecimal?,
    @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 4, fraction = 2, message = "admite hasta 4 enteros y 2 decimales")
    val tasaInteresAnual: BigDecimal? = null,
    val activa: Boolean = true,
) {
    fun aDatos() = DatosDeuda(nombre!!, tipo!!, saldoActual!!, pagoMensual!!, tasaInteresAnual, activa)
}

/** Edición de una deuda. No incluye el saldo: tiene su operación explícita (`PATCH /deudas/{id}/saldo`). */
data class DeudaEdicionRequest(
    @field:NotBlank(message = "es obligatorio") @field:Size(max = 120, message = "no puede exceder 120 caracteres")
    val nombre: String?,
    @field:NotNull(message = "es obligatorio")
    val tipo: TipoDeuda?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val pagoMensual: BigDecimal?,
    @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 4, fraction = 2, message = "admite hasta 4 enteros y 2 decimales")
    val tasaInteresAnual: BigDecimal? = null,
    @field:NotNull(message = "es obligatorio")
    val activa: Boolean?,
) {
    fun aEdicion() = EdicionDeuda(nombre!!, tipo!!, pagoMensual!!, tasaInteresAnual, activa!!)
}

data class SaldoDeudaRequest(
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val saldo: BigDecimal?,
)

data class DeudaResponse(
    val id: Long,
    val nombre: String,
    val tipo: TipoDeuda,
    @get:Importe val saldoActual: BigDecimal,
    /** Cuota mensual PREVISTA. No es un pago real. */
    @get:Importe val pagoMensual: BigDecimal,
    @get:Importe val tasaInteresAnual: BigDecimal?,
    val activa: Boolean,
)

internal fun Deuda.aRespuesta() = DeudaResponse(id, nombre, tipo, saldoActual, pagoMensual, tasaInteresAnual, activa)

@RestController
@RequestMapping("/api/v1/deudas")
class DeudaController(private val servicio: DeudaService, private val usuarioActual: UsuarioActual) {

    @GetMapping
    fun listar(@RequestParam("activa", required = false) activa: Boolean?): List<DeudaResponse> =
        servicio.listar(usuarioActual.id(), activa).map { it.aRespuesta() }

    @PostMapping
    fun crear(@Valid @RequestBody solicitud: DeudaRequest): ResponseEntity<DeudaResponse> {
        val creada = servicio.crear(usuarioActual.id(), solicitud.aDatos())
        val ubicacion = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(creada.id).toUri()
        return ResponseEntity.created(ubicacion).body(creada.aRespuesta())
    }

    @GetMapping("/{id}")
    fun obtener(@PathVariable("id") id: Long): DeudaResponse = servicio.obtener(usuarioActual.id(), id).aRespuesta()

    /** Las deudas se desactivan con `activa = false`; no existe borrado (pueden tener pagos asociados). */
    @PutMapping("/{id}")
    fun editar(@PathVariable("id") id: Long, @Valid @RequestBody solicitud: DeudaEdicionRequest): DeudaResponse =
        servicio.editar(usuarioActual.id(), id, solicitud.aEdicion()).aRespuesta()

    /** Actualización explícita del saldo. Registrar un pago NO modifica el saldo. */
    @PatchMapping("/{id}/saldo")
    fun actualizarSaldo(@PathVariable("id") id: Long, @Valid @RequestBody solicitud: SaldoDeudaRequest): DeudaResponse {
        val usuario = usuarioActual.id()
        servicio.actualizarSaldo(usuario, id, solicitud.saldo!!)
        return servicio.obtener(usuario, id).aRespuesta()
    }
}

// ---------------------------------------------------------------------------------------------- activos

data class ActivoRequest(
    @field:NotBlank(message = "es obligatorio") @field:Size(max = 120, message = "no puede exceder 120 caracteres")
    val nombre: String?,
    @field:NotNull(message = "es obligatorio")
    val tipo: TipoActivo?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val valor: BigDecimal?,
) {
    fun aDatos() = DatosActivo(nombre!!, tipo!!, valor!!)
}

/** Edición de un activo: solo nombre y valor. El tipo es inmutable (otra propiedad se rechaza con 400). */
data class ActivoEdicionRequest(
    @field:NotBlank(message = "es obligatorio") @field:Size(max = 120, message = "no puede exceder 120 caracteres")
    val nombre: String?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val valor: BigDecimal?,
) {
    fun aEdicion() = EdicionActivo(nombre!!, valor!!)
}

data class ReservaEmergenciaRequest(
    @field:NotNull(message = "es obligatorio")
    val esReserva: Boolean?,
)

data class ActivoResponse(
    val id: Long,
    val nombre: String,
    val tipo: TipoActivo,
    @get:Importe val valor: BigDecimal,
    /** La marca aplica al valor completo del activo y solo a activos LIQUIDO. */
    val esReservaEmergencia: Boolean,
)

internal fun Activo.aRespuesta() = ActivoResponse(id, nombre, tipo, valor, esReservaEmergencia)

@RestController
@RequestMapping("/api/v1/activos")
class ActivoController(private val servicio: ActivoService, private val usuarioActual: UsuarioActual) {

    @GetMapping
    fun listar(): List<ActivoResponse> = servicio.listar(usuarioActual.id()).map { it.aRespuesta() }

    @PostMapping
    fun crear(@Valid @RequestBody solicitud: ActivoRequest): ResponseEntity<ActivoResponse> {
        val creado = servicio.crear(usuarioActual.id(), solicitud.aDatos())
        val ubicacion = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(creado.id).toUri()
        return ResponseEntity.created(ubicacion).body(creado.aRespuesta())
    }

    @GetMapping("/{id}")
    fun obtener(@PathVariable("id") id: Long): ActivoResponse = servicio.obtener(usuarioActual.id(), id).aRespuesta()

    @PutMapping("/{id}")
    fun editar(@PathVariable("id") id: Long, @Valid @RequestBody solicitud: ActivoEdicionRequest): ActivoResponse =
        servicio.editar(usuarioActual.id(), id, solicitud.aEdicion()).aRespuesta()

    @DeleteMapping("/{id}")
    fun eliminar(@PathVariable("id") id: Long): ResponseEntity<Void> {
        servicio.eliminar(usuarioActual.id(), id)
        return ResponseEntity.noContent().build()
    }

    /** Marca o desmarca el activo (líquido) como reserva de emergencia. */
    @PutMapping("/{id}/reserva-emergencia")
    fun reservaEmergencia(
        @PathVariable("id") id: Long,
        @Valid @RequestBody solicitud: ReservaEmergenciaRequest,
    ): ActivoResponse = servicio.definirReservaEmergencia(usuarioActual.id(), id, solicitud.esReserva!!).aRespuesta()
}

// ---------------------------------------------------------------------------------------------- pasivos

data class PasivoRequest(
    @field:NotBlank(message = "es obligatorio") @field:Size(max = 120, message = "no puede exceder 120 caracteres")
    val nombre: String?,
    @field:NotNull(message = "es obligatorio") @field:DecimalMin("0", message = "no puede ser negativo")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val monto: BigDecimal?,
) {
    fun aDatos() = DatosPasivo(nombre!!, monto!!)
}

data class PasivoResponse(val id: Long, val nombre: String, @get:Importe val monto: BigDecimal)

internal fun Pasivo.aRespuesta() = PasivoResponse(id, nombre, monto)

@RestController
@RequestMapping("/api/v1/pasivos")
class PasivoController(private val servicio: PasivoService, private val usuarioActual: UsuarioActual) {

    @GetMapping
    fun listar(): List<PasivoResponse> = servicio.listar(usuarioActual.id()).map { it.aRespuesta() }

    @PostMapping
    fun crear(@Valid @RequestBody solicitud: PasivoRequest): ResponseEntity<PasivoResponse> {
        val creado = servicio.crear(usuarioActual.id(), solicitud.aDatos())
        val ubicacion = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(creado.id).toUri()
        return ResponseEntity.created(ubicacion).body(creado.aRespuesta())
    }

    @GetMapping("/{id}")
    fun obtener(@PathVariable("id") id: Long): PasivoResponse = servicio.obtener(usuarioActual.id(), id).aRespuesta()

    @PutMapping("/{id}")
    fun editar(@PathVariable("id") id: Long, @Valid @RequestBody solicitud: PasivoRequest): PasivoResponse =
        servicio.editar(usuarioActual.id(), id, solicitud.aDatos()).aRespuesta()

    @DeleteMapping("/{id}")
    fun eliminar(@PathVariable("id") id: Long): ResponseEntity<Void> {
        servicio.eliminar(usuarioActual.id(), id)
        return ResponseEntity.noContent().build()
    }
}
