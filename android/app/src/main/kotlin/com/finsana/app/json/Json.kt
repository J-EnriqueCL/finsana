package com.finsana.app.json

import java.math.BigDecimal

/** El texto no es JSON válido (o excede los límites de forma). */
class JsonInvalido(mensaje: String) : Exception(mensaje)

/**
 * Importe o ratio de dominio: viaja como CADENA decimal plana con al menos 2 decimales ("0.00"), igual que `@Importe` en el
 * backend. Los demás números (identificadores, contadores, paginación) se escriben como números JSON.
 */
class Importe(val valor: BigDecimal)

/**
 * JSON estricto, sin dependencias (no usa org.json para poder probarse en la JVM sin dobles de Android).
 *
 * Lectura: objetos como `Map<String, Any?>` (claves repetidas = error), arreglos como `List<Any?>`, cadenas como `String`,
 * números como [BigDecimal] (exactos, sin pasar por `double`), `Boolean` y `null`. Profundidad limitada. Cualquier texto sobrante
 * es un error.
 *
 * Escritura: solo los tipos que el contrato necesita; cualquier otro tipo es un error de programación, no se adivina.
 */
object Json {

    fun leer(texto: String, profundidadMaxima: Int = 32): Any? {
        val lector = Lector(texto, profundidadMaxima)
        val valor = lector.valor(0)
        lector.espacios()
        if (!lector.fin()) throw JsonInvalido("Texto sobrante en la posición ${lector.posicion}")
        return valor
    }

    fun escribir(valor: Any?): String = StringBuilder().also { escribir(valor, it) }.toString()

    // ------------------------------------------------------------------ escritura

