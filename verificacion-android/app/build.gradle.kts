import java.security.MessageDigest
import java.util.zip.ZipFile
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
        versionCode = 2
        versionName = "2-vectores-v1-nucleo"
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

// ---------------------------------------------------------------- el núcleo (artefacto) y entradas copiadas sin modificar

// El dominio NO se copia: es el artefacto com.finsana:finsana-nucleo del build incluido ../nucleo (settings.gradle.kts).
dependencies {
    implementation("com.finsana:finsana-nucleo:0.1.0-SNAPSHOT")
}

/**
 * Copia SIN MODIFICAR el motor de referencia (fuente de las pruebas del backend), el FCL y los vectores dorados a
 * `build/generated/verificacion`, y escribe `construccion.json` con sus SHA-256, las versiones de compilación resueltas y
 * la trazabilidad del núcleo: SHA-256 del JAR que consume la app, de cada clase del JAR y de cada fuente de `nucleo/`.
 * Las rutas que se registran son relativas a la raíz del repositorio (ninguna ruta local entra en el APK).
 */
abstract class PrepararEntradas : DefaultTask() {
    /** Solo el motor de referencia; el dominio llega por el JAR del núcleo. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fuentesKotlin: ConfigurableFileCollection

    /** Fuentes de `nucleo/src/main`: solo se registran sus huellas, no se compilan desde aquí. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fuentesNucleo: ConfigurableFileCollection

    /** El JAR del núcleo tal como lo resuelve la configuración de ejecución de la app. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val jarNucleo: ConfigurableFileCollection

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
        fun shaBytes(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
        fun sha(f: File) = shaBytes(f.readBytes())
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

        // ---- trazabilidad del núcleo: el JAR que consume la app, sus clases y las fuentes de nucleo/src/main
        val jars = jarNucleo.files
        check(jars.size == 1) { "Se esperaba exactamente un JAR del núcleo en la configuración de ejecución; hay ${jars.size}" }
        val jar = jars.single()
        val rutaJar = relativa(jar)
        check(rutaJar.startsWith("nucleo/build/libs/")) {
            "El núcleo no se resolvió desde el build incluido ../nucleo (ruta relativa del JAR: $rutaJar)"
        }
        val registroClases = ZipFile(jar).use { z ->
            z.entries().toList().filter { !it.isDirectory && it.name.endsWith(".class") }.sortedBy { it.name }
                .map { e -> "{\"nombre\":${s(e.name)},\"sha256\":${s(shaBytes(z.getInputStream(e).use { it.readBytes() }))}}" }
        }
        val registroFuentesNucleo = fuentesNucleo.files.sortedBy { relativa(it) }.map { f ->
            "{\"ruta\":${s(relativa(f))},\"sha256\":${s(sha(f))}}"
        }
        val registroNucleo = "{\"coordenada\":\"com.finsana:finsana-nucleo:0.1.0-SNAPSHOT\",\"resolucion\":\"includeBuild ../nucleo\"," +
            "\"jar\":{\"ruta\":${s(rutaJar)},\"sha256\":${s(sha(jar))}},\n" +
            "    \"clases\":[\n      ${registroClases.joinToString(",\n      ")}\n    ],\n" +
            "    \"fuentes\":[\n      ${registroFuentesNucleo.joinToString(",\n      ")}\n    ]}"

        val datos = datosConstruccion.get().entries.sortedBy { it.key }.joinToString(",\n") { "  ${s(it.key)}:${s(it.value)}" }
        File(dirActivos, "construccion.json").writeText(
            "{\n$datos,\n  \"fcl\":{\"ruta\":${s(relativa(archivoFcl))},\"sha256\":${s(sha(archivoFcl))}},\n" +
                "  \"nucleo\":$registroNucleo,\n" +
                "  \"fuentes\":[\n    ${registroFuentes.joinToString(",\n    ")}\n  ],\n" +
                "  \"vectores\":[\n    ${registroVectores.joinToString(",\n    ")}\n  ]\n}\n",
            Charsets.UTF_8,
        )
    }
}

val repositorio: File = rootDir.parentFile

val prepararEntradas = tasks.register<PrepararEntradas>("prepararEntradasVerificacion") {
    // Solo el motor de referencia (no es producción; sigue en las pruebas del backend). El dominio llega por el JAR del núcleo.
    fuentesKotlin.from(repositorio.resolve("backend/src/test/kotlin/com/finsana/referencia/MotorDifusoReferencia.kt"))
    fuentesNucleo.from(fileTree(repositorio.resolve("nucleo/src/main")) { include("**/*.kt") })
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
        // El JAR del núcleo exactamente como lo resuelve la configuración de ejecución de esta variante (carga además la
        // dependencia de tareas hacia el build incluido, de modo que se construye antes de registrarlo).
        prepararEntradas.configure {
            jarNucleo.from(
                variante.runtimeConfiguration.incoming.artifactView { }.files.filter { it.name.startsWith("finsana-nucleo-") && it.extension == "jar" },
            )
        }
        variante.sources.kotlin?.addGeneratedSourceDirectory(prepararEntradas, PrepararEntradas::fuentes)
        variante.sources.assets?.addGeneratedSourceDirectory(prepararEntradas, PrepararEntradas::activos)
    }
}
