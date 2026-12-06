package com.finsana.finanzas.domain

import java.math.BigDecimal
import java.text.Normalizer
import java.time.Clock
import java.time.Year
import java.time.ZoneId

enum class MotivoRechazoMensaje(val mensaje: String) {
    MENSAJE_VACIO("Escribe tu pregunta."),
    MENSAJE_DEMASIADO_LARGO("El mensaje supera ${ParametrosAsistente.LONGITUD_MAXIMA_MENSAJE} caracteres."),
    IMPORTE_CON_PALABRAS("Escribe el importe en cifras, por ejemplo 5000, 5,000, \$5000, \$5,000 o 5k."),
    FORMATO_NO_RECONOCIDO("Escribe el importe en uno de estos formatos: 5000, 5,000, \$5000, \$5,000 o 5k."),
    MARCADOR_EN_TEXTO("El mensaje contiene llaves que no se pueden enviar."),
}

sealed interface ResultadoExtraccion {
    /**
     * @property textoSeguro la pregunta con cada importe cambiado por un marcador (`{IMPORTE_1}`...): es lo único que puede salir
     *   del teléfono.
     * @property importes marcador → importe real. **No sale del teléfono.**
     */
    class Enmascarada(val textoSeguro: String, private val importes: Map<String, BigDecimal>) : ResultadoExtraccion {
        val marcadores: Set<String> get() = importes.keys

        /** El importe real de un marcador, o `null` si el marcador no existe (p. ej. lo inventó el modelo). */
        fun importeDe(marcador: String): BigDecimal? = importes[marcador]

        // Sin toString con importes: este objeto no debe acabar en un registro.
        override fun toString(): String = "Enmascarada(marcadores=${importes.size})"
    }

    class Rechazada(val motivo: MotivoRechazoMensaje) : ResultadoExtraccion {
        override fun toString(): String = "Rechazada($motivo)"
    }
}

/**
 * Cambia por marcadores los importes de una pregunta, **en el teléfono y antes de enviarla** (`docs/asistente-chat.md` §3).
 * Falla cerrado: lo que parezca una cifra y no sea un importe de un formato reconocido ni un número de fecha **se rechaza**;
 * nunca se envía «por si acaso».
 *
 * Formatos reconocidos: `5000`, `5,000`, `$5000`, `$5,000` y `5k` (k en minúscula, sin `$`). Importes con palabras («cinco mil»)
 * se detectan solo para rechazar la pregunta. Los números de fecha («2 meses», «el 15», «marzo de 2027») no se enmascaran.
 *
 * Un año SIN mes («en 2027», «en el 2027», «para 2027», «el año 2027», «del año 2027») solo es fecha si está cerca: desde el año en curso hasta
 * [ANIOS_ADELANTE] más, y sin «pesos» detrás. Fuera de ese rango sigue siendo un importe.
 *
 * Límite conocido: un número de uno o dos dígitos tras «el» o «día» se toma por fecha aunque el usuario lo hubiera escrito como
 * importe; no es un formato reconocido de importe y por eso no se enmascara. Lo mismo un importe escrito sin `$`, separador ni
 * «pesos» que parezca un año cercano tras «en».
 *
 * @param reloj junto con [zonaDeNegocio], solo sirve para saber cuál es el año en curso.
 */
