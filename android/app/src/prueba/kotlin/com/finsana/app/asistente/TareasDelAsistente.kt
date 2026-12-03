package com.finsana.app.asistente

import com.finsana.finanzas.domain.ResultadoExtraccion
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * ETAPA 4 (bloque 4.3), SOLO variante `prueba`: las consultas al proxy como TAREAS ASÍNCRONAS, para que la llamada de red (hasta unos 25 s, hasta ~50 s
 * con renovación de sesión) nunca bloquee el hilo de datos. Reparte los pasos de [PasosDeConsulta] entre dos hilos:
 *
 *   hilo de DATOS: [iniciar] → [PasosDeConsulta.preparar]            (extrae importes; un mensaje rechazado se responde ya, sin tarea)
 *   hilo de RED:   [PasosDeConsulta.consultarProxy]                    (la única llamada que bloquea; no toca la base)
 *   hilo de DATOS: [consultar] → [PasosDeConsulta.completar]          (herramientas: leen la base; solo el hilo de datos puede)
 *
 * Reglas (todas con prueba):
 *  - **Una sola consulta en la red por cuenta**: otra mientras tanto es [Inicio.Ocupado].
 *  - **Descarte**: una respuesta del proxy que llega con la cuenta cerrada ([vigente] = `false`) o con otra generación de sesión se DESCARTA sin ejecutar
 *    [PasosDeConsulta.completar]. Se comprueba al llegar y otra vez al consultar.
 *  - Hasta [maximo] tareas por cuenta; caducan a los [duracion]; el identificador es un UUID aleatorio; todo se descarta con [descartarTodo].
 *  - Una tarea terminada solo conserva el resultado: se suelta la extracción (con los importes reales) y la respuesta del proxy.
 *  - Sin red hay un error de ejecutor ocupado → respuesta local de «servicio no disponible», sin dejar la tarea colgada.
 *
 * Vive en memoria. No registra nada. [iniciar], [consultar] y [descartarTodo] se llaman desde el hilo de datos (las rutas del puente).
 */
class TareasDelAsistente(
    private val pasos: PasosDeConsulta,
    private val redes: Executor,
    private val reloj: Clock,
    private val vigente: () -> Boolean,
    private val generacion: () -> Long,
    private val nuevoId: () -> String = { UUID.randomUUID().toString() },
    private val maximo: Int = MAXIMO_POR_OMISION,
    private val duracion: Duration = DURACION_POR_OMISION,
) {
    /** Lo que devuelve [iniciar]. */
    sealed interface Inicio {
        /** Ya hay respuesta (mensaje rechazado en el teléfono, o el ejecutor de red está ocupado): no hay tarea. */
        class Lista(val resultado: ResultadoDeConsulta) : Inicio

        /** La consulta salió a la red: se pregunta por ella con [tarea]. */
        class EnCurso(val tarea: String) : Inicio

        /** Ya hay una consulta en la red. */
        data object Ocupado : Inicio
    }

    /** Lo que devuelve [consultar]. */
    sealed interface Estado {
        /** No existe, caducó, es de otra generación de sesión o se descartó. */
        data object NoExiste : Estado

        data object Pendiente : Estado

        class Lista(val resultado: ResultadoDeConsulta) : Estado
    }

    private sealed interface Fase {
        data object EnLaRed : Fase

        class Recibida(val respuesta: RespuestaDelProxy) : Fase

        class Terminada(val resultado: ResultadoDeConsulta) : Fase
    }

    private class Tarea(val id: String, val generacion: Long, val creadaEn: Instant, var extraccion: ResultadoExtraccion.Enmascarada?) {
        var fase: Fase = Fase.EnLaRed
    }

    private val candado = Any()

    /** Por orden de creación: la primera es la más antigua. */
    private val tareas = LinkedHashMap<String, Tarea>()

    /** Hilo de datos. */
    fun iniciar(texto: String): Inicio {
        val extraccion = when (val p = pasos.preparar(texto)) {
            is Preparacion.Local -> return Inicio.Lista(p.resultado)
            is Preparacion.AlProxy -> p.extraccion
        }
        val tarea: Tarea
        synchronized(candado) {
            purgar()
            if (tareas.values.any { it.fase is Fase.EnLaRed }) return Inicio.Ocupado
            tarea = Tarea(nuevoId(), generacion(), reloj.instant(), extraccion)
            tareas[tarea.id] = tarea
            while (tareas.size > maximo) tareas.remove(tareas.keys.first())
        }
        try {
            redes.execute { enLaRed(tarea, extraccion) }
        } catch (e: RejectedExecutionException) {
            synchronized(candado) { tareas.remove(tarea.id) }
            return Inicio.Lista(pasos.completar(extraccion, RespuestaDelProxy.ServicioNoDisponible("EJECUTOR_OCUPADO")))
        }
        return Inicio.EnCurso(tarea.id)
    }

    /** Hilo de RED. */
    private fun enLaRed(tarea: Tarea, extraccion: ResultadoExtraccion.Enmascarada) {
        val respuesta = try {
            pasos.consultarProxy(extraccion)
        } catch (e: Exception) {
            RespuestaDelProxy.ServicioNoDisponible("CLIENTE_ERROR")
        }
        synchronized(candado) {
            if (tareas[tarea.id] !== tarea) return // ya descartada (cuenta cerrada, caducada o vaciada)
            if (!vigente() || tarea.generacion != generacion()) {
                tareas.remove(tarea.id) // llega tarde: se descarta SIN completar
                return
            }
            tarea.fase = Fase.Recibida(respuesta)
        }
    }

    /** Hilo de datos. Si la respuesta del proxy ya llegó, [PasosDeConsulta.completar] se ejecuta AQUÍ, una sola vez. */
    fun consultar(id: String): Estado {
        val tarea: Tarea
        val respuesta: RespuestaDelProxy
        val extraccion: ResultadoExtraccion.Enmascarada
        synchronized(candado) {
            purgar()
            val t = tareas[id] ?: return Estado.NoExiste
            if (!vigente() || t.generacion != generacion()) {
                tareas.remove(id)
                return Estado.NoExiste
            }
            when (val f = t.fase) {
                Fase.EnLaRed -> return Estado.Pendiente
                is Fase.Terminada -> return Estado.Lista(f.resultado)
                is Fase.Recibida -> {
                    tarea = t
                    respuesta = f.respuesta
                    extraccion = checkNotNull(t.extraccion)
                }
            }
        }
        val resultado = try {
            pasos.completar(extraccion, respuesta)
        } catch (e: Exception) {
            synchronized(candado) { tareas.remove(id) }
            throw e
        }
        synchronized(candado) {
            if (tareas[id] === tarea) {
                tarea.fase = Fase.Terminada(resultado)
                tarea.extraccion = null // los importes reales no se quedan en memoria
            }
        }
        return Estado.Lista(resultado)
    }

    /** Al cerrar la cuenta: todo se descarta; lo que llegue después de la red se ignora. */
    fun descartarTodo() {
        synchronized(candado) { tareas.clear() }
    }

    /** Dentro del candado. */
    private fun purgar() {
        val ahora = reloj.instant()
        tareas.values.removeAll { !ahora.isBefore(it.creadaEn.plus(duracion)) }
    }

    companion object {
        const val MAXIMO_POR_OMISION = 20
        val DURACION_POR_OMISION: Duration = Duration.ofMinutes(10)
    }
}
