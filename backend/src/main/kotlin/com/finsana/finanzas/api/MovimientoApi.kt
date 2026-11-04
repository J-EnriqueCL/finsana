package com.finsana.finanzas.api

import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.Movimiento
import com.finsana.finanzas.domain.MovimientoService
import com.finsana.finanzas.domain.ResumenFiltrado
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.shared.api.Importe
import com.finsana.shared.domain.UsuarioActual
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Digits
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Cuerpo de alta y de reemplazo de un movimiento. No existe campo de propietario: el usuario sale de
 * `UsuarioActual`, y una propiedad desconocida (p. ej. `usuarioId`) se rechaza con 400.
 *
 * Bean Validation cubre formato y obligatorios (400); las combinaciones de negocio (tipo, categoría y
 * deuda) las valida el dominio (422).
 */
data class MovimientoRequest(
    @field:NotNull(message = "es obligatorio")
    val tipo: TipoMovimiento?,
    @field:NotNull(message = "es obligatorio")
    @field:DecimalMin(value = "0.01", message = "debe ser mayor que cero")
    @field:Digits(integer = 12, fraction = 2, message = "admite hasta 12 enteros y 2 decimales")
    val monto: BigDecimal?,
    @field:NotNull(message = "es obligatoria")
    val fecha: LocalDate?,
    val categoria: CategoriaMovimiento? = null,
    val deudaId: Long? = null,
    @field:Size(max = 200, message = "no puede exceder 200 caracteres")
    val concepto: String? = null,
) {
    fun aDatos() = DatosMovimiento(tipo!!, monto!!, fecha!!, categoria, deudaId, concepto)
}

data class MovimientoResponse(
    val id: Long,
    val tipo: TipoMovimiento,
    @get:Importe val monto: BigDecimal,
    val fecha: LocalDate,
    val categoria: CategoriaMovimiento?,
    val deudaId: Long?,
    val concepto: String?,
    val creadoEn: Instant,
    val actualizadoEn: Instant,
)

/** Totales de TODO el conjunto filtrado (no de la página). No incluye excedente: ese es del periodo. */
data class ResumenFiltradoResponse(
    @get:Importe val ingresosNetos: BigDecimal,
    @get:Importe val gastosConsumo: BigDecimal,
    @get:Importe val pagosDeudaReales: BigDecimal,
    val cantidad: Long,
)

data class PaginaMovimientosResponse(
    val elementos: List<MovimientoResponse>,
    val pagina: Int,
    val tamano: Int,
    val total: Long,
    val totalPaginas: Int,
    val resumenFiltrado: ResumenFiltradoResponse,
)

internal fun Movimiento.aRespuesta() = MovimientoResponse(
    id = id,
    tipo = datos.tipo,
    monto = datos.monto,
    fecha = datos.fecha,
    categoria = datos.categoria,
    deudaId = datos.deudaId,
    concepto = datos.concepto,
    creadoEn = creadoEn,
    actualizadoEn = actualizadoEn,
)

internal fun ResumenFiltrado.aRespuesta() = ResumenFiltradoResponse(ingresosNetos, gastosConsumo, pagosDeudaReales, cantidad)

@RestController
@RequestMapping("/api/v1/movimientos")
class MovimientoController(
    private val servicio: MovimientoService,
    private val usuarioActual: UsuarioActual,
) {

    @PostMapping
    fun crear(@Valid @RequestBody solicitud: MovimientoRequest): ResponseEntity<MovimientoResponse> {
        val creado = servicio.crear(usuarioActual.id(), solicitud.aDatos())
        val ubicacion = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(creado.id).toUri()
        return ResponseEntity.created(ubicacion).body(creado.aRespuesta())
    }

    /** Orden fijo y estable: fecha descendente, luego id descendente. */
    @GetMapping
    fun listar(
        @RequestParam("mes", required = false) @DateTimeFormat(pattern = "yyyy-MM") mes: YearMonth?,
        @RequestParam("tipo", required = false) tipo: TipoMovimiento?,
        @RequestParam("categoria", required = false) categoria: CategoriaMovimiento?,
        @RequestParam("pagina", defaultValue = "0") @Min(value = 0, message = "debe ser 0 o mayor") pagina: Int,
        @RequestParam("tamano", defaultValue = "20")
        @Min(value = 1, message = "debe ser al menos 1")
        @Max(value = 100, message = "no puede exceder 100")
        tamano: Int,
    ): PaginaMovimientosResponse {
        val consulta = servicio.consultar(usuarioActual.id(), FiltroMovimientos(mes, tipo, categoria), pagina, tamano)
        val total = consulta.pagina.total
        return PaginaMovimientosResponse(
            elementos = consulta.pagina.elementos.map { it.aRespuesta() },
            pagina = pagina,
            tamano = tamano,
            total = total,
            totalPaginas = ((total + tamano - 1) / tamano).toInt(),
            resumenFiltrado = consulta.resumen.aRespuesta(),
        )
    }

    @GetMapping("/{id}")
    fun obtener(@PathVariable("id") id: Long): MovimientoResponse = servicio.obtener(usuarioActual.id(), id).aRespuesta()

    /** Reemplazo completo. Cambia los datos del movimiento, nunca su propietario. */
    @PutMapping("/{id}")
    fun reemplazar(@PathVariable("id") id: Long, @Valid @RequestBody solicitud: MovimientoRequest): MovimientoResponse =
        servicio.actualizar(usuarioActual.id(), id, solicitud.aDatos()).aRespuesta()

    @DeleteMapping("/{id}")
    fun eliminar(@PathVariable("id") id: Long): ResponseEntity<Void> {
        servicio.eliminar(usuarioActual.id(), id)
        return ResponseEntity.noContent().build()
    }
}
