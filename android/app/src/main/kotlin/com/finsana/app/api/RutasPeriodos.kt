package com.finsana.app.api

import com.finsana.app.json.Importe
import com.finsana.finanzas.domain.Calculo
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.ConsultaPeriodo
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.Movimiento
import com.finsana.finanzas.domain.MovimientoService
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.ResumenPeriodo
import com.finsana.finanzas.domain.ResumenPeriodoService
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.SuficienciaPeriodo
import com.finsana.finanzas.domain.TipoMovimiento
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth

/*
 * Movimientos y periodos: el contrato de MovimientoApi.kt y PeriodoApi.kt del backend sobre los servicios del núcleo. Sin propietario
 * en los cuerpos (siempre el usuario local); propiedad desconocida = 400. Fechas e instantes viajan como texto ISO; importes como
 * cadenas decimales con al menos 2 decimales.
 */

private const val MAX_CONCEPTO = 200
private const val MAX_TAMANO = 100
private val FORMATO_MES = Regex("^\\d{4}-\\d{2}$")

// ----------------------------------------------------------------------------------------------------- JSON de respuesta

private fun Movimiento.aJson() = mapOf(
    "id" to id,
    "tipo" to datos.tipo,
    "monto" to Importe(datos.monto),
    "fecha" to datos.fecha.toString(),
    "categoria" to datos.categoria,
    "deudaId" to datos.deudaId,
    "concepto" to datos.concepto,
    "creadoEn" to creadoEn.toString(),
    "actualizadoEn" to actualizadoEn.toString(),
)

internal fun PosicionPatrimonial.aJson() = mapOf(
    "activosTotales" to Importe(activosTotales),
    "activosLiquidos" to Importe(activosLiquidos),
    "inversiones" to Importe(inversiones),
    "reservaEmergencia" to Importe(reservaEmergencia),
    "saldoDeudas" to Importe(saldoDeudas),
    "pasivosRegistrados" to Importe(pasivosRegistrados),
    "pasivosTotales" to Importe(pasivosTotales),
    "patrimonio" to Importe(patrimonio),
    "cuotasPrevistas" to Importe(cuotasPrevistas),
)

internal fun SaldoPeriodo.aJson() = mapOf(
    "fechaSaldo" to fechaSaldo.toString(),
    "capturadoEn" to capturadoEn.toString(),
    "procedencia" to procedencia,
    "requiereReconfirmacion" to requiereReconfirmacion,
    "gastoEsencialEstimado" to gastoEsencialEstimado?.let { Importe(it) },
    "posicion" to posicion.aJson(),
)

private fun ConsultaPeriodo.aJson() = mapOf(
    "mes" to mes.toString(),
    "estado" to estado,
    "cerradoEn" to cerradoEn?.toString(),
    "saldos" to saldo?.aJson(),
    "suficiencia" to when (val s = suficiencia) {
        is SuficienciaPeriodo.Suficiente -> mapOf("suficiente" to true, "motivos" to emptyList<Any>())
        is SuficienciaPeriodo.Insuficiente ->
            mapOf("suficiente" to false, "motivos" to s.motivos.map { mapOf("codigo" to it.name, "mensaje" to it.mensaje) })
    },
)

private fun Calculo.aJson() = when (this) {
    is Calculo.Valor -> mapOf("valor" to Importe(valor), "motivo" to null, "mensaje" to null)
    is Calculo.NoCalculable -> mapOf("valor" to null, "motivo" to motivo.name, "mensaje" to motivo.mensaje)
}

private fun ResumenPeriodo.aJson(tasaExcedente: Calculo) = mapOf(
    "mes" to mes.toString(),
    "estado" to estado,
    "parcial" to parcial,
    "ingresosNetos" to Importe(flujo.ingresosNetos),
    "gastosConsumo" to Importe(flujo.gastosConsumo),
    "pagosDeudaReales" to Importe(flujo.pagosDeudaReales),
    "egresosTotales" to Importe(flujo.egresosTotales),
    "excedente" to Importe(flujo.excedente),
    "tasaExcedente" to tasaExcedente.aJson(),
    "porCategoria" to porCategoria.entries.sortedBy { it.key.ordinal }.map {
        mapOf("categoria" to it.key, "tipo" to it.key.tipo, "esencial" to it.key.esencial, "total" to Importe(it.value))
    },
    "cantidadMovimientos" to cantidadMovimientos,
)

