// ANOTACIÓN VACÍA, SOLO PARA ESTA APP DE VERIFICACIÓN (ver org/springframework/AnotacionesVacias.kt).
// No abre transacciones ni toma bloqueos: el atributo readOnly existe solo para que compile el dominio del backend.

package org.springframework.transaction.annotation

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class Transactional(val readOnly: Boolean = false)