class ExtractorDeImportes(
    private val reloj: Clock = Clock.systemUTC(),
    private val zonaDeNegocio: ZoneId = ZoneId.of("America/Mazatlan"),
) {

    fun enmascarar(mensaje: String): ResultadoExtraccion {
        if (mensaje.isBlank()) return rechazo(MotivoRechazoMensaje.MENSAJE_VACIO)
        if (mensaje.codePointCount(0, mensaje.length) > ParametrosAsistente.LONGITUD_MAXIMA_MENSAJE) {
            return rechazo(MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO)
        }
        if ('{' in mensaje || '}' in mensaje) return rechazo(MotivoRechazoMensaje.MARCADOR_EN_TEXTO)

        val plano = aPlano(mensaje)
        if (hayImporteConPalabras(plano)) return rechazo(MotivoRechazoMensaje.IMPORTE_CON_PALABRAS)

        val esFecha = BooleanArray(plano.length)
        for (patron in PATRONES_DE_FECHA) {
            for (m in patron.findAll(plano)) {
                // Solo cubre el grupo numérico: lo demás del patrón son palabras.
                val g = m.groups[1] ?: continue
                for (i in g.range) esFecha[i] = true
            }
        }
        val anioActual = Year.now(reloj.withZone(zonaDeNegocio)).value
        for (m in ANIO_SIN_MES.findAll(plano)) {
            val g = m.groups[1] ?: continue
            if (g.value.toInt() in anioActual..anioActual + ANIOS_ADELANTE) {
                for (i in g.range) esFecha[i] = true
            }
        }
        // Cifras separadas por espacio («5 000»): nunca son una fecha, sea cual sea el contexto.
        if (MILES_CON_ESPACIO.containsMatchIn(plano)) return rechazo(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO)

        val importes = LinkedHashMap<String, BigDecimal>()
        val salida = StringBuilder()
        var cursor = 0
        for (m in TOKEN_NUMERICO.findAll(plano)) {
            val rango = m.range
            if (rango.all { esFecha[it] }) continue
            if (rango.any { esFecha[it] }) return rechazo(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO)
            val importe = importeDeToken(mensaje.substring(rango.first, rango.last + 1)) ?: return rechazo(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO)
            val marcador = "{IMPORTE_${importes.size + 1}}"
            importes[marcador] = importe
            salida.append(mensaje, cursor, rango.first).append(marcador)
            cursor = rango.last + 1
        }
        salida.append(mensaje, cursor, mensaje.length)
        return ResultadoExtraccion.Enmascarada(salida.toString(), importes)
    }

    private fun rechazo(motivo: MotivoRechazoMensaje) = ResultadoExtraccion.Rechazada(motivo)

    /** El valor de un token que es exactamente un formato reconocido; `null` si no lo es. */
    private fun importeDeToken(token: String): BigDecimal? {
        val m = IMPORTE_RECONOCIDO.matchEntire(token) ?: return null
        val cuerpo = m.groupValues[2].replace(",", "")
        if (cuerpo.length > MAX_DIGITOS) return null
        val valor = BigDecimal(cuerpo)
        return if (m.groupValues[3].isEmpty()) valor else {
            // `5k` no admite `$` ni separador de miles.
            if (m.groupValues[1].isNotEmpty() || ',' in m.groupValues[2]) return null
            valor.multiply(MIL)
        }
    }

    private fun hayImporteConPalabras(plano: String): Boolean {
        val palabras = PALABRA.findAll(plano).map { it.value }.toList()
        for ((i, p) in palabras.withIndex()) {
            if (p in SIEMPRE_IMPORTE) return true
            if (p in NUMERO_EN_PALABRAS && palabras.getOrNull(i + 1) !in UNIDADES_DE_TIEMPO) return true
        }
        return false
    }

    /** Minúsculas y sin acentos, **conservando la longitud** para que los índices coincidan con el original. */
    private fun aPlano(texto: String): String = buildString(texto.length) {
        for (c in texto) {
            val d = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
            append(d[0].lowercaseChar())
        }
    }

    private companion object {
        const val MAX_DIGITOS = 15

        /**
         * El horizonte del asistente ([ParametrosAsistente.HORIZONTE_MAXIMO_MESES], 24 meses) alcanza como mucho dos años por
         * delante. Los tres de margen son para que un año algo más lejano llegue como fecha y no se calcule como dinero.
         */
        const val ANIOS_ADELANTE = ParametrosAsistente.HORIZONTE_MAXIMO_MESES / 12 + 3

        /**
         * «en 2027», «en el 2027», «para 2027», «para el 2027», «el año 2027», «del año 2027» y las mismas con «año» (texto sin
         * acentos). No si es parte de una cifra mayor o le sigue «pesos».
         */
        val ANIO_SIN_MES = Regex("""\b(?:(?:en|para)(?:\s+el)?(?:\s+ano)?|el\s+ano|del\s+ano)\s+(20\d{2})\b(?![.,]\d)(?!\s+pesos?\b)""")
        val MIL: BigDecimal = BigDecimal(1000)

        /** `$` opcional, cuerpo `[1-9]\d*` o con miles de tres en tres, y `k` opcional. */
        val IMPORTE_RECONOCIDO = Regex("""(\$?)((?:[1-9]\d*)|(?:[1-9]\d{0,2}(?:,\d{3})+))(k?)""")

        /**
         * Una cifra con todo lo que se le pega: `$`, separadores y letras. Termina siempre en dígito o letra, así un punto o una
         * coma de la frase no se toman por parte del número. Lo que no calce en [IMPORTE_RECONOCIDO] se rechaza.
         */
        val TOKEN_NUMERICO = Regex("""\$?\d(?:[\d.,]*\d)?[a-z]*""")
        val MILES_CON_ESPACIO = Regex("""\b\d{1,3}(?: \d{3})+\b""")
        val PALABRA = Regex("""[a-z]+""")

        private const val MESES = "enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre"
        val PATRONES_DE_FECHA = listOf(
            Regex("""\b(\d{1,2})\s+(?:mes|meses|dia|dias|semana|semanas|ano|anos)\b"""),
            Regex("""\b(?:dia|el)\s+(\d{1,2})\b"""),
            Regex("""\b(?:$MESES)\s+(?:del?\s+)?(20\d{2})\b"""),
            Regex("""\b(\d{4}-\d{2})\b"""),
        )

        val UNIDADES_DE_TIEMPO = setOf("mes", "meses", "dia", "dias", "semana", "semanas", "ano", "anos")

        /** Palabras que nunca son una fecha. */
        val SIEMPRE_IMPORTE = setOf(
            "mil", "millon", "millones", "cien", "ciento", "doscientos", "doscientas", "trescientos", "trescientas",
            "cuatrocientos", "cuatrocientas", "quinientos", "quinientas", "seiscientos", "seiscientas", "setecientos",
            "setecientas", "ochocientos", "ochocientas", "novecientos", "novecientas",
        )

        /** Números en palabras que sí pueden ser una fecha si les sigue una unidad de tiempo («dos meses»). */
        val NUMERO_EN_PALABRAS = setOf(
            "cero", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce", "trece",
            "catorce", "quince", "dieciseis", "diecisiete", "dieciocho", "diecinueve", "veinte", "veintiuno", "veintidos",
            "veintitres", "veinticuatro", "veinticinco", "veintiseis", "veintisiete", "veintiocho", "veintinueve", "treinta",
            "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa",
        )
    }
}
