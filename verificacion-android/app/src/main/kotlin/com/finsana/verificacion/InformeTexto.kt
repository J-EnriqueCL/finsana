package com.finsana.verificacion

import android.os.Build

/** Datos del dispositivo y del runtime. No incluye identificadores del aparato ni datos personales. */
object Dispositivo {
    fun datos(): Map<String, String> = linkedMapOf(
        "fabricante" to Build.MANUFACTURER,
        "modelo" to Build.MODEL,
        "android" to Build.VERSION.RELEASE,
        "apiLevel" to Build.VERSION.SDK_INT.toString(),
        "abis" to Build.SUPPORTED_ABIS.joinToString(","),
        "vmNombre" to (System.getProperty("java.vm.name") ?: "?"),
        "vmVersion" to (System.getProperty("java.vm.version") ?: "?"),
        // Versión de la biblioteca estándar de Kotlin CARGADA en este proceso. NO es la versión del compilador:
        // esa es la registrada al compilar (construccion.json -> kotlinGradlePlugin).
        "kotlinStdlibCargadaEnAndroid" to KotlinVersion.CURRENT.toString(),
        "memoriaMaximaMB" to (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toString(),
    )
}

object InformeTexto {

    private fun s(v: String): String = buildString {
        append('"')
        v.forEach { c ->
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    private fun lista(v: List<String>) = v.joinToString(",", "[", "]") { s(it) }

    private fun comparador(c: Comparador) =
        "{\"seccion\":${s(c.seccion)},\"comprobaciones\":${c.comprobaciones},\"fallos\":${c.fallos},\"milisegundos\":${c.milisegundos},\"ejemplos\":${lista(c.ejemplos)}}"

    fun json(informe: Informe, dispositivo: Map<String, String>): String = buildString {
        append("{\n\"formato\":\"finsana-informe-verificacion-android\",\"version\":1,\n")
        append("\"veredicto\":").append(s(informe.veredicto)).append(",\n")
        append("\"dispositivo\":{").append(dispositivo.entries.joinToString(",") { "${s(it.key)}:${s(it.value)}" }).append("},\n")
        append("\"construccion\":").append(informe.construccion.trim()).append(",\n")
        append("\"controlNegativo\":{\"correcto\":${informe.control.correcto},\"inyectadas\":${informe.control.inyectadas},")
            .append("\"detectadas\":${informe.control.detectadas},\"detalle\":${lista(informe.control.detalle)}},\n")
        append("\"integridad\":").append(comparador(informe.integridad)).append(",\n")
        append("\"secciones\":[\n").append(informe.secciones.joinToString(",\n") { comparador(it) }).append("\n],\n")
        append("\"puertoTransacciones\":{\"alcance\":${s(Informe.ALCANCE_PUERTO)},\"veredicto\":${s(informe.veredictoPuerto)},")
            .append("\"resultado\":${comparador(informe.puerto)}},\n")
        append("\"observaciones\":[").append(
            informe.observaciones.joinToString(",") {
                "{\"nombre\":${s(it.nombre)},\"descripcion\":${s(it.descripcion)},\"casos\":${it.casos},\"distintos\":${it.distintos},\"ejemplos\":${lista(it.ejemplos)}}"
            },
        ).append("],\n")
        append("\"milisegundosTotales\":${informe.milisegundosTotales}\n}\n")
    }

    fun resumen(informe: Informe, dispositivo: Map<String, String>, kotlinCompilado: String): String = buildString {
        appendLine("VEREDICTO: ${informe.veredicto}")
        appendLine()
        appendLine("Dispositivo: ${dispositivo["fabricante"]} ${dispositivo["modelo"]}, Android ${dispositivo["android"]} (API ${dispositivo["apiLevel"]})")
        appendLine("Runtime: ${dispositivo["vmNombre"]} ${dispositivo["vmVersion"]}, ABI ${dispositivo["abis"]}")
        appendLine("Kotlin del compilador (registrado al compilar): $kotlinCompilado")
        appendLine("Kotlin stdlib cargada en Android: ${dispositivo["kotlinStdlibCargadaEnAndroid"]}")
        appendLine()
        val ctl = informe.control
        appendLine("Control negativo: ${if (ctl.correcto) "CORRECTO" else "FALLIDO"} (${ctl.detectadas}/${ctl.inyectadas} discrepancias inyectadas detectadas)")
        appendLine("Integridad: ${informe.integridad.comprobaciones} comprobaciones, ${informe.integridad.fallos} fallos")
        appendLine()
        informe.secciones.forEach { appendLine("%-18s %9d comprobaciones  %6d fallos  %7d ms".format(it.seccion, it.comprobaciones, it.fallos, it.milisegundos)) }
        appendLine("Total (vectores v1): ${informe.secciones.sumOf { it.comprobaciones }} comprobaciones, ${informe.secciones.sumOf { it.fallos }} fallos, ${informe.milisegundosTotales} ms")
        appendLine()
        appendLine("Puerto Transacciones (aparte de v1): ${informe.puerto.comprobaciones} comprobaciones, ${informe.puerto.fallos} fallos -> ${informe.veredictoPuerto}")
        appendLine("  ${Informe.ALCANCE_PUERTO}.")
        informe.observaciones.forEach { appendLine(); appendLine("Observación ${it.nombre}: ${it.distintos} de ${it.casos} distintos (no es un fallo por sí misma)") }
        val ejemplos = (listOf(informe.integridad) + informe.secciones + informe.puerto).flatMap { c -> c.ejemplos.take(5).map { "[${c.seccion}] $it" } }
        if (ejemplos.isNotEmpty()) {
            appendLine()
            appendLine("Primeras discrepancias:")
            ejemplos.take(30).forEach { appendLine("  $it") }
        }
        if (!ctl.correcto) {
            appendLine()
            ctl.detalle.forEach { appendLine("  $it") }
        }
    }
}
