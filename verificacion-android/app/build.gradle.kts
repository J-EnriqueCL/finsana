import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion

plugins {
    id("com.android.application")
}

// ---------------------------------------------------------------- versiones exigidas

val kotlinExigido = "2.3.21"
val kotlinResuelto: String = project.getKotlinPluginVersion()
check(kotlinResuelto == kotlinExigido) {
    "Kotlin Gradle Plugin resuelto = $kotlinResuelto; esta verificación exige exactamente $kotlinExigido"
}

val ID_APLICACION = "com.finsana.verificacion.vectores" // exclusivo de esta prueba; no es el de la futura app FinSana
val MIN_SDK = 26 // REQUISITO PROVISIONAL de esta prueba: java.time (YearMonth, Instant...) existe desde Android 8.0 (API 26)
val TARGET_SDK = 36
val BUILD_TOOLS = "36.0.0"

android {
    namespace = ID_APLICACION
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }
    buildToolsVersion = BUILD_TOOLS

    defaultConfig {
        applicationId = ID_APLICACION
        minSdk = MIN_SDK
        targetSdk = TARGET_SDK
        versionCode = 1
        versionName = "1-vectores-v1"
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

// ---------------------------------------------------------------- entradas copiadas sin modificar

/**
 * Copia SIN MODIFICAR las fuentes del dominio del backend, el motor de referencia, el FCL y los vectores dorados a
 * `build/generated/verificacion`, y escribe `construccion.json` con sus SHA-256 y las versiones de compilación resueltas.
 * Las rutas que se registran son relativas a la raíz del repositorio (ninguna ruta local entra en el APK).
 */
abstract class PrepararEntradas : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fuentesKotlin: ConfigurableFileCollection

    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val vectores: ConfigurableFileCollection

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fcl: RegularFileProperty

    @get:Input abstract val raizRepositorio: Property<String>
    @get:Input abstract val datosConstruccion: MapProperty<String, String>

    @get:OutputDirectory abstract val fuentes: DirectoryProperty
    @get:OutputDirectory abstract val activos: DirectoryProperty

    @TaskAction
    fun preparar() {
        val raiz = File(raizRepositorio.get())
        val dirFuentes = fuentes.get().asFile.apply { deleteRecursively(); mkdirs() }
        val dirActivos = activos.get().asFile.apply { deleteRecursively(); mkdirs() }
        fun relativa(f: File) = f.relativeTo(raiz).invariantSeparatorsPath
        fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
        fun s(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

        val registroFuentes = fuentesKotlin.files.sortedBy { relativa(it) }.map { f ->
            // Misma ruta relativa y mismo nombre de archivo que en el repositorio (los nombres de las clases de nivel
            // superior de Kotlin, p. ej. CalculoKt, dependen del nombre del archivo).
            f.copyTo(File(dirFuentes, relativa(f)), overwrite = true)
            "{\"ruta\":${s(relativa(f))},\"sha256\":${s(sha(f))}}"
        }
        val registroVectores = vectores.files.sortedBy { it.name }.map { f ->
            f.copyTo(File(dirActivos, "vectores/v1/${f.name}"), overwrite = true)
            "{\"ruta\":${s(relativa(f))},\"sha256\":${s(sha(f))}}"
        }
        val archivoFcl = fcl.get().asFile
        archivoFcl.copyTo(File(dirActivos, "fcl/finsana.fcl"), overwrite = true)

        val datos = datosConstruccion.get().entries.sortedBy { it.key }.joinToString(",\n") { "  ${s(it.key)}:${s(it.value)}" }
        File(dirActivos, "construccion.json").writeText(
            "{\n$datos,\n  \"fcl\":{\"ruta\":${s(relativa(archivoFcl))},\"sha256\":${s(sha(archivoFcl))}},\n" +
                "  \"fuentes\":[\n    ${registroFuentes.joinToString(",\n    ")}\n  ],\n" +
                "  \"vectores\":[\n    ${registroVectores.joinToString(",\n    ")}\n  ]\n}\n",
            Charsets.UTF_8,
        )
    }
}

val repositorio: File = rootDir.parentFile
val dominioBackend = repositorio.resolve("backend/src/main/kotlin/com/finsana")

val prepararEntradas = tasks.register<PrepararEntradas>("prepararEntradasVerificacion") {
    fuentesKotlin.from(
        fileTree(dominioBackend) { include("finanzas/domain/*.kt", "difuso/domain/*.kt", "shared/domain/*.kt") },
        repositorio.resolve("backend/src/test/kotlin/com/finsana/referencia/MotorDifusoReferencia.kt"),
    )
    vectores.from(fileTree(repositorio.resolve("referencia/vectores-dorados/v1")) { include("*.json") })
    fcl.set(repositorio.resolve("backend/src/main/resources/fuzzy/finsana.fcl"))
    raizRepositorio.set(repositorio.absolutePath)
    datosConstruccion.putAll(
        mapOf(
            "applicationId" to ID_APLICACION,
            "androidGradlePlugin" to androidComponents.pluginVersion.let { "${it.major}.${it.minor}.${it.micro}" + (it.previewType?.let { p -> "-$p${it.preview}" } ?: "") },
            "kotlinGradlePlugin" to kotlinResuelto,
            "gradle" to gradle.gradleVersion,
            "jdkGradle" to "${System.getProperty("java.vendor")} ${System.getProperty("java.runtime.version")}",
            "compileSdk" to "36.1",
            "minSdk" to MIN_SDK.toString(),
            "targetSdk" to TARGET_SDK.toString(),
            "buildTools" to BUILD_TOOLS,
            "bytecode" to "Java 17",
        ),
    )
    fuentes.set(layout.buildDirectory.dir("generated/verificacion/kotlin"))
    activos.set(layout.buildDirectory.dir("generated/verificacion/assets"))
}

androidComponents {
    onVariants { variante ->
        variante.sources.kotlin?.addGeneratedSourceDirectory(prepararEntradas, PrepararEntradas::fuentes)
        variante.sources.assets?.addGeneratedSourceDirectory(prepararEntradas, PrepararEntradas::activos)
    }
}
