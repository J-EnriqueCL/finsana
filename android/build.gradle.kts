// Misma combinación que verificacion-android (probada): AGP 9.0.0 + Gradle 9.3.0 + Kotlin 2.3.21 (la del backend y el núcleo).
//
// AGP 9 trae Kotlin integrado con una dependencia de ejecución sobre el Kotlin Gradle Plugin 2.2.10. Para usar 2.3.21 se
// declara en el classpath del buildscript raíz; `strictly` hace que la resolución FALLE si algo exige otra versión.
buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin") {
            version { strictly("2.3.21") }
        }
    }
}

plugins {
    id("com.android.application") version "9.0.0" apply false
}
