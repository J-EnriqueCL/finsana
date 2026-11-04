package com.finsana.finanzas.domain

import com.finsana.shared.domain.ReglaNegocioException
import java.math.BigDecimal
import java.time.Instant

enum class TipoActivo { LIQUIDO, INVERSION, INMUEBLE, VEHICULO, OTRO }

enum class TipoDeuda { TARJETA_CREDITO, PRESTAMO_PERSONAL, HIPOTECARIA, VEHICULAR, EDUCATIVA, OTRA }

data class Activo(
    val id: Long,
    val usuarioId: Long,
    val tipo: TipoActivo,
    val valor: BigDecimal,
    val esReservaEmergencia: Boolean,
    val nombre: String = "",
)

data class Deuda(
    val id: Long,
    val usuarioId: Long,
    val saldoActual: BigDecimal,
    val pagoMensual: BigDecimal,
    val activa: Boolean,
    val nombre: String = "",
    val tipo: TipoDeuda = TipoDeuda.OTRA,
    val tasaInteresAnual: BigDecimal? = null,
)

/** Otros pasivos registrados (distintos de las deudas con cuota). */
data class Pasivo(val id: Long, val usuarioId: Long, val nombre: String, val monto: BigDecimal)

/** Datos de alta de una deuda. El propietario nunca forma parte de los datos: lo da `UsuarioActual`. */
data class DatosDeuda(
    val nombre: String,
    val tipo: TipoDeuda,
    val saldoActual: BigDecimal,
    val pagoMensual: BigDecimal,
    val tasaInteresAnual: BigDecimal? = null,
    val activa: Boolean = true,
) {
    init {
        Validaciones.nombre(nombre)
        Validaciones.importe("saldoActual", saldoActual)
        Validaciones.importe("pagoMensual", pagoMensual)
        Validaciones.tasa(tasaInteresAnual)
    }
}

/** Edición de una deuda. El saldo NO se edita aquí: tiene su operación explícita. */
data class EdicionDeuda(
    val nombre: String,
    val tipo: TipoDeuda,
    val pagoMensual: BigDecimal,
    val tasaInteresAnual: BigDecimal? = null,
    val activa: Boolean = true,
) {
    init {
        Validaciones.nombre(nombre)
        Validaciones.importe("pagoMensual", pagoMensual)
        Validaciones.tasa(tasaInteresAnual)
    }
}

data class DatosActivo(val nombre: String, val tipo: TipoActivo, val valor: BigDecimal) {
    init {
        Validaciones.nombre(nombre)
        Validaciones.importe("valor", valor)
    }
}

/** Edición de un activo. El tipo es inmutable: para cambiarlo se crea otro activo. */
data class EdicionActivo(val nombre: String, val valor: BigDecimal) {
    init {
        Validaciones.nombre(nombre)
        Validaciones.importe("valor", valor)
    }
}

data class DatosPasivo(val nombre: String, val monto: BigDecimal) {
    init {
        Validaciones.nombre(nombre)
        Validaciones.importe("monto", monto)
    }
}

/** Reglas comunes de validación de datos capturados por el usuario. */
internal object Validaciones {
    private val IMPORTE_MAXIMO = BigDecimal("999999999999.99")
    private val TASA_MAXIMA = BigDecimal("9999.99")
    const val LONGITUD_NOMBRE = 120

    fun nombre(valor: String) {
        if (valor.isBlank() || valor.length > LONGITUD_NOMBRE) {
            throw ReglaNegocioException("NOMBRE_INVALIDO", "El nombre no puede estar vacío ni exceder $LONGITUD_NOMBRE caracteres")
        }
    }

    fun importe(campo: String, valor: BigDecimal) {
        if (valor.signum() < 0 || valor.stripTrailingZeros().scale() > 2 || valor > IMPORTE_MAXIMO) {
            throw ReglaNegocioException("IMPORTE_INVALIDO", "$campo debe ser >= 0, con como máximo 2 decimales y no exceder $IMPORTE_MAXIMO")
        }
    }

    fun tasa(valor: BigDecimal?) {
        if (valor != null && (valor.signum() < 0 || valor.stripTrailingZeros().scale() > 2 || valor > TASA_MAXIMA)) {
            throw ReglaNegocioException("TASA_INVALIDA", "La tasa debe ser >= 0, con como máximo 2 decimales y no exceder $TASA_MAXIMA")
        }
    }
}

/**
 * Saldos patrimoniales y cuotas de un instante. Garantiza que el mismo dinero no se cuente dos veces:
 * la reserva de emergencia está **dentro** de los activos líquidos, y líquidos e inversiones son partes
 * distintas del total de activos.
 *
 * @property cuotasPrevistas cuota mensual prevista de las deudas activas. No son pagos reales.
 */
data class PosicionPatrimonial(
    val activosTotales: BigDecimal,
    val activosLiquidos: BigDecimal,
    val inversiones: BigDecimal,
    val reservaEmergencia: BigDecimal,
    val saldoDeudas: BigDecimal,
    val pasivosRegistrados: BigDecimal,
    val cuotasPrevistas: BigDecimal,
) {
    init {
        mapOf(
            "activosTotales" to activosTotales,
            "activosLiquidos" to activosLiquidos,
            "inversiones" to inversiones,
            "reservaEmergencia" to reservaEmergencia,
            "saldoDeudas" to saldoDeudas,
            "pasivosRegistrados" to pasivosRegistrados,
            "cuotasPrevistas" to cuotasPrevistas,
        ).forEach { (nombre, valor) ->
            if (valor.signum() < 0) throw ReglaNegocioException("SALDOS_INVALIDOS", "$nombre no puede ser negativo")
        }
        if (reservaEmergencia > activosLiquidos) {
            throw ReglaNegocioException(
                "SALDOS_INVALIDOS",
                "La reserva de emergencia es parte de los activos líquidos y no puede superarlos",
            )
        }
        if (activosLiquidos + inversiones > activosTotales) {
            throw ReglaNegocioException(
                "SALDOS_INVALIDOS",
                "Activos líquidos e inversiones no pueden sumar más que los activos totales",
            )
        }
    }

    /** Saldo de deudas activas + pasivos registrados. */
    val pasivosTotales: BigDecimal get() = saldoDeudas + pasivosRegistrados

    /** Activos totales − pasivos totales. Puede ser negativo. */
    val patrimonio: BigDecimal get() = activosTotales - pasivosTotales
}

/**
 * Posición calculada con las tablas vivas (valores **actuales**, sin historial). Solo sirve como ayuda
 * para que el usuario declare saldos; nunca se guarda automáticamente como si fuera histórica.
 *
 * @property actualizadoMasAntiguo fecha de la última edición del dato más viejo incluido (obsolescencia).
 */
data class PosicionActual(val posicion: PosicionPatrimonial, val actualizadoMasAntiguo: Instant?)
