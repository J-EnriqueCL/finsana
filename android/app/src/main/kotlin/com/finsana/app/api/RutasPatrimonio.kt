package com.finsana.app.api

import com.finsana.app.json.Importe
import com.finsana.finanzas.domain.Activo
import com.finsana.finanzas.domain.ActivoService
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.Deuda
import com.finsana.finanzas.domain.DeudaService
import com.finsana.finanzas.domain.EdicionActivo
import com.finsana.finanzas.domain.EdicionDeuda
import com.finsana.finanzas.domain.Pasivo
import com.finsana.finanzas.domain.PasivoService
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda

/*
 * Deudas, activos y pasivos: el contrato de PatrimonioApi.kt del backend (rutas, cuerpos, validaciones, respuestas) sobre los
 * servicios del núcleo. Ningún cuerpo incluye propietario: siempre es el usuario local, y una propiedad desconocida es 400.
 * Los importes viajan como cadenas decimales con al menos 2 decimales.
 */

private const val MAX_NOMBRE = 120

// ----------------------------------------------------------------------------------------------------- JSON de respuesta

private fun Deuda.aJson() = mapOf(
    "id" to id,
    "nombre" to nombre,
    "tipo" to tipo,
    "saldoActual" to Importe(saldoActual),
    "pagoMensual" to Importe(pagoMensual),
    "tasaInteresAnual" to tasaInteresAnual?.let { Importe(it) },
    "activa" to activa,
)

private fun Activo.aJson() = mapOf(
    "id" to id,
    "nombre" to nombre,
    "tipo" to tipo,
    "valor" to Importe(valor),
    "esReservaEmergencia" to esReservaEmergencia,
)

private fun Pasivo.aJson() = mapOf("id" to id, "nombre" to nombre, "monto" to Importe(monto))

// ----------------------------------------------------------------------------------------------------- lectura de cuerpos

private fun datosDeuda(cuerpo: Map<String, Any?>?): DatosDeuda {
    val l = LectorCuerpo(cuerpo, setOf("nombre", "tipo", "saldoActual", "pagoMensual", "tasaInteresAnual", "activa"))
    val nombre = l.texto("nombre", max = MAX_NOMBRE)
    val tipo = l.enumeracion("tipo", TipoDeuda.entries)
    val saldo = l.decimal("saldoActual", enteros = 12)
    val pago = l.decimal("pagoMensual", enteros = 12)
    val tasa = l.decimal("tasaInteresAnual", obligatorio = false, enteros = 4)
    val activa = l.booleano("activa", obligatorio = false, porDefecto = true)
    l.cerrar()
    return DatosDeuda(nombre!!, tipo!!, saldo!!, pago!!, tasa, activa!!)
}

private fun edicionDeuda(cuerpo: Map<String, Any?>?): EdicionDeuda {
    val l = LectorCuerpo(cuerpo, setOf("nombre", "tipo", "pagoMensual", "tasaInteresAnual", "activa"))
    val nombre = l.texto("nombre", max = MAX_NOMBRE)
    val tipo = l.enumeracion("tipo", TipoDeuda.entries)
    val pago = l.decimal("pagoMensual", enteros = 12)
    val tasa = l.decimal("tasaInteresAnual", obligatorio = false, enteros = 4)
    val activa = l.booleano("activa")
    l.cerrar()
    return EdicionDeuda(nombre!!, tipo!!, pago!!, tasa, activa!!)
}

private fun datosActivo(cuerpo: Map<String, Any?>?): DatosActivo {
    val l = LectorCuerpo(cuerpo, setOf("nombre", "tipo", "valor"))
    val nombre = l.texto("nombre", max = MAX_NOMBRE)
    val tipo = l.enumeracion("tipo", TipoActivo.entries)
    val valor = l.decimal("valor", enteros = 12)
    l.cerrar()
    return DatosActivo(nombre!!, tipo!!, valor!!)
}

private fun edicionActivo(cuerpo: Map<String, Any?>?): EdicionActivo {
    val l = LectorCuerpo(cuerpo, setOf("nombre", "valor"))
    val nombre = l.texto("nombre", max = MAX_NOMBRE)
    val valor = l.decimal("valor", enteros = 12)
    l.cerrar()
    return EdicionActivo(nombre!!, valor!!)
}

