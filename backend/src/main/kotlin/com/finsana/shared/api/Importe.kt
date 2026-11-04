package com.finsana.shared.api

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside
import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.databind.SerializerProvider
import com.fasterxml.jackson.databind.annotation.JsonSerialize
import com.fasterxml.jackson.databind.ser.std.StdSerializer
import java.math.BigDecimal

/**
 * Escribe un decimal como cadena en notación plana ("1234.50"), sin notación científica ni pérdida y con al
 * menos 2 decimales ("0.00", no "0"), para que el cliente reciba siempre el mismo formato.
 */
class ImporteSerializer : StdSerializer<BigDecimal>(BigDecimal::class.java) {
    override fun serialize(valor: BigDecimal, generador: JsonGenerator, proveedor: SerializerProvider) {
        val normalizado = if (valor.scale() < 2) valor.setScale(2) else valor
        generador.writeString(normalizado.toPlainString())
    }
}

/**
 * Marca un campo de una respuesta como importe o ratio de dominio, que viaja como CADENA decimal
 * ("1234.50"). Se aplica de forma explícita, campo por campo, a los importes y ratios del contrato del
 * dashboard; los demás números (identificadores, contadores, paginación) siguen siendo números JSON.
 * Uso en Kotlin: `@get:Importe val monto: BigDecimal`.
 */
@Target(AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.RUNTIME)
@JacksonAnnotationsInside
@JsonSerialize(using = ImporteSerializer::class)
annotation class Importe
