package com.finsana.finanzas.api

import com.finsana.finanzas.domain.DatosPerfil
import com.finsana.finanzas.domain.EnfoqueFinanciero
import com.finsana.finanzas.domain.NivelExplicacion
import com.finsana.finanzas.domain.PerfilFinanciero
import com.finsana.finanzas.domain.PerfilService
import com.finsana.finanzas.domain.VistaPreferida
import com.finsana.shared.domain.UsuarioActual
import jakarta.validation.Valid
import jakarta.validation.constraints.NotNull
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

/**
 * Reemplazo completo: todos los campos son obligatorios y una propiedad desconocida (p. ej. `usuarioId`) se rechaza con 400.
 * Metas no existe todavía y no forma parte del perfil.
 */
data class PerfilRequest(
    @field:NotNull(message = "es obligatorio") val enfoque: EnfoqueFinanciero?,
    @field:NotNull(message = "es obligatorio") val vista: VistaPreferida?,
    @field:NotNull(message = "es obligatorio") val explicacion: NivelExplicacion?,
    @field:NotNull(message = "es obligatorio") val moduloGastos: Boolean?,
    @field:NotNull(message = "es obligatorio") val moduloDeudas: Boolean?,
    @field:NotNull(message = "es obligatorio") val moduloReserva: Boolean?,
    @field:NotNull(message = "es obligatorio") val moduloInversiones: Boolean?,
    @field:NotNull(message = "es obligatorio") val moduloAnalisis: Boolean?,
) {
    /** Las reglas de negocio (gastos activo; análisis requiere deudas y reserva) las aplica el núcleo al construir los datos. */
    fun aDatos() = DatosPerfil(
        enfoque!!, vista!!, explicacion!!, moduloGastos!!, moduloDeudas!!, moduloReserva!!, moduloInversiones!!, moduloAnalisis!!,
    )
}

data class PerfilResponse(
    val enfoque: EnfoqueFinanciero,
    val vista: VistaPreferida,
    val explicacion: NivelExplicacion,
    val moduloGastos: Boolean,
    val moduloDeudas: Boolean,
    val moduloReserva: Boolean,
    val moduloInversiones: Boolean,
    val moduloAnalisis: Boolean,
    val creadoEn: Instant,
    val actualizadoEn: Instant,
)

/** `configurado = false` y `perfil = null` cuando la persona no tiene perfil: la app se comporta como hasta ahora. */
data class PerfilConsultaResponse(val configurado: Boolean, val perfil: PerfilResponse?)

internal fun PerfilFinanciero.aRespuesta() = PerfilResponse(
    datos.enfoque, datos.vista, datos.explicacion, datos.gastos, datos.deudas, datos.reserva, datos.inversiones, datos.analisis,
    creadoEn, actualizadoEn,
)

/** El propietario sale de `UsuarioActual`; ningún cuerpo lo acepta. */
@RestController
@RequestMapping("/api/v1/perfil")
class PerfilController(private val servicio: PerfilService, private val usuarioActual: UsuarioActual) {

    @GetMapping
    fun consultar(): PerfilConsultaResponse {
        val perfil = servicio.obtener(usuarioActual.id())
        return PerfilConsultaResponse(perfil != null, perfil?.aRespuesta())
    }

    @PutMapping
    fun reemplazar(@Valid @RequestBody solicitud: PerfilRequest): PerfilConsultaResponse =
        PerfilConsultaResponse(true, servicio.reemplazar(usuarioActual.id(), solicitud.aDatos()).aRespuesta())
}
