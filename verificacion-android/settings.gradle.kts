// Proyecto AISLADO de verificación en Android (etapa 2 de la evaluación offline). No forma parte del backend ni lo
// incluye: tiene su propio wrapper (Gradle 9.3.0) y no modifica nada fuera de esta carpeta.
pluginManagement {
    repositories {
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "finsana-verificacion-android"
include(":app")

// Núcleo compartido (Kotlin puro, sin Spring), el MISMO que consume el backend: la dependencia
// com.finsana:finsana-nucleo:0.1.0-SNAPSHOT se sustituye por el proyecto incluido. La app NO copia fuentes del dominio.
includeBuild("../nucleo")
