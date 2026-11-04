package com.finsana.difuso.infrastructure

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.difuso.domain.ReglaActivada
import com.finsana.difuso.domain.ResultadoDifuso
import net.sourceforge.jFuzzyLogic.FIS
import net.sourceforge.jFuzzyLogic.FunctionBlock
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Implementación de [MotorDifusoService] con jFuzzyLogic y el archivo FCL `fuzzy/finsana.fcl`.
 *
 * **Estrategia de concurrencia:** el FCL se parsea una sola vez al construir el adaptador y se
 * conserva un único [FIS]. Un `FIS` es mutable y no es thread-safe (las entradas, las reglas
 * activadas y los resultados viven en el propio objeto), por lo que **todo** el ciclo
 * "asignar entradas -> evaluar -> leer salidas y traza" se ejecuta bajo un mismo lock y los resultados se
 * copian a un [ResultadoDifuso] inmutable antes de soltarlo. El `FIS` es privado y nunca se expone.
 * Se eligió sincronizar en lugar de crear un `FIS` por evaluación porque esto último obligaría a
 * volver a parsear el FCL en cada llamada; la evaluación dura microsegundos, así que el lock no es
 * un cuello de botella a la escala de este sistema.
 *
 * **Traza:** los grados de activación se leen de `Rule.getDegreeOfSupport()` bajo ese mismo lock. Se contrastaron
 * con un cálculo independiente (ver docs/ESTADO.md); son intensidades de activación, no probabilidades.
 */
@Component
class JFuzzyMotorDifusoAdapter(
    @Value("\${finsana.difuso.fcl:$RECURSO_FCL_POR_DEFECTO}") recursoFcl: String,
) : MotorDifusoService {

    private val bytesFcl: ByteArray = leerBytes(recursoFcl)
    override val huellaModelo: String = sha256Hex(bytesFcl)
    private val fis: FIS = cargarFis(recursoFcl, bytesFcl)
    private val lock = ReentrantLock()

    override fun evaluar(entrada: EntradaDifusa): ResultadoDifuso {
        // Recorte ANTES de tocar el FCL: jFuzzyLogic no recorta por sí mismo.
        val evaluada = entrada.recortada()

        val lectura = lock.withLock {
            try {
                fis.setVariable(ENTRADA_TASA_AHORRO, evaluada.tasaExcedente)
                fis.setVariable(ENTRADA_DEUDA_INGRESO, evaluada.cargaDeuda)
                fis.setVariable(ENTRADA_MESES_EMERGENCIA, evaluada.coberturaEmergencia)
                fis.evaluate()
                val bloque = fis.getFunctionBlock(NOMBRE_BLOQUE)
                Lectura(
                    salud = fis.getVariable(SALIDA_SALUD).value,
                    riesgo = fis.getVariable(SALIDA_RIESGO).value,
                    reglas = reglasActivadas(bloque),
                    gradoTotalPorBloque = gradoTotalPorBloque(bloque),
                )
            } catch (e: MotorDifusoException) {
                throw e
            } catch (e: RuntimeException) {
                throw MotorDifusoException("Falló la evaluación del FCL con entrada $evaluada", e)
            }
        }

        // Si algún bloque no activó ninguna regla, la salida sería el DEFAULT del FCL (0): no es un resultado.
        val sinActivacion = lectura.gradoTotalPorBloque.filterValues { it <= 0.0 }.keys
        if (sinActivacion.isNotEmpty()) {
            throw MotorDifusoException(
                "Ninguna regla del bloque ${sinActivacion.joinToString()} se activó para la entrada $evaluada; " +
                    "el valor por defecto del FCL no es un resultado válido",
            )
        }
        if (!lectura.salud.isFinite() || !lectura.riesgo.isFinite()) {
            throw MotorDifusoException(
                "El FCL devolvió un valor no finito (salud=${lectura.salud}, riesgo=${lectura.riesgo}) para la entrada $evaluada",
            )
        }
        return ResultadoDifuso(
            saludFinanciera = lectura.salud,
            riesgoFinanciero = lectura.riesgo,
            entradaOriginal = entrada,
            entradaEvaluada = evaluada,
            reglasActivadas = lectura.reglas,
        )
    }

    private class Lectura(
        val salud: Double,
        val riesgo: Double,
        val reglas: List<ReglaActivada>,
        val gradoTotalPorBloque: Map<String, Double>,
    )

    private fun reglasActivadas(bloque: FunctionBlock): List<ReglaActivada> =
        bloque.ruleBlocks.entries.sortedBy { it.key }.flatMap { (nombre, rb) ->
            rb.rules.mapNotNull { regla ->
                val numero = regla.name.toIntOrNull()
                    ?: throw MotorDifusoException("La regla '${regla.name}' del bloque '$nombre' no tiene un número identificable")
                regla.degreeOfSupport.takeIf { it > 0.0 }?.let { ReglaActivada(nombre, numero, it) }
            }
        }.sortedWith(compareBy({ it.bloque }, { it.numero }))

    private fun gradoTotalPorBloque(bloque: FunctionBlock): Map<String, Double> =
        bloque.ruleBlocks.mapValues { (_, rb) -> rb.rules.sumOf { it.degreeOfSupport } }

    private fun leerBytes(recurso: String): ByteArray {
        val classPathResource = ClassPathResource(recurso)
        if (!classPathResource.exists()) {
            throw MotorDifusoException("No se encontró el archivo FCL en el classpath: $recurso")
        }
        return classPathResource.inputStream.use { it.readBytes() }
    }

    private fun cargarFis(recurso: String, bytes: ByteArray): FIS {
        // FIS.load devuelve null (y escribe en stderr) cuando el FCL tiene errores de sintaxis.
        val fis = FIS.load(ByteArrayInputStream(bytes), false)
            ?: throw MotorDifusoException("jFuzzyLogic no pudo interpretar el FCL '$recurso' (ver errores de sintaxis)")

        val bloque = fis.getFunctionBlock(NOMBRE_BLOQUE)
            ?: throw MotorDifusoException("El FCL '$recurso' no define el FUNCTION_BLOCK '$NOMBRE_BLOQUE'")
        val requeridas = listOf(
            ENTRADA_TASA_AHORRO, ENTRADA_DEUDA_INGRESO, ENTRADA_MESES_EMERGENCIA, SALIDA_SALUD, SALIDA_RIESGO,
        )
        val faltantes = requeridas.filter { bloque.getVariable(it) == null }
        if (faltantes.isNotEmpty()) {
            throw MotorDifusoException("El FCL '$recurso' no define las variables requeridas: $faltantes")
        }
        return fis
    }

    companion object {
        const val RECURSO_FCL_POR_DEFECTO = "fuzzy/finsana.fcl"
        const val NOMBRE_BLOQUE = "finsana"

        // Nombres de variable del FCL (no se renombran). Significado: tasa de excedente, carga comprometida
        // de deuda y cobertura de emergencia, respectivamente.
        const val ENTRADA_TASA_AHORRO = "tasa_ahorro"
        const val ENTRADA_DEUDA_INGRESO = "deuda_ingreso"
        const val ENTRADA_MESES_EMERGENCIA = "meses_emergencia"
        const val SALIDA_SALUD = "salud_financiera"
        const val SALIDA_RIESGO = "riesgo_financiero"

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
