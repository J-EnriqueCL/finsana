// ANOTACIONES VACÍAS, SOLO PARA ESTA APP DE VERIFICACIÓN.
//
// El dominio del backend lleva @Service, @Component y @Transactional. Para compilar esas mismas fuentes en Android sin
// añadir Spring, aquí se declaran anotaciones con el mismo nombre y ningún comportamiento.
//
// NO prueban transacciones, bloqueos, inyección de dependencias ni ningún comportamiento de Spring: en esta app los
// servicios se construyen a mano y se llaman directamente. Lo único que se verifica es la aritmética y las reglas.

@file:Suppress("unused")

package org.springframework.stereotype

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class Service

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class Component
