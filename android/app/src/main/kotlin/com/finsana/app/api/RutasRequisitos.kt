package com.finsana.app.api

import com.finsana.app.json.Importe
import com.finsana.finanzas.domain.ReferenciaGasto
import com.finsana.finanzas.domain.RequisitosAnalisis
import com.finsana.finanzas.domain.RequisitosAnalisisService
import com.finsana.finanzas.domain.SuficienciaPeriodo

/*
 * Qué falta para analizar un mes: el contrato de RequisitosAnalisisApi.kt del backend (mismos campos y nombres) sobre el MISMO
 * servicio del núcleo. SOLO LECTURA: consultar no guarda, no cierra, no reabre, no crea cabeceras ni genera análisis.
 */

private fun RequisitosAnalisis.aJson(): Map<String, Any?> {
    val fuente = fuenteReferencia
    return mapOf(
        "mes" to mes.toString(),
        "mesTerminado" to mesTerminado,
        "estado" to estado,
        "cerradoEn" to cerradoEn?.toString(),
        "fechaSaldoEsperada" to fechaSaldoEsperada.toString(),
        "movimientos" to mapOf(
            "cantidad" to cantidadMovimientos,
            "ingresosNetos" to Importe(flujo.ingresosNetos),
            "gastosConsumo" to Importe(flujo.gastosConsumo),
            "pagosDeudaReales" to Importe(flujo.pagosDeudaReales),
            "egresosTotales" to Importe(flujo.egresosTotales),
            "excedente" to Importe(flujo.excedente),
        ),
        "saldos" to saldo?.aJson(),
        "suficiencia" to when (val s = suficiencia) {
            is SuficienciaPeriodo.Suficiente -> mapOf("suficiente" to true, "motivos" to emptyList<Any>())
            is SuficienciaPeriodo.Insuficiente ->
                mapOf("suficiente" to false, "motivos" to s.motivos.map { mapOf("codigo" to it.name, "mensaje" to it.mensaje) })
        },
        "historial" to mapOf(
            "meses" to historial.meses.map { mapOf("mes" to it.mes.toString(), "estado" to it.estado) },
            "todosCerrados" to historial.todosCerrados,
            "promedioEsencial" to historial.promedioEsencial?.let { Importe(it) },
        ),
        "gastosBasicosDelMes" to mapOf(
            "total" to Importe(gastosBasicosDelMes.total),
            "porCategoria" to gastosBasicosDelMes.porCategoria.map {
                mapOf("categoria" to it.categoria, "revision" to it.revision, "total" to Importe(it.total), "cantidad" to it.cantidad)
            },
        ),
        "referencia" to when (val r = referencia) {
            is ReferenciaGasto.Disponible -> mapOf(
                "fuente" to fuente, "disponible" to true, "metodo" to r.metodo,
                "mesesUtilizados" to r.mesesUtilizados.map { it.toString() },
                "gastoEsencialMensual" to Importe(r.gastoEsencialMensual),
                "cuotasPrevistas" to Importe(r.cuotasPrevistas),
                "gastoReferenciaMensual" to Importe(r.gastoReferenciaMensual),
                "motivo" to null, "mensaje" to null,
            )
            is ReferenciaGasto.NoDisponible -> mapOf(
                "fuente" to fuente, "disponible" to false, "metodo" to null, "mesesUtilizados" to emptyList<String>(),
                "gastoEsencialMensual" to null, "cuotasPrevistas" to null, "gastoReferenciaMensual" to null,
                "motivo" to r.motivo.name, "mensaje" to r.motivo.mensaje,
            )
            null -> mapOf(
                "fuente" to fuente, "disponible" to false, "metodo" to null, "mesesUtilizados" to emptyList<String>(),
                "gastoEsencialMensual" to null, "cuotasPrevistas" to null, "gastoReferenciaMensual" to null,
                "motivo" to null, "mensaje" to null,
            )
        },
        "puedeAnalizar" to puedeAnalizar,
        "motivos" to motivos.map { mapOf("codigo" to it.codigo, "mensaje" to it.mensaje) },
        "listoParaCerrar" to listoParaCerrar,
    )
}

fun rutasRequisitos(servicio: RequisitosAnalisisService): List<Ruta> = listOf(
    Ruta("GET", "/periodos/{mes}/requisitos-analisis") { p ->
        Respuesta.ok(servicio.consultar(UsuarioLocal.ID, mesDe("mes", p.parametros.getValue("mes"))).aJson())
    },
)
