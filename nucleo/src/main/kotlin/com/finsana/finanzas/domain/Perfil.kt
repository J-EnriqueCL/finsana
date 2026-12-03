package com.finsana.finanzas.domain

import com.finsana.shared.domain.ReglaNegocioException
import java.time.Instant

/**
 * Perfil financiero: lo que cada persona quiere usar y ver. **No cambia ninguna fórmula, resultado, código técnico ni
 * recomendación generada**: solo puede cambiar el orden, la visibilidad y el énfasis de lo que se muestra. Que no exista perfil
 * (sin fila) significa el comportamiento actual de la app, sin ningún ajuste.
 */

/** Qué quiere hacer la persona primero. Decide qué se prioriza; no cambia ningún cálculo. */
enum class EnfoqueFinanciero { CONTROL_GASTOS, DEUDAS, RESERVA, AHORRO, COMPLETO }

/** Cuánto detalle prefiere ver. Cambiar de vista no cambia datos ni resultados. */
enum class VistaPreferida { SENCILLA, DETALLADA }

/** Cómo quiere que se le acompañe. Los avisos importantes se muestran siempre. */
enum class NivelExplicacion { UNA_ACCION, VARIAS_OPCIONES, SOLO_ALERTAS }

/**
 * Datos del perfil, con las reglas que se aplican igual en Android y en el backend:
 * - **Gastos y movimientos nunca se desactiva**: es la base de la app.
 * - **Análisis de mi situación necesita Deudas y Reserva activas**: el análisis usa el saldo de deudas, las cuotas previstas y
 *   la reserva; con esos módulos apagados habría que guardar ceros en silencio (un dato ausente no es cero).
 *
 * Metas no existe todavía y por eso no forma parte del perfil.
 */
data class DatosPerfil(
    val enfoque: EnfoqueFinanciero,
    val vista: VistaPreferida,
    val explicacion: NivelExplicacion,
    val gastos: Boolean,
    val deudas: Boolean,
    val reserva: Boolean,
    val inversiones: Boolean,
    val analisis: Boolean,
) {
    init {
        if (!gastos) {
            throw ReglaNegocioException("MODULO_GASTOS_OBLIGATORIO", "Gastos y movimientos no se puede desactivar: es la base de la app")
        }
        if (analisis && !(deudas && reserva)) {
            throw ReglaNegocioException(
                "ANALISIS_REQUIERE_DEUDAS_Y_RESERVA",
                "Análisis de mi situación necesita que Deudas y Reserva para emergencias estén activas",
            )
        }
    }
}

data class PerfilFinanciero(val usuarioId: Long, val datos: DatosPerfil, val creadoEn: Instant, val actualizadoEn: Instant)

interface PerfilRepositorio {
    /** `null` si la persona no tiene perfil (comportamiento actual de la app). */
    fun buscar(usuarioId: Long): PerfilFinanciero?

    /** Reemplazo completo: crea el perfil si no existe y lo sustituye entero si existe. */
    fun guardar(usuarioId: Long, datos: DatosPerfil, ahora: Instant): PerfilFinanciero
}