// ----------------------------------------------------------------------------------------------------- parámetros

/** `yyyy-MM`; cualquier otra cosa es 400 `PARAMETRO_INVALIDO`. */
internal fun mesDe(nombre: String, texto: String): YearMonth {
    if (!FORMATO_MES.matches(texto)) throw ParametroInvalido(nombre)
    return try {
        YearMonth.parse(texto)
    } catch (e: java.time.format.DateTimeParseException) {
        throw ParametroInvalido(nombre)
    }
}

private fun <E : Enum<E>> enumeracionDeConsulta(nombre: String, texto: String?, valores: List<E>): E? =
    if (texto.isNullOrEmpty()) null else valores.firstOrNull { it.name == texto } ?: throw ParametroInvalido(nombre)

internal fun enteroDeConsulta(nombre: String, texto: String?, porDefecto: Int, minimo: Int, maximo: Int, mensaje: String): Int {
    if (texto.isNullOrEmpty()) return porDefecto
    val n = texto.toIntOrNull() ?: throw ParametroInvalido(nombre)
    if (n < minimo || n > maximo) throw ParametroInvalido(nombre, mensaje)
    return n
}

// ----------------------------------------------------------------------------------------------------- lectura de cuerpos

private fun datosMovimiento(cuerpo: Map<String, Any?>?): DatosMovimiento {
    val l = LectorCuerpo(cuerpo, setOf("tipo", "monto", "fecha", "categoria", "deudaId", "concepto"))
    val tipo = l.enumeracion("tipo", TipoMovimiento.entries)
    val monto = l.decimal("monto", enteros = 12, mayorQueCero = true)
    val fecha = l.fecha("fecha")
    val categoria = l.enumeracion("categoria", CategoriaMovimiento.entries, obligatorio = false)
    val deudaId = l.entero("deudaId")
    val concepto = l.texto("concepto", obligatorio = false, noVacio = false, max = MAX_CONCEPTO)
    l.cerrar()
    return DatosMovimiento(tipo!!, monto!!, fecha!!, categoria, deudaId, concepto)
}

private fun declaracionSaldos(cuerpo: Map<String, Any?>?): DeclaracionSaldos {
    val l = LectorCuerpo(
        cuerpo,
        setOf(
            "fechaSaldo", "procedencia", "activosTotales", "activosLiquidos", "inversiones", "reservaEmergencia",
            "saldoDeudas", "pasivosRegistrados", "cuotasPrevistas", "gastoEsencialEstimado",
        ),
    )
    val fecha = l.fecha("fechaSaldo")
    val procedencia = l.enumeracion("procedencia", ProcedenciaSaldos.entries)
    val totales = l.decimal("activosTotales", enteros = 12)
    val liquidos = l.decimal("activosLiquidos", enteros = 12)
    val inversiones = l.decimal("inversiones", enteros = 12)
    val reserva = l.decimal("reservaEmergencia", enteros = 12)
    val deudas = l.decimal("saldoDeudas", enteros = 12)
    val pasivos = l.decimal("pasivosRegistrados", enteros = 12)
    val cuotas = l.decimal("cuotasPrevistas", enteros = 12)
    val estimado = l.decimal("gastoEsencialEstimado", obligatorio = false, enteros = 12)
    l.cerrar()
    return DeclaracionSaldos(
        fechaSaldo = fecha!!,
        procedencia = procedencia!!,
        posicion = PosicionPatrimonial(
            activosTotales = totales!!,
            activosLiquidos = liquidos!!,
            inversiones = inversiones!!,
            reservaEmergencia = reserva!!,
            saldoDeudas = deudas!!,
            pasivosRegistrados = pasivos!!,
            cuotasPrevistas = cuotas!!,
        ),
        gastoEsencialEstimado = estimado,
    )
}

// ----------------------------------------------------------------------------------------------------- rutas

