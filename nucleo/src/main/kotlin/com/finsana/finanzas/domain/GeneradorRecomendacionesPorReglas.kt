package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.CategoriaRecomendacion.CALIDAD_DE_DATOS
import com.finsana.finanzas.domain.CategoriaRecomendacion.FLUJO_DE_CAJA
import com.finsana.finanzas.domain.CategoriaRecomendacion.FONDO_EMERGENCIA
import com.finsana.finanzas.domain.CategoriaRecomendacion.MANTENER_PLAN
import com.finsana.finanzas.domain.CategoriaRecomendacion.MEJORAR_EXCEDENTE
import com.finsana.finanzas.domain.CategoriaRecomendacion.PATRIMONIO
import com.finsana.finanzas.domain.CategoriaRecomendacion.REDUCIR_DEUDA
import com.finsana.finanzas.domain.CategoriaRecomendacion.REVISAR_OBJETIVOS
import com.finsana.finanzas.domain.CodigoRecomendacion.CARGA_DEUDA_ELEVADA
import com.finsana.finanzas.domain.CodigoRecomendacion.COBERTURA_INSUFICIENTE
import com.finsana.finanzas.domain.CodigoRecomendacion.EXCEDENTE_BAJO
import com.finsana.finanzas.domain.CodigoRecomendacion.EXCEDENTE_NEGATIVO
import com.finsana.finanzas.domain.CodigoRecomendacion.PATRIMONIO_NEGATIVO
import com.finsana.finanzas.domain.CodigoRecomendacion.REFERENCIA_ESTIMADA
import com.finsana.finanzas.domain.TipoRecomendacion.ACCION
import com.finsana.finanzas.domain.TipoRecomendacion.ALERTA
import com.finsana.finanzas.domain.TipoRecomendacion.INFORMATIVA
import java.math.BigDecimal

/**
 * Recomendaciones por REGLAS DE NEGOCIO EXPLÍCITAS (umbrales de [ParametrosModelo]); distintas de las reglas
 * difusas del FCL. Son deterministas: los mismos datos producen siempre las mismas recomendaciones.
 *
 * Alcance deliberadamente limitado:
 * - Educativas y generales; no son asesoría personalizada ni recomiendan productos o activos concretos.
 * - Las alertas dependen de los **indicadores originales**, no del puntaje: un puntaje bueno no oculta, por
 *   ejemplo, un excedente negativo.
 * - El modelo no conoce vencimientos ni el estado de los pagos de las deudas, y por eso nunca hace afirmaciones
 *   sobre ellos.
 *
 * Orden de salida: alertas, acciones e informativas, y dentro de cada tipo el orden de este archivo.
 *
 * Sin estado ni transacciones; en el backend el bean se declara en `ServiciosAnalisisConfig`.
 */
class GeneradorRecomendacionesPorReglas : GeneradorRecomendaciones {

