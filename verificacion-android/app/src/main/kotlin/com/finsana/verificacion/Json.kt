package com.finsana.verificacion

/**
 * Lector JSON mínimo y estricto, sin dependencias. Los números se conservan como el TEXTO literal del archivo: la
 * conversión a `double` la hace explícitamente [JNum.double] con `java.lang.Double.parseDouble` de Android, para que el
 * paso de texto a binario forme parte de lo que se verifica y no quede oculto en una librería.
 */
sealed interface J

class JObj(val campos: Map<String, J>) : J {
    operator fun get(clave: String): J = campos[clave] ?: throw IllegalArgumentException("Falta el campo '$clave'")
    fun opcional(clave: String): J? = campos[clave]
}

class JArr(val elementos: List<J>) : J

class JStr(val valor: String) : J

class JNum(val literal: String) : J {
    fun double(): Double = java.lang.Double.parseDouble(literal)
    fun int(): Int = literal.toInt()
}

class JBool(val valor: Boolean) : J

data object JNull : J

fun J.obj(): JObj = this as? JObj ?: throw IllegalArgumentException("Se esperaba objeto")
fun J.arr(): List<J> = (this as? JArr ?: throw IllegalArgumentException("Se esperaba arreglo")).elementos
fun J.str(): String = (this as? JStr ?: throw IllegalArgumentException("Se esperaba cadena")).valor
fun J.num(): JNum = this as? JNum ?: throw IllegalArgumentException("Se esperaba número")
fun J.strONulo(): String? = if (this is JNull) null else str()

class LectorJson(private val s: String) {
    private var i = 0

    fun leer(): J {
        val v = valor()
        espacios()
        if (i != s.length) error("Texto sobrante en la posición $i")
        return v
    }

    private fun valor(): J {
        espacios()
        if (i >= s.length) error("Fin inesperado")
        return when (val c = s[i]) {
            '{' -> objeto()
            '[' -> arreglo()
            '"' -> JStr(cadena())
            't' -> literal("true", JBool(true))
            'f' -> literal("false", JBool(false))
            'n' -> literal("null", JNull)
            else -> if (c == '-' || c in '0'..'9') numero() else error("Carácter inesperado '$c' en $i")
        }
    }

    private fun objeto(): JObj {
        i++
        val campos = LinkedHashMap<String, J>()
        espacios()
        if (s[i] == '}') { i++; return JObj(campos) }
        while (true) {
            espacios()
            if (s[i] != '"') error("Se esperaba clave en $i")
            val clave = cadena()
            espacios()
            esperar(':')
            if (campos.put(clave, valor()) != null) error("Clave repetida '$clave'")
            espacios()
            when (s[i++]) {
                ',' -> continue
                '}' -> return JObj(campos)
                else -> error("Se esperaba ',' o '}' en ${i - 1}")
            }
        }
    }

    private fun arreglo(): JArr {
        i++
        val elementos = ArrayList<J>()
        espacios()
        if (s[i] == ']') { i++; return JArr(elementos) }
        while (true) {
            elementos += valor()
            espacios()
            when (s[i++]) {
                ',' -> continue
                ']' -> return JArr(elementos)
                else -> error("Se esperaba ',' o ']' en ${i - 1}")
            }
        }
    }

    private fun cadena(): String {
        i++ // comilla inicial
        val sb = StringBuilder()
        while (true) {
            val c = s[i++]
            when {
                c == '"' -> return sb.toString()
                c == '\\' -> when (val e = s[i++]) {
                    '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                    'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                    'r' -> sb.append('\r'); 't' -> sb.append('\t')
                    'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                    else -> error("Escape inválido '\\$e'")
                }
                c < ' ' -> error("Carácter de control en cadena en ${i - 1}")
                else -> sb.append(c)
            }
        }
    }

    private fun numero(): JNum {
        val inicio = i
        if (s[i] == '-') i++
        while (i < s.length && (s[i] in '0'..'9' || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
        return JNum(s.substring(inicio, i))
    }

    private fun literal(texto: String, v: J): J {
        if (!s.startsWith(texto, i)) error("Literal inválido en $i")
        i += texto.length
        return v
    }

    private fun esperar(c: Char) {
        if (s[i] != c) error("Se esperaba '$c' en $i")
        i++
    }

    private fun espacios() {
        while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
    }

    private fun error(mensaje: String): Nothing = throw IllegalArgumentException("JSON: $mensaje")
}
