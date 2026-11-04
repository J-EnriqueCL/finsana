package com.finsana.finanzas.api

import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import com.finsana.finanzas.domain.TipoMovimiento
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class CategoriaResponse(val codigo: CategoriaMovimiento, val tipo: TipoMovimiento, val esencial: Boolean)

/** Catálogos fijos, para que el cliente no los duplique. */
data class CatalogoResponse(
    val tiposMovimiento: List<TipoMovimiento>,
    val categorias: List<CategoriaResponse>,
    val tiposActivo: List<TipoActivo>,
    val tiposDeuda: List<TipoDeuda>,
)

@RestController
@RequestMapping("/api/v1/categorias")
class CatalogoController {

    /**
     * `esencial` es una aproximación del MVP: sirve para estimar el gasto de referencia de emergencia y no se
     * pide al usuario al capturar. Los pagos de deuda no tienen categorías.
     */
    @GetMapping
    fun catalogo() = CatalogoResponse(
        tiposMovimiento = TipoMovimiento.entries,
        categorias = CategoriaMovimiento.entries.map { CategoriaResponse(it, it.tipo, it.esencial) },
        tiposActivo = TipoActivo.entries,
        tiposDeuda = TipoDeuda.entries,
    )
}
