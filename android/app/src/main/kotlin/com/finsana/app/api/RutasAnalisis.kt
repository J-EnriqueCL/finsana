package com.finsana.app.api

import com.finsana.app.json.Importe
import com.finsana.difuso.domain.RangosDifusos
import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.NuevoAnalisis
import com.finsana.finanzas.domain.Recomendacion
import com.finsana.finanzas.domain.TipoRecomendacion
import java.math.BigDecimal
import java.math.RoundingMode

/*
 * Análisis, indicadores y recomendaciones: el contrato de AnalisisApi.kt del backend sobre `AnalisisService` del núcleo. `POST` no
 * recibe cuerpo (el periodo sale de la ruta). No existe ninguna operación para modificar o borrar un análisis: un nuevo cálculo crea
 * otro con su propio id. Las limitaciones y los significados son los mismos textos que el backend (la pantalla los muestra).
 */

private const val MAX_TAMANO = 100

private val LIMITACIONES = listOf(
    "Es un puntaje educativo calculado con reglas difusas y supuestos de modelado no calibrados con datos reales; no es " +
        "una predicción financiera ni asesoría personalizada.",
    "El riesgo financiero NO es una probabilidad de incumplimiento ni de impago, y el nivel no es una calificación crediticia.",
    "El grado de activación de una regla es la intensidad con la que se activó, no una probabilidad ni un porcentaje de certeza. " +
        "Reglas con distinta evidencia pueden producir el mismo puntaje.",
    "Los puntajes se muestran en una escala de 0 a 100, pero por construcción del modelo no alcanzan los extremos; " +
        "cuando domina una sola regla, el puntaje coincide con el centro de su conjunto de salida.",
    "Los niveles se asignan con cortes fijos del proyecto (decisiones iniciales, no una escala validada) sobre el puntaje mostrado.",
    "Un puntaje bueno no elimina las alertas específicas: las alertas se evalúan sobre los indicadores originales.",
    "Solo considera movimientos del periodo, los saldos y cuotas previstas que declaraste y tu reserva de emergencia marcada. " +
        "No conoce vencimientos ni el estado de tus pagos, ni evalúa tus inversiones.",
)

private val SIGNIFICADO = mapOf(
    "tasa_ahorro" to "Tasa de excedente: excedente / ingresos netos x 100 (flujo de caja del periodo, no ahorro contable ni saldo bancario).",
    "deuda_ingreso" to "Carga comprometida de deuda: cuotas previstas / ingresos netos x 100 (no los pagos reales del mes).",
    "meses_emergencia" to "Cobertura de emergencia: reserva de emergencia / gasto de referencia mensual, en meses.",
)

private fun dos(v: BigDecimal): BigDecimal = v.setScale(2, RoundingMode.HALF_UP)

private fun entrada(variable: String, original: BigDecimal, evaluado: Double): Map<String, Any?> {
    val ev = dos(BigDecimal.valueOf(evaluado))
    return mapOf(
        "variableFcl" to variable,
        "valorOriginal" to Importe(original),
        "valorEvaluado" to Importe(ev),
        "recortado" to (original.compareTo(ev) != 0),
    )
}

private fun explicacion(variable: String, original: BigDecimal, evaluado: Double, universo: ClosedFloatingPointRange<Double>): Map<String, Any?> {
    val ev = dos(BigDecimal.valueOf(evaluado))
    val recortado = original.compareTo(ev) != 0
    return mapOf(
        "variableFcl" to variable,
        "significado" to SIGNIFICADO.getValue(variable),
        "valorOriginal" to Importe(original),
        "valorEvaluado" to Importe(ev),
        "universoMinimo" to Importe(BigDecimal.valueOf(universo.start).setScale(2)),
        "universoMaximo" to Importe(BigDecimal.valueOf(universo.endInclusive).setScale(2)),
        "recortado" to recortado,
        "nota" to if (recortado) {
            "El valor original queda fuera del universo [${universo.start.toInt()}, ${universo.endInclusive.toInt()}] del modelo; " +
                "el motor lo evaluó como el valor límite. El original se conserva."
        } else {
            "El valor está dentro del universo del modelo y se evaluó sin recorte."
        },
    )
}

private fun Recomendacion.aJson() = mapOf(
    "codigo" to codigo, "prioridad" to prioridad, "tipo" to tipo, "categoria" to categoria,
    "titulo" to titulo, "explicacion" to explicacion, "evidencia" to evidencia,
)

private fun NuevoAnalisis.resultado() = mapOf(
    "salud" to mapOf("puntaje" to Importe(salud.puntaje), "puntajeOriginal" to Importe(salud.puntajeOriginal), "nivel" to salud.nivel),
    "riesgo" to mapOf("puntaje" to Importe(riesgo.puntaje), "puntajeOriginal" to Importe(riesgo.puntajeOriginal), "nivel" to riesgo.nivel),
)

private fun NuevoAnalisis.hayAlertas() = recomendaciones.any { it.tipo == TipoRecomendacion.ALERTA }

