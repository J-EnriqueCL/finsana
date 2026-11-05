import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Núcleo compartido entre el backend (JDK 25) y la futura app Android (minSdk 26).
// - Sin Spring, JPA ni otras dependencias: solo la biblioteca estándar de Kotlin.
// - Bytecode Java 17 (versión 61) y API de JDK limitada a la 17 (-Xjdk-release), consumible por Android/D8.
// - Kotlin 2.3.21, la misma versión que el backend.
plugins {
    kotlin("jvm") version "2.3.21"
}

group = "com.finsana"
version = "0.1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}
