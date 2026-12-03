package com.finsana.app.exportacion

import com.finsana.app.datos.Respaldo
import com.finsana.app.json.Json
import java.time.Instant

/**
 * Exportación LEGIBLE (S2): un único JSON con TODO lo que la persona registró y calculó, para que lo lea, lo guarde fuera del teléfono o lo cargue en otra
 * herramienta: deudas, activos, pasivos, movimientos, periodos, saldos y análisis (con el resultado y sus recomendaciones). Sale de la MISMA fotografía
 * consistente que el respaldo ([Respaldo.leer]), así que no puede diferir de lo guardado.
 *
 * No es el respaldo: el respaldo interno es el archivo para RESTAURAR (formato `finsana-respaldo`, sin cifrar, compatible con la app personal); este es
 * para LEER. **Sin cifrar contiene todos los datos en claro**; se puede cifrar con una contraseña propia ([CifradoExportacion]).
 */
object ExportacionLegible {
    const val FORMATO = "finsana-exportacion"
    const val VERSION_FORMATO = 1

    /** Tablas que se exponen, con el nombre legible de su sección. `usuario` es interna y no se exporta; el análisis lleva sus recomendaciones dentro. */
    private val SECCIONES = listOf(
        "deuda" to "deudas", "activo" to "activos", "pasivo" to "pasivos", "movimiento" to "movimientos",
        "registro_mensual" to "periodos", "saldo_periodo" to "saldos",
    )

    fun construir(contenido: Respaldo.Contenido, esquema: Int, creadoEn: Instant): Map<String, Any?> {
        val salida = LinkedHashMap<String, Any?>()
        salida["formato"] = FORMATO
        salida["version"] = VERSION_FORMATO
        salida["esquemaDeDatos"] = esquema
        salida["creadoEn"] = creadoEn.toString()
        salida["aviso"] = "Este archivo contiene tu información financiera. Si no está cifrado, está en claro: guárdalo solo en un lugar que controles."
        for ((tabla, nombre) in SECCIONES) salida[nombre] = (contenido.tablas[tabla] ?: emptyList()).map(::sinUsuario)
        val recomendaciones = (contenido.tablas["recomendacion"] ?: emptyList()).groupBy { it["analisis_id"] }
        salida["analisis"] = (contenido.tablas["analisis_financiero"] ?: emptyList()).map { fila ->
            val a = LinkedHashMap(sinUsuario(fila))
            a["recomendaciones"] = (recomendaciones[fila["id"]] ?: emptyList()).map { r -> LinkedHashMap(r).apply { remove("analisis_id") } }
            a
        }
        salida["perfil"] = (contenido.tablas["perfil_financiero"] ?: emptyList()).map(::sinUsuario)
        return salida
    }

    /** JSON con sangría de dos espacios (legible a simple vista), en UTF-8. */
    fun serializar(contenido: Respaldo.Contenido, esquema: Int, creadoEn: Instant): ByteArray =
        (bonito(construir(contenido, esquema, creadoEn), 0) + "\n").toByteArray(Charsets.UTF_8)

    /** Cuántos elementos hay de cada sección (para el resumen que se muestra tras exportar). */
    fun resumen(contenido: Respaldo.Contenido): Map<String, Int> = mapOf(
        "deudas" to contenido.conteo("deuda"), "activos" to contenido.conteo("activo"), "pasivos" to contenido.conteo("pasivo"),
        "movimientos" to contenido.conteo("movimiento"), "periodos" to contenido.conteo("registro_mensual"),
        "saldos" to contenido.conteo("saldo_periodo"), "analisis" to contenido.conteo("analisis_financiero"),
        "recomendaciones" to contenido.conteo("recomendacion"),
    )

    private fun sinUsuario(fila: Map<String, Any?>): Map<String, Any?> = fila.filterKeys { it != "usuario_id" }

    private fun bonito(valor: Any?, nivel: Int): String {
        val sangria = "  ".repeat(nivel + 1)
        val cierre = "  ".repeat(nivel)
        return when (valor) {
            is Map<*, *> ->
                if (valor.isEmpty()) "{}"
                else valor.entries.joinToString(",\n", "{\n", "\n$cierre}") { (k, v) -> "$sangria${Json.escribir(k as String)}: ${bonito(v, nivel + 1)}" }
            is List<*> ->
                if (valor.isEmpty()) "[]"
                else valor.joinToString(",\n", "[\n", "\n$cierre]") { "$sangria${bonito(it, nivel + 1)}" }
            else -> Json.escribir(valor)
        }
    }
}
