package com.finsana.shared.domain

/**
 * Límite transaccional que declara el dominio y que implementa cada plataforma.
 *
 * Los servicios del núcleo envuelven el cuerpo COMPLETO de cada operación pública en [escritura] o [lectura], con el
 * identificador de la operación (`"<clase calificada>.<método>"`, el mismo nombre que usaba `@Transactional`).
 *
 * Contrato (el que tenía el backend con `@Transactional`, caracterizado en `docs/ESTADO.md` §12):
 * - **Sin transacción en curso**, se abre una nueva y se confirma al terminar el bloque.
 * - **Con transacción en curso**, el bloque se une a ella: no abre otra, no confirma por su cuenta y su modo
 *   (lectura o escritura) no cambia el de la transacción en curso.
 * - **Excepción no comprobada** (`RuntimeException` o `Error`): se revierte. Si se estaba unido a una transacción en
 *   curso, esta queda marcada para revertirse aunque quien la abrió capture la excepción.
 * - **Cualquier otra excepción** (comprobada): se intenta confirmar. En ambos casos se relanza la MISMA instancia, sin
 *   envolverla.
 * - Aislamiento: el predeterminado de la plataforma. Sin tiempo límite.
 *
 * El dominio no captura excepciones dentro de estos bloques.
 *
 * **Limitación del backend, NO parte del contrato:** con Spring/Hibernate, una escritura que se une a una transacción en
 * curso de solo lectura falla si es un INSERT o un DELETE, pero una modificación de una entidad ya cargada se descarta sin
 * error (caracterizado como H5). Otras implementaciones no deben copiar ese comportamiento.
 */
interface Transacciones {

    fun <T> escritura(operacion: String, bloque: () -> T): T

    fun <T> lectura(operacion: String, bloque: () -> T): T
}