    override fun generar(entradas: EntradasRecomendacion): List<Recomendacion> {
        val ind = entradas.indicadores
        val flujo = entradas.flujo
        val pos = entradas.posicion
        val sinPrioridad = mutableListOf<Borrador>()

        if (flujo.excedente.signum() < 0) {
            sinPrioridad += Borrador(
                EXCEDENTE_NEGATIVO, ALERTA, FLUJO_DE_CAJA,
                "Tus egresos superaron tus ingresos en este periodo",
                "Los egresos (consumo y pagos de deuda) fueron mayores que los ingresos netos registrados, por lo que el " +
                    "excedente fue negativo (${flujo.excedente.plain()}). Esta alerta aplica aunque el puntaje global sea bueno. " +
                    "De forma general, puede ayudar revisar qué gastos son necesarios y cuáles podrían ajustarse, y comprobar " +
                    "que los ingresos y gastos del periodo estén completos. Es información educativa y general.",
                mapOf(
                    "ingresosNetos" to flujo.ingresosNetos.plain(), "egresosTotales" to flujo.egresosTotales.plain(),
                    "excedente" to flujo.excedente.plain(), "condicion" to "excedente < 0",
                ),
            )
        }
        if (ind.cargaDeuda >= ParametrosModelo.UMBRAL_CARGA_DEUDA_PCT) {
            sinPrioridad += Borrador(
                CARGA_DEUDA_ELEVADA, ACCION, REDUCIR_DEUDA,
                "Las cuotas previstas de tus deudas pesan mucho sobre tus ingresos",
                "Las cuotas mensuales previstas equivalen a ${ind.cargaDeuda.plain()} % de tus ingresos netos del periodo; el " +
                    "parámetro de referencia de este proyecto es ${ParametrosModelo.UMBRAL_CARGA_DEUDA_PCT.umbral()} %. Un " +
                    "porcentaje alto deja menos margen ante imprevistos. De forma general, puede ser útil conocer estrategias " +
                    "para ordenar las deudas (por ejemplo, priorizar las de mayor costo o las de menor saldo) y comparar " +
                    "condiciones con tu acreedor. Ese umbral es un parámetro académico calculado sobre ingreso neto: no es un " +
                    "límite oficial y no equivale a las razones de deuda sobre ingreso bruto. El modelo no evalúa vencimientos " +
                    "ni el estado de tus pagos.",
                mapOf(
                    "cuotasPrevistas" to entradas.posicion.cuotasPrevistas.plain(), "ingresosNetos" to flujo.ingresosNetos.plain(),
                    "cargaDeuda" to ind.cargaDeuda.plain(), "condicion" to "cargaDeuda >= ${ParametrosModelo.UMBRAL_CARGA_DEUDA_PCT.umbral()}",
                ),
            )
        }
        if (ind.coberturaEmergencia < ParametrosModelo.COBERTURA_MINIMA_MESES) {
            val sinReserva = pos.reservaEmergencia.signum() == 0
            sinPrioridad += Borrador(
                COBERTURA_INSUFICIENTE, ACCION, FONDO_EMERGENCIA,
                if (sinReserva) "No hay una reserva de emergencia identificada" else "Tu reserva de emergencia cubre pocos meses",
                (
                    if (sinReserva) {
                        "En los saldos declarados no hay una reserva de emergencia identificada (su valor es cero), así que la " +
                            "cobertura es de 0 meses del gasto de referencia (${entradas.referencia.gastoReferenciaMensual.plain()}). "
                    } else {
                        "La reserva identificada (${pos.reservaEmergencia.plain()}) cubre ${ind.coberturaEmergencia.plain()} meses " +
                            "del gasto de referencia (${entradas.referencia.gastoReferenciaMensual.plain()}). "
                    }
                    ) +
                    "Como referencia educativa se suele mencionar entre ${ParametrosModelo.COBERTURA_MINIMA_MESES.umbral()} y " +
                    "${ParametrosModelo.COBERTURA_SOLIDA_MESES.umbral()} meses; aquí se usa como parámetro académico, no como " +
                    "regla universal. De forma general, una reserva líquida ayuda a afrontar imprevistos sin recurrir a deuda. " +
                    "Solo cuentan los activos líquidos marcados como reserva.",
                mapOf(
                    "reservaEmergencia" to pos.reservaEmergencia.plain(), "gastoReferenciaMensual" to entradas.referencia.gastoReferenciaMensual.plain(),
                    "coberturaEmergencia" to ind.coberturaEmergencia.plain(), "condicion" to "cobertura < ${ParametrosModelo.COBERTURA_MINIMA_MESES.umbral()}",
                ),
            )
        }
        if (ind.tasaExcedente.signum() >= 0 && ind.tasaExcedente < ParametrosModelo.EXCEDENTE_BAJO_PCT) {
            sinPrioridad += Borrador(
                EXCEDENTE_BAJO, ACCION, MEJORAR_EXCEDENTE,
                "Tu margen de excedente es reducido",
                "El excedente fue ${ind.tasaExcedente.plain()} % de tus ingresos netos, por debajo de " +
                    "${ParametrosModelo.EXCEDENTE_BAJO_PCT.umbral()} % (parámetro académico del proyecto). Un margen pequeño limita " +
                    "la capacidad de absorber imprevistos o de avanzar en metas. De forma general, revisar gastos no esenciales " +
                    "y las fuentes de ingreso puede ayudar a ampliarlo.",
                mapOf(
                    "excedente" to flujo.excedente.plain(), "ingresosNetos" to flujo.ingresosNetos.plain(),
                    "tasaExcedente" to ind.tasaExcedente.plain(), "condicion" to "0 <= tasaExcedente < ${ParametrosModelo.EXCEDENTE_BAJO_PCT.umbral()}",
                ),
            )
        }
        if (pos.patrimonio.signum() < 0) {
            sinPrioridad += Borrador(
                PATRIMONIO_NEGATIVO, INFORMATIVA, PATRIMONIO,
                "Tus pasivos superan a tus activos declarados",
                "Con los saldos que declaraste, los pasivos (${pos.pasivosTotales.plain()}) superan a los activos " +
                    "(${pos.activosTotales.plain()}); el patrimonio resulta negativo (${pos.patrimonio.plain()}). Es una " +
                    "fotografía de los valores declarados: el modelo no valúa activos ni considera su liquidez o plazos.",
                mapOf(
                    "activosTotales" to pos.activosTotales.plain(), "pasivosTotales" to pos.pasivosTotales.plain(),
                    "patrimonio" to pos.patrimonio.plain(), "condicion" to "patrimonio < 0",
                ),
            )
        }
        if (entradas.referencia.metodo == MetodoGastoReferencia.ESTIMADO_USUARIO) {
            sinPrioridad += Borrador(
                REFERENCIA_ESTIMADA, INFORMATIVA, CALIDAD_DE_DATOS,
                "La cobertura usa tu estimado de gasto esencial",
                "No hay tres meses calendario anteriores cerrados, así que la cobertura de emergencia se calculó con el gasto " +
                    "esencial mensual que estimaste (${entradas.referencia.gastoEsencialMensual.plain()}). Al cerrar esos " +
                    "meses, el cálculo usará tu historial real.",
                mapOf(
                    "metodo" to entradas.referencia.metodo.name, "gastoEsencialMensual" to entradas.referencia.gastoEsencialMensual.plain(),
                    "condicion" to "metodoGastoReferencia = ESTIMADO_USUARIO",
                ),
            )
        }

        val hayAlertaOAccion = sinPrioridad.any { it.tipo == ALERTA || it.tipo == ACCION }
        val hayPatrimonioNegativo = sinPrioridad.any { it.codigo == PATRIMONIO_NEGATIVO }

        if (!hayAlertaOAccion && !hayPatrimonioNegativo &&
            ind.coberturaEmergencia >= ParametrosModelo.COBERTURA_SOLIDA_MESES &&
            ind.tasaExcedente >= ParametrosModelo.EXCEDENTE_AMPLIO_PCT
        ) {
            sinPrioridad += Borrador(
                CodigoRecomendacion.REVISAR_OBJETIVOS, INFORMATIVA, REVISAR_OBJETIVOS,
                "Puede ser un buen momento para revisar tus metas y prioridades",
                "En este periodo tu excedente (${ind.tasaExcedente.plain()} %) y tu cobertura de emergencia " +
                    "(${ind.coberturaEmergencia.plain()} meses) no muestran alertas. Puede ser útil revisar tus metas y " +
                    "prioridades (plazos, cambios esperados en ingresos o gastos, objetivos de largo plazo). Este análisis no " +
                    "evalúa tus inversiones, tu horizonte de tiempo ni otras restricciones personales, y no implica una " +
                    "capacidad de inversión garantizada ni recomienda productos.",
                mapOf(
                    "tasaExcedente" to ind.tasaExcedente.plain(), "coberturaEmergencia" to ind.coberturaEmergencia.plain(),
                    "condicion" to "sin alertas ni acciones y cobertura >= ${ParametrosModelo.COBERTURA_SOLIDA_MESES.umbral()} " +
                        "y tasaExcedente >= ${ParametrosModelo.EXCEDENTE_AMPLIO_PCT.umbral()}",
                ),
            )
        }

        val nivelPermiteMantener = entradas.nivelSalud >= NivelSalud.MEDIA && entradas.nivelRiesgo != NivelRiesgo.ALTO
        if (!hayAlertaOAccion && !hayPatrimonioNegativo && nivelPermiteMantener) {
            sinPrioridad += Borrador(
                CodigoRecomendacion.MANTENER_PLAN, INFORMATIVA, MANTENER_PLAN,
                "No se detectaron alertas dentro del alcance del modelo",
                "No se detectaron alertas dentro del alcance limitado del modelo: solo considera el excedente, la carga de " +
                    "las cuotas previstas, la reserva de emergencia y los saldos que declaraste. Esto no garantiza seguridad " +
                    "financiera. Seguir registrando tus movimientos y cerrando cada mes te permitirá comparar periodos.",
                mapOf(
                    "nivelSalud" to entradas.nivelSalud.name, "nivelRiesgo" to entradas.nivelRiesgo.name,
                    "condicion" to "sin alertas, acciones ni patrimonio negativo; salud >= MEDIA y riesgo distinto de ALTO",
                ),
            )
        }

        return sinPrioridad
            .sortedBy { it.tipo.ordinal } // estable: conserva el orden de las reglas dentro de cada tipo
            .mapIndexed { indice, b ->
                Recomendacion(b.codigo, indice + 1, b.tipo, b.categoria, b.titulo, b.explicacion, b.evidencia.toSortedMap())
            }
    }

    private class Borrador(
        val codigo: CodigoRecomendacion,
        val tipo: TipoRecomendacion,
        val categoria: CategoriaRecomendacion,
        val titulo: String,
        val explicacion: String,
        val evidencia: Map<String, String>,
    )

    /** Valores del periodo: siempre al menos 2 decimales ("-300.00"), igual que los importes de la API. */
    private fun BigDecimal.plain(): String = (if (scale() < 2) setScale(2) else this).toPlainString()

    /** Umbrales del modelo, sin decimales sobrantes ("36"). */
    private fun BigDecimal.umbral(): String = stripTrailingZeros().toPlainString()
}