private fun datosPasivo(cuerpo: Map<String, Any?>?): DatosPasivo {
    val l = LectorCuerpo(cuerpo, setOf("nombre", "monto"))
    val nombre = l.texto("nombre", max = MAX_NOMBRE)
    val monto = l.decimal("monto", enteros = 12)
    l.cerrar()
    return DatosPasivo(nombre!!, monto!!)
}

/** Boolean de consulta como Spring: true/on/yes/1 y false/off/no/0. */
private fun booleanoDeConsulta(nombre: String, texto: String?): Boolean? = when (texto?.lowercase()) {
    null, "" -> null
    "true", "on", "yes", "1" -> true
    "false", "off", "no", "0" -> false
    else -> throw ParametroInvalido(nombre)
}

// ----------------------------------------------------------------------------------------------------- rutas

fun rutasPatrimonio(deudas: DeudaService, activos: ActivoService, pasivos: PasivoService): List<Ruta> {
    val u = UsuarioLocal.ID
    return listOf(
        // ---- deudas
        Ruta("GET", "/deudas") { p ->
            Respuesta.ok(deudas.listar(u, booleanoDeConsulta("activa", p.solicitud.consulta["activa"])).map { it.aJson() })
        },
        Ruta("POST", "/deudas") { p -> Respuesta.creado(deudas.crear(u, datosDeuda(p.solicitud.cuerpo)).aJson()) },
        Ruta("GET", "/deudas/{id}") { p -> Respuesta.ok(deudas.obtener(u, p.parametroLong("id")).aJson()) },
        Ruta("PUT", "/deudas/{id}") { p -> Respuesta.ok(deudas.editar(u, p.parametroLong("id"), edicionDeuda(p.solicitud.cuerpo)).aJson()) },
        Ruta("PATCH", "/deudas/{id}/saldo") { p ->
            val id = p.parametroLong("id")
            val l = LectorCuerpo(p.solicitud.cuerpo, setOf("saldo"))
            val saldo = l.decimal("saldo", enteros = 12)
            l.cerrar()
            deudas.actualizarSaldo(u, id, saldo!!)
            Respuesta.ok(deudas.obtener(u, id).aJson())
        },

        // ---- activos
        Ruta("GET", "/activos") { Respuesta.ok(activos.listar(u).map { it.aJson() }) },
        Ruta("POST", "/activos") { p -> Respuesta.creado(activos.crear(u, datosActivo(p.solicitud.cuerpo)).aJson()) },
        Ruta("GET", "/activos/{id}") { p -> Respuesta.ok(activos.obtener(u, p.parametroLong("id")).aJson()) },
        Ruta("PUT", "/activos/{id}") { p -> Respuesta.ok(activos.editar(u, p.parametroLong("id"), edicionActivo(p.solicitud.cuerpo)).aJson()) },
        Ruta("DELETE", "/activos/{id}") { p ->
            activos.eliminar(u, p.parametroLong("id"))
            Respuesta.sinContenido()
        },
        Ruta("PUT", "/activos/{id}/reserva-emergencia") { p ->
            val id = p.parametroLong("id")
            val l = LectorCuerpo(p.solicitud.cuerpo, setOf("esReserva"))
            val esReserva = l.booleano("esReserva")
            l.cerrar()
            Respuesta.ok(activos.definirReservaEmergencia(u, id, esReserva!!).aJson())
        },

        // ---- pasivos
        Ruta("GET", "/pasivos") { Respuesta.ok(pasivos.listar(u).map { it.aJson() }) },
        Ruta("POST", "/pasivos") { p -> Respuesta.creado(pasivos.crear(u, datosPasivo(p.solicitud.cuerpo)).aJson()) },
        Ruta("GET", "/pasivos/{id}") { p -> Respuesta.ok(pasivos.obtener(u, p.parametroLong("id")).aJson()) },
        Ruta("PUT", "/pasivos/{id}") { p -> Respuesta.ok(pasivos.editar(u, p.parametroLong("id"), datosPasivo(p.solicitud.cuerpo)).aJson()) },
        Ruta("DELETE", "/pasivos/{id}") { p ->
            pasivos.eliminar(u, p.parametroLong("id"))
            Respuesta.sinContenido()
        },
    )
}
