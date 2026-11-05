package com.finsana.app.autopruebas

import com.finsana.app.Servicios
import com.finsana.app.json.Json
import java.math.BigDecimal

/** Respuesta decodificada del puente: (estado, cuerpo JSON como Map/List, texto crudo del cuerpo). */
class Resp(val estado: Int, val cuerpo: Any?, val texto: String?) {
    val mapa: Map<*, *> get() = cuerpo as Map<*, *>
    val lista: List<*> get() = cuerpo as List<*>
    val codigo: Any? get() = (cuerpo as? Map<*, *>)?.get("codigo")
}

private var contadorPeticiones = 0

/** Una petición completa por el puente (mensaje JSON, procesador, sobre de respuesta), exactamente como la envía la WebView. */
fun llamar(s: Servicios, metodo: String, url: String, cuerpo: Map<String, Any?>? = null): Resp {
    val mensaje = Json.escribir(mapOf("id" to "t${++contadorPeticiones}", "metodo" to metodo, "url" to url, "cuerpo" to cuerpo?.let { Json.escribir(it) }))
    val sobre = Json.leer(s.procesador.procesar(mensaje)) as Map<*, *>
    val texto = sobre["cuerpo"] as String?
    return Resp((sobre["estado"] as BigDecimal).toInt(), texto?.let { Json.leer(it) }, texto)
}
