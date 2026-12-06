package com.finsana.finanzas.domain

import java.text.Normalizer

/**
 * Decide, **en el teléfono**, si una pregunta dice para cuándo es. El modelo no puede decir «no hay fecha» (su contrato exige un
 * mes), así que ante «¿Es posible viajar a Miami?» suponía el mes actual. Si ninguna forma de esta **lista cerrada** aparece, no se
 * calcula: se pide la fecha, diga lo que diga el modelo. Una forma que falte aquí hace preguntar de más, nunca calcular de más.
 *
 * Formas reconocidas (sin distinguir mayúsculas ni acentos):
 *  1. «dentro de N meses», «en N meses», «de aquí a N meses»; N en cifras (1 o 2 dígitos), «un», o en palabras de «dos» a
 *     «veinticuatro».
 *  2. «este mes».
 *  3. «el mes que entra», «el mes que viene», «el próximo mes», «el mes próximo», «el siguiente mes», «el mes siguiente».
 *  4. Nombre de mes y año: «marzo de 2027», «marzo del 2027», «marzo 2027».
 *
 * No cuentan, entre otras: un año o un mes solos, «hoy», semanas, días, años («en 2 años»), festividades y cualquier mes pasado.
 *
 * Límite conocido: solo comprueba que la pregunta **dice** una fecha; no que el modelo la haya leído bien. «Gano esto este mes,
 * ¿puedo viajar?» se acepta aunque «este mes» no sea la fecha del viaje.
 */
/** La forma en que la pregunta dijo la fecha. */
enum class FormaDeFecha { CANTIDAD_DE_MESES, ESTE_MES, MES_SIGUIENTE, MES_Y_ANIO }

/** Una fecha reconocida en la pregunta. [fragmento] son las palabras tal como se escribieron. */
data class FechaReconocida(val expresion: ExpresionDeFecha, val fragmento: String, val forma: FormaDeFecha)

object ReconocedorDeFecha {

    /** Todas las fechas de la lista cerrada que dice la pregunta, en orden de aparición. */
    fun reconocer(pregunta: String): List<FechaReconocida> {
        val texto = aPlano(pregunta) // conserva la longitud: los índices valen para el original
        return FORMAS.flatMap { (forma, patron) -> patron.findAll(texto).map { forma to it }.toList() }
            .sortedBy { (_, m) -> m.range.first }
            .map { (forma, m) -> FechaReconocida(expresion(forma, m), pregunta.substring(m.range), forma) }
    }

    fun dicePara(pregunta: String): Boolean = reconocer(pregunta).isNotEmpty()

    private fun expresion(forma: FormaDeFecha, m: MatchResult): ExpresionDeFecha = when (forma) {
        FormaDeFecha.CANTIDAD_DE_MESES -> ExpresionDeFecha.EnMeses(cantidad(m.groupValues[1]))
        FormaDeFecha.ESTE_MES -> ExpresionDeFecha.EnMeses(0)
        FormaDeFecha.MES_SIGUIENTE -> ExpresionDeFecha.EnMeses(1)
        FormaDeFecha.MES_Y_ANIO -> ExpresionDeFecha.MesCalendario(m.groupValues[2].toInt(), numeroDeMes(m.groupValues[1]))
    }

    private fun cantidad(texto: String): Int = texto.toIntOrNull() ?: if (texto == "un") 1 else EN_PALABRAS.indexOf(texto) + 2

    private fun numeroDeMes(nombre: String): Int = if (nombre == "setiembre") 9 else MESES_EN_ORDEN.indexOf(nombre) + 1

    private fun aPlano(texto: String): String = buildString(texto.length) {
        for (c in texto) append(Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
    }

    /** De «dos» a «veinticuatro», en orden. */
    private val EN_PALABRAS = listOf(
        "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce", "trece", "catorce", "quince",
        "dieciseis", "diecisiete", "dieciocho", "diecinueve", "veinte", "veintiuno", "veintidos", "veintitres", "veinticuatro",
    )

    private val MESES_EN_ORDEN = listOf(
        "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre",
    )

    // El más largo primero: «veinticuatro» antes que «veinte».
    private val CANTIDAD = "\\d{1,2}|un|" + EN_PALABRAS.sortedByDescending { it.length }.joinToString("|")

    private val NOMBRES_DE_MES = MESES_EN_ORDEN.joinToString("|") + "|setiembre"

    private val FORMAS: List<Pair<FormaDeFecha, Regex>> = listOf(
        FormaDeFecha.CANTIDAD_DE_MESES to Regex("""\b(?:dentro\s+de|en|de\s+aqui\s+a)\s+($CANTIDAD)\s+mes(?:es)?\b(?!\s+pasad)"""),
        FormaDeFecha.ESTE_MES to Regex("""\beste\s+mes\b(?!\s+pasad)"""),
        FormaDeFecha.MES_SIGUIENTE to Regex("""\b(?:el\s+)?(?:mes\s+que\s+(?:entra|viene)|proximo\s+mes|mes\s+proximo|siguiente\s+mes|mes\s+siguiente)\b(?!\s+pasad)"""),
        FormaDeFecha.MES_Y_ANIO to Regex("""\b($NOMBRES_DE_MES)\s+(?:del?\s+)?(20\d{2})\b"""),
    )
}
