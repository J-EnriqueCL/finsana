package com.finsana.app.asistente

import com.finsana.app.api.CuerpoInvalido
import com.finsana.app.api.DetalleError
import com.finsana.app.api.ParametroInvalido
import com.finsana.app.api.Peticion
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.finanzas.domain.AsistenteGuiado
import com.finsana.finanzas.domain.ExpresionDeFecha
import com.finsana.finanzas.domain.OpcionDeMenu
import com.finsana.finanzas.domain.SolicitudDeHerramienta
import java.math.BigDecimal

/**
 * ETAPA 4 (bloque 4.5a), SOLO variante `prueba`: el MODO GUIADO del chat. El menú y las tres herramientas (simular un gasto, resolver una fecha y ver si cabe un gasto) sin texto libre
 * y SIN RED: no usa el proxy, las tareas ni el hilo de red, así que funciona aunque se agote la cuota o falle la conexión. Corre en el hilo de datos (las
 * herramientas leen la base) y es de solo lectura: no escribe nada en ningún sitio. Ver `docs/asistente-chat-etapa4.md` §3.A.
 *
 * Rutas (bajo `/api/v1`):
 *  - `GET /asistente/menu`: las opciones del menú. No admite parámetros.
 *  - `POST /asistente/guiado`: `{"opcion":"SIMULAR_GASTO","importe":"5000.00","fecha":{...}}` o `{"opcion":"RESOLVER_FECHA","fecha":{...}}`, con
 *    `{"opcion":"VIABILIDAD_GASTO","fecha":{...}}`, con `importe` opcional (sin él se informa el disponible y se pide el costo), con
 *    `fecha` = `{"meses":N}` o `{"anio":A,"mes":M}`.
 *
 * Una entrada que no tiene la forma exacta es `400` y NO llega a las herramientas. Lo que tiene la forma correcta pero el asistente no puede resolver (un mes
 * pasado, más de 24 meses, «sin saldos declarados») es un `200` con el texto de la plantilla del núcleo: son resultados del asistente, no errores de forma.
 */

/** Una solicitud guiada ya validada. */
sealed interface SolicitudGuiada {
    data class Simular(val importe: BigDecimal, val fecha: ExpresionDeFecha) : SolicitudGuiada

    data class Resolver(val fecha: ExpresionDeFecha) : SolicitudGuiada

    data class Viabilidad(val importe: BigDecimal?, val fecha: ExpresionDeFecha) : SolicitudGuiada
}

/** Un importe: cadena decimal plana, hasta 12 enteros y 2 decimales, sin signo (la regla del proyecto: los importes viajan como cadena). */
private val FORMA_DE_IMPORTE = Regex("[0-9]{1,12}(\\.[0-9]{1,2})?")

/** La clave que marca un mes elegido con un botón de la conversación. */
private const val MES_ELEGIDO = "mesElegido"

private const val MAXIMO_DE_MESES = 9999
private const val MAXIMO_DE_ANIO = 9999

private fun invalido(campo: String, mensaje: String): Nothing =
    throw CuerpoInvalido("El cuerpo de la solicitud no es válido", listOf(DetalleError(campo, mensaje)))

private fun sinClavesDeMas(cuerpo: Map<*, *>, permitidas: Set<String>, prefijo: String) {
    for (clave in cuerpo.keys) {
        if (clave !is String || clave !in permitidas) {
            throw CuerpoInvalido("La solicitud incluye una propiedad no permitida", listOf(DetalleError(prefijo + clave, "propiedad no permitida")))
        }
    }
}

/** Un entero JSON estricto (sin decimales ni exponente) dentro de `[minimo, maximo]`. */
private fun entero(valor: Any?, campo: String, minimo: Int, maximo: Int): Int {
    if (valor !is BigDecimal || valor.scale() != 0) invalido(campo, "debe ser un entero")
    if (valor < BigDecimal(minimo) || valor > BigDecimal(maximo)) invalido(campo, "debe estar entre $minimo y $maximo")
    return valor.toInt()
}

private fun leerFecha(valor: Any?): ExpresionDeFecha {
    val f = valor as? Map<*, *> ?: invalido("fecha", "es obligatoria: meses, o anio y mes")
    val claves = f.keys.toSet()
    return when {
        claves == setOf("meses") -> ExpresionDeFecha.EnMeses(entero(f["meses"], "fecha.meses", 0, MAXIMO_DE_MESES))
        claves == setOf("anio", "mes") -> ExpresionDeFecha.MesCalendario(
            entero(f["anio"], "fecha.anio", 1, MAXIMO_DE_ANIO),
            entero(f["mes"], "fecha.mes", 1, 12),
        )
        else -> invalido("fecha", "usa solo meses, o anio y mes")
    }
}