    private fun escribir(valor: Any?, sb: StringBuilder) {
        when (valor) {
            null -> sb.append("null")
            is Boolean -> sb.append(valor.toString())
            is String -> cadena(valor, sb)
            is Int, is Long, is Short -> sb.append(valor.toString())
            is BigDecimal -> sb.append(valor.toPlainString())
            is Importe -> cadena((if (valor.valor.scale() < 2) valor.valor.setScale(2) else valor.valor).toPlainString(), sb)
            is Enum<*> -> cadena(valor.name, sb)
            is Map<*, *> -> {
                sb.append('{')
                var primero = true
                for ((k, v) in valor) {
                    if (k !is String) throw IllegalArgumentException("Clave JSON que no es cadena: $k")
                    if (!primero) sb.append(',')
                    primero = false
                    cadena(k, sb)
                    sb.append(':')
                    escribir(v, sb)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var primero = true
                for (v in valor) {
                    if (!primero) sb.append(',')
                    primero = false
                    escribir(v, sb)
                }
                sb.append(']')
            }
            else -> throw IllegalArgumentException("Tipo no serializable a JSON: ${valor::class.java.name}")
        }
    }

    private fun cadena(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                // Controles y separadores de línea de Unicode: siempre escapados (nunca texto literal que un intérprete confunda).
                c < ' ' || c == ' ' || c == ' ' -> sb.append("\\u%04x".format(c.code))
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }

    // ------------------------------------------------------------------ lectura

    private class Lector(private val s: String, private val profundidadMaxima: Int) {
        var posicion = 0
            private set

        fun fin() = posicion >= s.length

        fun espacios() {
            while (posicion < s.length && (s[posicion] == ' ' || s[posicion] == '\n' || s[posicion] == '\r' || s[posicion] == '\t')) posicion++
        }

        fun valor(profundidad: Int): Any? {
            if (profundidad > profundidadMaxima) throw JsonInvalido("Profundidad máxima excedida")
            espacios()
            if (fin()) throw JsonInvalido("Fin inesperado")
            return when (val c = s[posicion]) {
                '{' -> objeto(profundidad)
                '[' -> arreglo(profundidad)
                '"' -> cadena()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c in '0'..'9') numero() else throw JsonInvalido("Carácter inesperado '$c' en la posición $posicion")
            }
        }

        private fun literal(texto: String, valor: Any?): Any? {
            if (!s.startsWith(texto, posicion)) throw JsonInvalido("Literal inválido en la posición $posicion")
            posicion += texto.length
            return valor
        }

        private fun objeto(profundidad: Int): Map<String, Any?> {
            posicion++ // {
            val campos = LinkedHashMap<String, Any?>()
            espacios()
            if (peek() == '}') { posicion++; return campos }
            while (true) {
                espacios()
                if (peek() != '"') throw JsonInvalido("Se esperaba una clave en la posición $posicion")
                val clave = cadena()
                if (clave in campos) throw JsonInvalido("Clave repetida '$clave'")
                espacios()
                if (peek() != ':') throw JsonInvalido("Se esperaba ':' en la posición $posicion")
                posicion++
                campos[clave] = valor(profundidad + 1)
                espacios()
                when (peek()) {
                    ',' -> posicion++
                    '}' -> { posicion++; return campos }
                    else -> throw JsonInvalido("Se esperaba ',' o '}' en la posición $posicion")
                }
            }
        }

        private fun arreglo(profundidad: Int): List<Any?> {
            posicion++ // [
            val elementos = ArrayList<Any?>()
            espacios()
            if (peek() == ']') { posicion++; return elementos }
            while (true) {
                elementos += valor(profundidad + 1)
                espacios()
                when (peek()) {
                    ',' -> posicion++
                    ']' -> { posicion++; return elementos }
                    else -> throw JsonInvalido("Se esperaba ',' o ']' en la posición $posicion")
                }
            }
        }

        private fun peek(): Char = if (posicion < s.length) s[posicion] else throw JsonInvalido("Fin inesperado")

        private fun cadena(): String {
            posicion++ // "
            val sb = StringBuilder()
            while (true) {
                if (posicion >= s.length) throw JsonInvalido("Cadena sin cerrar")
                val c = s[posicion++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (posicion >= s.length) throw JsonInvalido("Escape incompleto")
                        when (val e = s[posicion++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000c')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (posicion + 4 > s.length) throw JsonInvalido("Escape \\u incompleto")
                                val hex = s.substring(posicion, posicion + 4)
                                if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) throw JsonInvalido("Escape \\u inválido")
                                sb.append(hex.toInt(16).toChar())
                                posicion += 4
                            }
                            else -> throw JsonInvalido("Escape inválido '\\$e'")
                        }
                    }
                    c < ' ' -> throw JsonInvalido("Carácter de control sin escapar en la cadena")
                    else -> sb.append(c)
                }
            }
        }

        private fun numero(): BigDecimal {
            val inicio = posicion
            if (s[posicion] == '-') posicion++
            if (posicion >= s.length) throw JsonInvalido("Número incompleto")
            if (s[posicion] == '0') {
                posicion++
            } else if (s[posicion] in '1'..'9') {
                while (posicion < s.length && s[posicion] in '0'..'9') posicion++
            } else {
                throw JsonInvalido("Número inválido en la posición $inicio")
            }
            if (posicion < s.length && s[posicion] == '.') {
                posicion++
                val d = posicion
                while (posicion < s.length && s[posicion] in '0'..'9') posicion++
                if (posicion == d) throw JsonInvalido("Número inválido: falta la parte decimal")
            }
            // El contrato no usa notación científica (los importes viajan como cadenas). Se rechaza: un exponente enorme sería
            // un número válido para BigDecimal que agotaría memoria al operar con él.
            if (posicion < s.length && (s[posicion] == 'e' || s[posicion] == 'E')) {
                throw JsonInvalido("Notación científica no admitida")
            }
            val texto = s.substring(inicio, posicion)
            if (texto.length > 64) throw JsonInvalido("Número demasiado largo")
            return try {
                BigDecimal(texto)
            } catch (e: NumberFormatException) {
                throw JsonInvalido("Número inválido")
            }
        }
    }
}
