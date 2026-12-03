package com.finsana.app.api

import com.finsana.finanzas.domain.DatosPerfil
import com.finsana.finanzas.domain.EnfoqueFinanciero
import com.finsana.finanzas.domain.NivelExplicacion
import com.finsana.finanzas.domain.PerfilFinanciero
import com.finsana.finanzas.domain.PerfilService
import com.finsana.finanzas.domain.VistaPreferida

/*
 * `GET`/`PUT /perfil`: el contrato de PerfilApi.kt del backend (mismos campos y nombres). Reemplazo completo: todos los campos son
 * obligatorios, una propiedad desconocida es 400 `CUERPO_INVALIDO` y las reglas de negocio (gastos activo; análisis requiere deudas y
 * reserva) las aplica el núcleo al construir los datos (422). El propietario sale de `UsuarioLocal`, nunca del cuerpo.
 */

private fun PerfilFinanciero.aJson(): Map<String, Any?> = mapOf(
    "enfoque" to datos.enfoque,
    "vista" to datos.vista,
    "explicacion" to datos.explicacion,
    "moduloGastos" to datos.gastos,
    "moduloDeudas" to datos.deudas,
    "moduloReserva" to datos.reserva,
    "moduloInversiones" to datos.inversiones,
    "moduloAnalisis" to datos.analisis,
    "creadoEn" to creadoEn.toString(),
    "actualizadoEn" to actualizadoEn.toString(),
)

private fun consulta(perfil: PerfilFinanciero?): Map<String, Any?> = mapOf("configurado" to (perfil != null), "perfil" to perfil?.aJson())

private fun datosPerfil(cuerpo: Map<String, Any?>?): DatosPerfil {
    val l = LectorCuerpo(
        cuerpo,
        setOf("enfoque", "vista", "explicacion", "moduloGastos", "moduloDeudas", "moduloReserva", "moduloInversiones", "moduloAnalisis"),
    )
    val enfoque = l.enumeracion("enfoque", EnfoqueFinanciero.entries)
    val vista = l.enumeracion("vista", VistaPreferida.entries)
    val explicacion = l.enumeracion("explicacion", NivelExplicacion.entries)
    val gastos = l.booleano("moduloGastos")
    val deudas = l.booleano("moduloDeudas")
    val reserva = l.booleano("moduloReserva")
    val inversiones = l.booleano("moduloInversiones")
    val analisis = l.booleano("moduloAnalisis")
    l.cerrar()
    return DatosPerfil(enfoque!!, vista!!, explicacion!!, gastos!!, deudas!!, reserva!!, inversiones!!, analisis!!)
}

fun rutasPerfil(servicio: PerfilService): List<Ruta> = listOf(
    Ruta("GET", "/perfil") { Respuesta.ok(consulta(servicio.obtener(UsuarioLocal.ID))) },
    Ruta("PUT", "/perfil") { p -> Respuesta.ok(consulta(servicio.reemplazar(UsuarioLocal.ID, datosPerfil(p.solicitud.cuerpo)))) },
)
