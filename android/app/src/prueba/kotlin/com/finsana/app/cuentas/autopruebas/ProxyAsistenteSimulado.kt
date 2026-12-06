package com.finsana.app.cuentas.autopruebas

/**
 * Proxy del asistente SIMULADO para las autopruebas del emulador. Vive SOLO en la variante `prueba` (`src/prueba`): ni `comercial` ni
 * `comercialDepuracion` ni la app personal lo compilan. Solo se activa cuando la actividad de autopruebas (protegida con DUMP) instala el
 * transporte simulado. No llama a ningún modelo ni a la red.
 *
 * Recibe la pregunta YA enmascarada, como la función real, y devuelve lo que entregaría ella para un conjunto CERRADO de preguntas
 * ficticias. A cualquier otra no responde (`null`, un 404): así, si el teléfono enmascarara mal un año, la prueba falla.
 *
 * | Pregunta enmascarada | Respuesta |
 * |---|---|
 * | contiene «viajar» y «el mes que entra» | `viabilidad_gasto`, `meses` 1 |
 * | «¿Es posible viajar a Miami?» | `viabilidad_gasto`, `meses` 0 (lo que supuso Gemini en la medición) |
 * | «¿Puedo gastar {IMPORTE_1} en un viaje?» | `viabilidad_gasto` con importe, `meses` 0 |
 * | «¿Qué pasa si gasto {IMPORTE_1}?» | `simular_gasto` con importe, `meses` 0 |
 * | «¿Puedo viajar en AAAA?», «… en el AAAA?», «… para AAAA?» | `fuera_de_lista` (la función real: año sin mes) |
 * | «¿Puedo viajar en marzo del AAAA?» | `viabilidad_gasto`, `anio` AAAA y `mes` 3 (la función real lo calcula) |
 */
object ProxyAsistenteSimulado : (String) -> String? {
    private const val MARCADOR = "{IMPORTE_1}"
    private val ANIO_SIN_MES = Regex("""^¿Puedo viajar (?:en|en el|para) 20\d{2}\?$""")
    private val MARZO_DEL = Regex("""^¿Puedo viajar en marzo del (20\d{2})\?$""")

    override fun invoke(pregunta: String): String? {
        if (pregunta.contains("viajar") && pregunta.contains("el mes que entra")) return cuerpo("viabilidad_gasto", """"meses":"1"""")
        if (pregunta == "¿Es posible viajar a Miami?") return cuerpo("viabilidad_gasto", """"meses":"0"""")
        if (pregunta == "¿Puedo gastar $MARCADOR en un viaje?") return cuerpo("viabilidad_gasto", """"importe":"$MARCADOR","meses":"0"""")
        if (pregunta == "¿Qué pasa si gasto $MARCADOR?") return cuerpo("simular_gasto", """"importe":"$MARCADOR","meses":"0"""")
        if (ANIO_SIN_MES.matches(pregunta)) return cuerpo("fuera_de_lista", "")
        val marzo = MARZO_DEL.matchEntire(pregunta) ?: return null
        return cuerpo("viabilidad_gasto", """"anio":"${marzo.groupValues[1]}","mes":"3"""")
    }

    private fun cuerpo(herramienta: String, parametros: String) =
        """{"herramienta":"$herramienta","parametros":{$parametros},"consultasRestantes":19,"fallosRestantes":5}"""
}
