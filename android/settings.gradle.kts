// App personal FinSana para Android. Proyecto propio (wrapper propio); no forma parte del backend ni de verificacion-android.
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

rootProject.name = "finsana-android"
include(":app")

// Núcleo compartido (Kotlin puro, sin Spring), el MISMO que consume el backend.
includeBuild("../nucleo")
