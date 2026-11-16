import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import java.util.Properties

plugins {
    id("com.android.application")
}

// ---------------------------------------------------------------- versiones exigidas (las mismas que verificacion-android)

val kotlinExigido = "2.3.21"
val kotlinResuelto: String = project.getKotlinPluginVersion()
check(kotlinResuelto == kotlinExigido) {
    "Kotlin Gradle Plugin resuelto = $kotlinResuelto; esta app exige exactamente $kotlinExigido"
}

android {
    namespace = "com.finsana.app"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.finsana.app"
        minSdk = 26 // java.time (YearMonth, Instant, Clock...) existe desde Android 8.0 (API 26)
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-personal"
    }

    // Firma de la versión release. Si existe android/firma.properties (FUERA de Git; ver android/FIRMA.md) se firma con esa clave propia
    // y estable; si no, con la clave de depuración local, SOLO para desarrollo y pruebas: esa clave se regenera en otra PC y no está
    // respaldada. Cambiar de clave después obliga a desinstalar la app (Android no actualiza entre firmas distintas) y se pierden los
    // datos locales: por eso hay que EXPORTAR UN RESPALDO antes de cambiar de clave.
    val firmaPropia = Properties().apply {
        val f = rootProject.file("firma.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val usaClavePropia = firmaPropia.getProperty("storeFile") != null
    if (usaClavePropia) {
        signingConfigs {
            create("release") {
                storeFile = file(firmaPropia.getProperty("storeFile"))
                storePassword = firmaPropia.getProperty("storePassword")
                keyAlias = firmaPropia.getProperty("keyAlias")
                keyPassword = firmaPropia.getProperty("keyPassword")
            }
        }
    } else {
        logger.warn("AVISO: la versión release se firma con la clave de DEPURACIÓN (provisional). Ver android/FIRMA.md para usar una clave propia.")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (usaClavePropia) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // El núcleo compartido (includeBuild ../nucleo en settings.gradle.kts): reglas financieras y motor difuso.
    implementation("com.finsana:finsana-nucleo:0.1.0-SNAPSHOT")

    // Única dependencia de AndroidX. Justificación: WebViewAssetLoader (servir el frontend desde assets en un origen https
    // propio, sin file:// ni servidor) y WebViewCompat.addWebMessageListener (mensajería asíncrona con origen restringido,
    // sin exponer objetos Java a cualquier página). 1.17.1: última versión estable con parche de la serie 1.17; exige
    // compileSdk 33 y AGP 7.2, compatibles con esta combinación (AGP 9.0.0, compileSdk 36.1, minSdk 26).
    implementation("androidx.webkit:webkit:1.17.1")

    // Pruebas unitarias en la JVM de la lógica sin Android (validación del puente, JSON, router). JUnit 4 es el ejecutor
    // que AGP usa por defecto.
    testImplementation("junit:junit:4.13.2")
}

// ---------------------------------------------------------------- FCL del motor difuso (una sola fuente)
// El archivo de reglas vive SOLO en el backend (`finsana.fcl`); aquí se copia sin modificar a los assets del build, para que la app y
// el backend evalúen exactamente las mismas reglas. La app calcula su huella SHA-256 al arrancar y la guarda con cada análisis.
abstract class CopiarFcl : DefaultTask() {
    @get:InputFile
    abstract val origen: RegularFileProperty

    @get:OutputDirectory
    abstract val destino: DirectoryProperty

    @TaskAction
    fun copiar() {
        val carpeta = destino.get().asFile.resolve("fcl")
        carpeta.mkdirs()
        origen.get().asFile.copyTo(carpeta.resolve("finsana.fcl"), overwrite = true)
    }
}

val copiarFcl = tasks.register<CopiarFcl>("copiarFcl") {
    origen.set(rootProject.layout.projectDirectory.file("../backend/src/main/resources/fuzzy/finsana.fcl"))
    destino.set(layout.buildDirectory.dir("generated/fcl"))
}

androidComponents {
    onVariants { variante -> variante.sources.assets?.addGeneratedSourceDirectory(copiarFcl, CopiarFcl::destino) }
}