private fun leerImporte(cuerpo: Map<String, Any?>): BigDecimal {
    if ("importe" !in cuerpo) invalido("importe", "es obligatorio para simular un gasto")
    val v = cuerpo["importe"] as? String ?: invalido("importe", "debe ser una cadena decimal, por ejemplo \"5000.00\"")
    if (!FORMA_DE_IMPORTE.matches(v)) invalido("importe", "debe ser un decimal positivo con hasta 2 decimales")
    val d = BigDecimal(v)
    if (d.signum() <= 0) invalido("importe", "debe ser mayor que cero")
    return d
}

/** Valida el cuerpo de `POST /asistente/guiado`. Solo valida: no ejecuta nada ni cambia ningún estado. */
fun leerSolicitudGuiada(cuerpo: Map<String, Any?>?): SolicitudGuiada {
    if (cuerpo == null) throw CuerpoInvalido("El cuerpo de la solicitud no es un JSON válido")
    sinClavesDeMas(cuerpo, setOf("opcion", "importe", "fecha", MES_ELEGIDO), "")
    if (MES_ELEGIDO in cuerpo) {
        if (cuerpo[MES_ELEGIDO] != true) invalido(MES_ELEGIDO, "solo admite verdadero")
        if (leerFecha(cuerpo["fecha"]) !is ExpresionDeFecha.MesCalendario) invalido(MES_ELEGIDO, "exige anio y mes")
    }
    val nombre = cuerpo["opcion"] as? String
    val opcion = OpcionDeMenu.entries.firstOrNull { it.name == nombre } ?: invalido("opcion", "debe ser SIMULAR_GASTO, RESOLVER_FECHA o VIABILIDAD_GASTO")
    return when (opcion) {
        OpcionDeMenu.SIMULAR_GASTO -> {
            val importe = leerImporte(cuerpo)
            SolicitudGuiada.Simular(importe, leerFecha(cuerpo["fecha"]))
        }
        OpcionDeMenu.RESOLVER_FECHA -> {
            if ("importe" in cuerpo) invalido("importe", "no se admite al resolver una fecha")
            SolicitudGuiada.Resolver(leerFecha(cuerpo["fecha"]))
        }
        OpcionDeMenu.VIABILIDAD_GASTO -> {
            // El costo es opcional: sin la clave. Si viene, con la misma forma que al simular.
            val importe = if ("importe" in cuerpo) leerImporte(cuerpo) else null
            SolicitudGuiada.Viabilidad(importe, leerFecha(cuerpo["fecha"]))
        }
    }
}

/** Las dos rutas del modo guiado. */
fun rutasGuiadas(asistente: AsistenteGuiado): List<Ruta> = listOf(
    Ruta("GET", "/asistente/menu") { p -> menu(asistente, p) },
    Ruta("POST", "/asistente/guiado") { p -> guiado(asistente, p) },
)

private fun menu(asistente: AsistenteGuiado, p: Peticion): Respuesta {
    p.solicitud.consulta.keys.firstOrNull()?.let { throw ParametroInvalido(it) }
    return Respuesta.ok(mapOf("opciones" to asistente.menu().map { mapOf("codigo" to it.name, "titulo" to it.titulo) }))
}

private fun guiado(asistente: AsistenteGuiado, p: Peticion): Respuesta {
    val solicitud = when (val s = leerSolicitudGuiada(p.solicitud.cuerpo)) {
        is SolicitudGuiada.Simular -> SolicitudDeHerramienta.SimularGasto(s.importe, s.fecha)
        is SolicitudGuiada.Resolver -> SolicitudDeHerramienta.ResolverFecha(s.fecha)
        is SolicitudGuiada.Viabilidad -> SolicitudDeHerramienta.ViabilidadDeGasto(s.importe, s.fecha)
    }
    // Un mes elegido con un botón sigue a una pregunta escrita: muestra «Entendí». Lo que se llena en el formulario, no.
    val resultado = if (p.solicitud.cuerpo?.get(MES_ELEGIDO) == true) {
        val e = asistente.entenderElegida(solicitud)
        ResultadoDeConsulta(ModoDeRespuesta.LOCAL, null, e.respuesta, null, null, e.entendido)
    } else {
        ResultadoDeConsulta(ModoDeRespuesta.LOCAL, null, asistente.responder(solicitud), null, null)
    }
    return Respuesta.ok(cuerpoDeLista(resultado))
}
