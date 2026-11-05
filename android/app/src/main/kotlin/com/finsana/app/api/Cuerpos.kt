package com.finsana.app.api

import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Lee y valida el cuerpo JSON de una petición con las mismas reglas observables que el backend (Jackson + Bean Validation):
 *
 * 1. **Errores de forma** (se lanzan en cuanto aparecen, como Jackson): cuerpo ausente, propiedad desconocida, tipo o formato de un
 *    valor que no corresponde (una enumeración inexistente, un decimal ilegible...) => 400 `CUERPO_INVALIDO`.
 * 2. **Restricciones** (se ACUMULAN y se lanzan juntas en [cerrar], como Bean Validation): obligatorio, tamaño, no negativo, dígitos
 *    => 400 `VALIDACION_FALLIDA` con un detalle por campo. Los mensajes son los del backend.
 *
 * Las reglas de negocio (por ejemplo, importe máximo) las aplican los constructores del dominio DESPUÉS, igual que en el backend
 * (422 con el código de la regla).
 */
class LectorCuerpo(private val cuerpo: Map<String, Any?>?, permitidos: Set<String>) {

    private val errores = ArrayList<DetalleError>()

    init {
        if (cuerpo == null) throw CuerpoInvalido("El cuerpo de la solicitud no es un JSON válido")
        val extra = cuerpo.keys.firstOrNull { it !in permitidos }
        if (extra != null) throw CuerpoInvalido("La solicitud incluye una propiedad no permitida", listOf(DetalleError(extra, "propiedad no permitida")))
    }

    private fun valor(campo: String): Any? = cuerpo!![campo]

    private fun formatoInvalido(campo: String): Nothing =
        throw CuerpoInvalido("El cuerpo de la solicitud no es válido", listOf(DetalleError(campo, "valor con formato no válido")))

    private fun error(campo: String, mensaje: String) {
        errores += DetalleError(campo, mensaje)
    }

    /** Cadena. `noVacio` = `@NotBlank` (también cubre la ausencia); `max` = `@Size(max)`. */
    fun texto(campo: String, obligatorio: Boolean = true, noVacio: Boolean = obligatorio, max: Int? = null): String? {
        val v = valor(campo)
        if (v != null && v !is String) formatoInvalido(campo)
        val t = v as String?
        if (t == null || (noVacio && t.isBlank())) {
            if (obligatorio || noVacio) error(campo, "es obligatorio")
            return t
        }
        if (max != null && t.length > max) error(campo, "no puede exceder $max caracteres")
        return t
    }

    /** Enumeración por nombre. Un valor que no es de la enumeración es un error de forma (400 `CUERPO_INVALIDO`). */
    fun <E : Enum<E>> enumeracion(campo: String, valores: List<E>, obligatorio: Boolean = true): E? {
        val v = valor(campo)
        if (v == null) {
            if (obligatorio) error(campo, "es obligatorio")
            return null
        }
        if (v !is String) formatoInvalido(campo)
        return valores.firstOrNull { it.name == v } ?: formatoInvalido(campo)
    }

    /**
     * Decimal. Acepta cadena ("150.50") o número JSON, como Jackson. `@DecimalMin("0")` => "no puede ser negativo";
     * `@Digits(integer, fraction)` => "admite hasta N enteros y M decimales" (cuenta los dígitos significativos: "12.50" y
     * "12.500" tienen 1 decimal).
     */
    fun decimal(campo: String, obligatorio: Boolean = true, enteros: Int, decimales: Int = 2, mayorQueCero: Boolean = false): BigDecimal? {
        val v = valor(campo)
        if (v == null) {
            if (obligatorio) error(campo, "es obligatorio")
            return null
        }
        val d: BigDecimal = when (v) {
            is BigDecimal -> v
            is String -> try {
                BigDecimal(v.trim())
            } catch (e: NumberFormatException) {
                formatoInvalido(campo)
            }
            else -> formatoInvalido(campo)
        }
        if (v is String && v.trim().length > 64) formatoInvalido(campo)
        // `@DecimalMin("0.01")` (movimientos) => "debe ser mayor que cero"; `@DecimalMin("0")` => "no puede ser negativo".
        if (mayorQueCero) {
            if (d.signum() <= 0 || d < BigDecimal("0.01")) error(campo, "debe ser mayor que cero")
        } else if (d.signum() < 0) {
            error(campo, "no puede ser negativo")
        }
        val s = d.stripTrailingZeros()
        val parteEntera = s.precision() - s.scale()
        val parteDecimal = if (s.scale() < 0) 0 else s.scale()
        if (parteEntera > enteros || parteDecimal > decimales) error(campo, "admite hasta $enteros enteros y $decimales decimales")
        return d
    }

    /** Booleano. Si falta: [porDefecto] (si lo hay) o error "es obligatorio" cuando [obligatorio]. */
    fun booleano(campo: String, obligatorio: Boolean = true, porDefecto: Boolean? = null): Boolean? {
        val v = valor(campo)
        if (v == null) {
            if (porDefecto != null) return porDefecto
            if (obligatorio) error(campo, "es obligatorio")
            return null
        }
        if (v !is Boolean) formatoInvalido(campo)
        return v
    }

    /** Fecha ISO `yyyy-MM-dd` (como Jackson con `LocalDate`). Un texto que no es una fecha real es error de forma (400 `CUERPO_INVALIDO`). */
    fun fecha(campo: String, obligatorio: Boolean = true): LocalDate? {
        val v = valor(campo)
        if (v == null) {
            if (obligatorio) error(campo, "es obligatoria")
            return null
        }
        if (v !is String) formatoInvalido(campo)
        return try {
            LocalDate.parse(v)
        } catch (e: DateTimeParseException) {
            formatoInvalido(campo)
        }
    }

    /** Entero largo (identificadores). Acepta número JSON entero o cadena numérica, como Jackson. Otra cosa es error de forma. */
    fun entero(campo: String, obligatorio: Boolean = false): Long? {
        val v = valor(campo)
        if (v == null) {
            if (obligatorio) error(campo, "es obligatorio")
            return null
        }
        val texto = when (v) {
            is BigDecimal -> if (v.stripTrailingZeros().scale() <= 0) v.toBigInteger().toString() else formatoInvalido(campo)
            is String -> v.trim()
            else -> formatoInvalido(campo)
        }
        return texto.toLongOrNull() ?: formatoInvalido(campo)
    }

    /** Lanza `VALIDACION_FALLIDA` con todos los errores de restricciones acumulados, si los hay. */
    fun cerrar() {
        if (errores.isNotEmpty()) throw ValidacionFallida(errores.toList())
    }
}