fun rutasMovimientos(servicio: MovimientoService): List<Ruta> {
    val u = UsuarioLocal.ID
    return listOf(
        Ruta("POST", "/movimientos") { p -> Respuesta.creado(servicio.crear(u, datosMovimiento(p.solicitud.cuerpo)).aJson()) },
        // Orden fijo y estable: fecha descendente, luego id descendente.
        Ruta("GET", "/movimientos") { p ->
            val q = p.solicitud.consulta
            val filtro = FiltroMovimientos(
                mes = q["mes"]?.takeIf { it.isNotEmpty() }?.let { mesDe("mes", it) },
                tipo = enumeracionDeConsulta("tipo", q["tipo"], TipoMovimiento.entries),
                categoria = enumeracionDeConsulta("categoria", q["categoria"], CategoriaMovimiento.entries),
            )
            val pagina = enteroDeConsulta("pagina", q["pagina"], 0, 0, Int.MAX_VALUE, "debe ser 0 o mayor")
            val tamano = enteroDeConsulta("tamano", q["tamano"], 20, 1, MAX_TAMANO, "debe estar entre 1 y $MAX_TAMANO")
            val consulta = servicio.consultar(u, filtro, pagina, tamano)
            val total = consulta.pagina.total
            Respuesta.ok(
                mapOf(
                    "elementos" to consulta.pagina.elementos.map { it.aJson() },
                    "pagina" to pagina,
                    "tamano" to tamano,
                    "total" to total,
                    "totalPaginas" to ((total + tamano - 1) / tamano),
                    "resumenFiltrado" to mapOf(
                        "ingresosNetos" to Importe(consulta.resumen.ingresosNetos),
                        "gastosConsumo" to Importe(consulta.resumen.gastosConsumo),
                        "pagosDeudaReales" to Importe(consulta.resumen.pagosDeudaReales),
                        "cantidad" to consulta.resumen.cantidad,
                    ),
                ),
            )
        },
        Ruta("GET", "/movimientos/{id}") { p -> Respuesta.ok(servicio.obtener(u, p.parametroLong("id")).aJson()) },
        // Reemplazo completo. Cambia los datos del movimiento, nunca su propietario.
        Ruta("PUT", "/movimientos/{id}") { p ->
            Respuesta.ok(servicio.actualizar(u, p.parametroLong("id"), datosMovimiento(p.solicitud.cuerpo)).aJson())
        },
        Ruta("DELETE", "/movimientos/{id}") { p ->
            servicio.eliminar(u, p.parametroLong("id"))
            Respuesta.sinContenido()
        },
    )
}

fun rutasPeriodos(
    periodos: PeriodoService,
    resumenes: ResumenPeriodoService,
    indicadores: IndicadorFinancieroService,
    reloj: Clock,
): List<Ruta> {
    val u = UsuarioLocal.ID
    return listOf(
        Ruta("GET", "/periodos/{mes}") { p -> Respuesta.ok(periodos.consultar(u, mesDe("mes", p.parametros.getValue("mes"))).aJson()) },
        // Resumen del mes COMPLETO. El resumen de una búsqueda filtrada va en `GET /movimientos`.
        Ruta("GET", "/periodos/{mes}/resumen") { p ->
            val resumen = resumenes.resumen(u, mesDe("mes", p.parametros.getValue("mes")))
            Respuesta.ok(resumen.aJson(indicadores.tasaExcedente(resumen.flujo)))
        },
        Ruta("POST", "/periodos/{mes}/cerrar") { p ->
            val mes = mesDe("mes", p.parametros.getValue("mes"))
            periodos.cerrar(u, mes)
            Respuesta.ok(periodos.consultar(u, mes).aJson())
        },
        Ruta("POST", "/periodos/{mes}/reabrir") { p ->
            val mes = mesDe("mes", p.parametros.getValue("mes"))
            periodos.reabrir(u, mes)
            Respuesta.ok(periodos.consultar(u, mes).aJson())
        },
        // Ayuda de captura: saldos de HOY, sin guardar nada.
        Ruta("GET", "/periodos/{mes}/saldos/sugeridos") { p ->
            val mes = mesDe("mes", p.parametros.getValue("mes"))
            val actual = periodos.ofrecerSaldosActuales(u)
            Respuesta.ok(
                mapOf(
                    "mes" to mes.toString(),
                    "origen" to "ACTUAL",
                    "fechaConsulta" to LocalDate.now(reloj).toString(),
                    "actualizadoMasAntiguo" to actual.actualizadoMasAntiguo?.toString(),
                    "posicion" to actual.posicion.aJson(),
                ),
            )
        },
        // Declara o reconfirma los saldos del periodo (idempotente).
        Ruta("PUT", "/periodos/{mes}/saldos") { p ->
            val mes = mesDe("mes", p.parametros.getValue("mes"))
            Respuesta.ok(periodos.declararSaldos(u, mes, declaracionSaldos(p.solicitud.cuerpo)).aJson())
        },
    )
}
