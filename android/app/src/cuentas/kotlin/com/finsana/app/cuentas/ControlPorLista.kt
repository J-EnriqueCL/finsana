package com.finsana.app.cuentas

import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.Solicitud

/*
 * Controles de acceso RESTRICTIVOS genéricos de las variantes con cuentas (`prueba` y `comercial`). Son la única autoridad nativa sobre las rutas; lo
 * que la interfaz muestre u oculte es comodidad, no autorización. La LISTA de rutas permitidas es de cada variante.
 */

/** Deniega TODO. Es el control del singleton `Composicion.servicios` (el de `finsana.db`) en estas variantes: esa base no se sirve nunca. */
object ControlDenegarTodo : ControlAcceso {
    override fun permite(solicitud: Solicitud): Boolean = false
}

/**
 * Permite una solicitud solo si su método y su ruta coinciden EXACTAMENTE con una plantilla de la lista (los segmentos `{nombre}` admiten
 * cualquier texto sin `/`, igual que el router). Sin prefijos ni comodines: lo que no está en la lista se deniega. Cualquier excepción la trata
 * `ApiLocal` como denegación.
 */
class ControlPorLista(permitidas: List<Pair<String, String>>) : ControlAcceso {
    private val patrones: List<Pair<String, Regex>> = permitidas.map { (metodo, plantilla) -> metodo to patronDe(plantilla) }

    override fun permite(solicitud: Solicitud): Boolean = patrones.any { (metodo, patron) -> metodo == solicitud.metodo && patron.matches(solicitud.ruta) }

    companion object {
        /** El mismo patrón que construye `Ruta` (llaves siempre escapadas por ICU). */
        fun patronDe(plantilla: String): Regex = Regex("^" + plantilla.replace(Regex("\\{\\w+\\}"), "([^/]+)") + "$")
    }
}