private fun AnalisisFinanciero.aJson(): Map<String, Any?> {
    val c = contenido
    val ind = c.indicadores
    val ev = c.entradasEvaluadas
    return mapOf(
        "id" to id,
        "periodo" to c.periodo.toString(),
        "creadoEn" to c.creadoEn.toString(),
        "versionModelo" to c.versionModelo,
        "huellaModelo" to c.huellaModelo,
        "resultado" to c.resultado(),
        "hayAlertas" to c.hayAlertas(),
        "datos" to mapOf(
            "periodoCerradoEn" to c.periodoCerradoEn.toString(),
            "saldos" to mapOf("fechaSaldo" to c.saldos.fechaSaldo.toString(), "capturadoEn" to c.saldos.capturadoEn.toString(), "procedencia" to c.saldos.procedencia),
            "flujo" to mapOf(
                "ingresosNetos" to Importe(c.flujo.ingresosNetos),
                "gastosConsumo" to Importe(c.flujo.gastosConsumo),
                "pagosDeudaReales" to Importe(c.flujo.pagosDeudaReales),
                "egresosTotales" to Importe(c.flujo.egresosTotales),
                "excedente" to Importe(c.flujo.excedente),
            ),
            "patrimonio" to c.posicion.aJson(),
            "referenciaGasto" to mapOf(
                "metodo" to c.referencia.metodo,
                "mesesUtilizados" to c.referencia.mesesUtilizados.map { it.toString() },
                "gastoEsencialMensual" to Importe(c.referencia.gastoEsencialMensual),
                "cuotasPrevistas" to Importe(c.referencia.cuotasPrevistas),
                "gastoReferenciaMensual" to Importe(c.referencia.gastoReferenciaMensual),
            ),
        ),
        "indicadores" to mapOf(
            "tasaExcedente" to entrada("tasa_ahorro", ind.tasaExcedente, ev.tasaExcedente),
            "cargaDeuda" to entrada("deuda_ingreso", ind.cargaDeuda, ev.cargaDeuda),
            "coberturaEmergencia" to entrada("meses_emergencia", ind.coberturaEmergencia, ev.coberturaEmergencia),
            "deudaActivos" to mapOf(
                "valor" to ind.deudaActivos?.let { Importe(it) },
                "motivo" to ind.deudaActivosMotivo?.name,
                "mensaje" to ind.deudaActivosMotivo?.mensaje,
            ),
        ),
        "explicacion" to mapOf(
            "porIndicadores" to listOf(
                explicacion("tasa_ahorro", ind.tasaExcedente, ev.tasaExcedente, RangosDifusos.TASA_EXCEDENTE),
                explicacion("deuda_ingreso", ind.cargaDeuda, ev.cargaDeuda, RangosDifusos.CARGA_DEUDA),
                explicacion("meses_emergencia", ind.coberturaEmergencia, ev.coberturaEmergencia, RangosDifusos.COBERTURA_EMERGENCIA),
            ),
            // null si no se pudo recuperar; nunca se sustituye por una explicación inventada.
            "trazaInferencia" to c.traza?.let { reglas ->
                mapOf(
                    "origen" to "MotorDifusoKotlin",
                    "descripcion" to "Reglas del archivo finsana.fcl con grado de soporte mayor que cero en esta evaluación " +
                        "(bloque 'salud' o 'riesgo' y número de regla). El grado es intensidad de activación, no probabilidad.",
                    "reglas" to reglas.map {
                        mapOf("bloque" to it.bloque, "numero" to it.numero, "grado" to Importe(BigDecimal.valueOf(it.grado).setScale(6, RoundingMode.HALF_UP)))
                    },
                )
            },
            "limitaciones" to LIMITACIONES,
        ),
        "recomendaciones" to c.recomendaciones.map { it.aJson() },
    )
}

private fun AnalisisFinanciero.aResumen() = mapOf(
    "id" to id,
    "periodo" to contenido.periodo.toString(),
    "creadoEn" to contenido.creadoEn.toString(),
    "versionModelo" to contenido.versionModelo,
    "resultado" to contenido.resultado(),
    "hayAlertas" to contenido.hayAlertas(),
)

fun rutasAnalisis(servicio: AnalisisService, puerta: PuertaDeAnalisis = PuertaDeAnalisis.SIEMPRE_ABIERTA): List<Ruta> {
    val u = UsuarioLocal.ID
    return listOf(
        Ruta("POST", "/periodos/{mes}/analisis") { p ->
            // Única ruta con puerta de derecho (por omisión siempre abierta). Se evalúa antes de calcular ni leer nada.
            puerta.verificar()?.let { return@Ruta it }
            Respuesta.creado(servicio.calcular(u, mesDe("mes", p.parametros.getValue("mes"))).aJson())
        },
        // Orden fijo y estable: creadoEn descendente y luego id descendente.
        Ruta("GET", "/periodos/{mes}/analisis") { p ->
            val mes = mesDe("mes", p.parametros.getValue("mes"))
            val q = p.solicitud.consulta
            val pagina = enteroDeConsulta("pagina", q["pagina"], 0, 0, Int.MAX_VALUE, "debe ser 0 o mayor")
            val tamano = enteroDeConsulta("tamano", q["tamano"], 20, 1, MAX_TAMANO, "debe estar entre 1 y $MAX_TAMANO")
            val r = servicio.listar(u, mes, pagina, tamano)
            Respuesta.ok(
                mapOf(
                    "elementos" to r.elementos.map { it.aResumen() },
                    "pagina" to pagina,
                    "tamano" to tamano,
                    "total" to r.total,
                    "totalPaginas" to ((r.total + tamano - 1) / tamano),
                ),
            )
        },
        Ruta("GET", "/analisis/{id}") { p -> Respuesta.ok(servicio.obtener(u, p.parametroLong("id")).aJson()) },
    )
}
