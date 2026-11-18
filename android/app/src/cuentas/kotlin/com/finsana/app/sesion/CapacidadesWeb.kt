package com.finsana.app.sesion

/**
 * B2, SOLO variante `prueba`: el script que se inyecta al inicio de cada documento (`addDocumentStartJavaScript`, solo para el origen local) y declara
 * lo que este entorno sabe hacer. Es corto a propósito (bloquea la carga de la página hasta terminar) y de solo lectura: el objeto está congelado y la
 * propiedad de `window` no se puede reasignar ni borrar. El valor de `personalizacionPospuesta` sale del estado de la apertura al crear cada WebView.
 *
 * Sin este script (app personal, web, navegador o un WebView sin soporte) la página no tiene `finsanaCapacidades` y rige el comportamiento por defecto.
 */
object CapacidadesWeb {
    /** [extras]: capacidades adicionales de la variante (nombres simples como `exportacion`); por omisión ninguna y el script es el de siempre. */
    fun script(pospuesta: Boolean, extras: List<String> = emptyList()): String {
        require(extras.all { it.matches(Regex("[a-zA-Z]+")) })
        val mas = extras.joinToString("") { ",$it:true" }
        return "Object.defineProperty(window,'finsanaCapacidades',{value:Object.freeze({personalizacion:true,personalizacionPospuesta:$pospuesta$mas}),writable:false,configurable:false,enumerable:true});"
    }
}
