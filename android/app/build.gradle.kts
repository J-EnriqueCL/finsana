import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion
import java.util.Base64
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

    // Firma de la variante COMERCIAL: clave PROPIA, distinta de la de la app personal. Sus datos viven en android/firma-comercial.properties
    // (FUERA de Git; nunca en local.properties ni en el repositorio). Sin ese archivo la comercial se firma con la clave de depuración local
    // y avisa: SOLO para desarrollo. Antes de publicar debe existir la clave propia (S8).
    val firmaComercial = Properties().apply {
        val f = rootProject.file("firma-comercial.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val usaClaveComercial = firmaComercial.getProperty("storeFile") != null
    if (usaClaveComercial) {
        signingConfigs {
            create("comercial") {
                storeFile = file(firmaComercial.getProperty("storeFile"))
                storePassword = firmaComercial.getProperty("storePassword")
                keyAlias = firmaComercial.getProperty("keyAlias")
                keyPassword = firmaComercial.getProperty("keyPassword")
            }
        }
    }

    // BuildConfig: solo la variante `prueba` define campos (URL y clave PÚBLICA de Supabase). En debug y release la clase se genera
    // vacía de esos campos y ningún código de esas variantes los usa.
    buildFeatures {
        buildConfig = true
    }

    // ------------------------------------------------------------ variante de PRUEBA TÉCNICA de acceso con Supabase
    // Configuración local (FUERA de Git): android/local.properties, claves `supabase.url` y `supabase.publishableKey`. Si faltan, la app
    // de prueba compila igual y muestra «falta configurar»; debug y release no las incorporan nunca. Aquí NO va ninguna clave secret ni
    // service_role: una clave así dentro de un APK sería pública. Si se detecta una al compilar la variante `prueba`, el build falla.
    val localProps = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    // Un -Psupabase.url=... en la línea de comandos tiene prioridad sobre local.properties (útil para builds de prueba con valores ficticios).
    val supabaseUrl = (findProperty("supabase.url") as String? ?: localProps.getProperty("supabase.url", "")).trim()
    val supabaseClave = (findProperty("supabase.publishableKey") as String? ?: localProps.getProperty("supabase.publishableKey", "")).trim()
    // ID de cliente WEB de Google (identificador público, no un secreto): lo usa Credential Manager para pedir el ID token. Opcional: sin él,
    // «Continuar con Google» explica qué falta.
    val googleWebClientId = (findProperty("supabase.googleWebClientId") as String? ?: localProps.getProperty("supabase.googleWebClientId", "")).trim()
    fun claveEsServiceRole(clave: String): Boolean = runCatching {
        val carga = Base64.getUrlDecoder().decode(clave.split('.')[1])
        String(carga, Charsets.UTF_8).contains("\"service_role\"")
    }.getOrDefault(false)
    if (gradle.startParameter.taskNames.any { it.contains("prueba", ignoreCase = true) || it.contains("comercial", ignoreCase = true) }) {
        check(!supabaseClave.startsWith("sb_secret_") && !claveEsServiceRole(supabaseClave)) {
            "supabase.publishableKey en local.properties parece una clave SECRETA (secret o service_role). Usa solo la clave publishable (o anon). No se muestra su valor."
        }
    }

    // ------------------------------------------------------------ variante COMERCIAL (alcance B, docs/suscripcion.md)
    // Proyecto Supabase de PRODUCCIÓN propio: claves `supabase.comercial.*` (local.properties, FUERA de Git, o -P). Solo la comercial de release las
    // usa; `comercialDepuracion` apunta al proyecto técnico de arriba (`supabase.*`) y no se publica nunca. Igual que arriba: aquí NO va ninguna
    // clave secret ni service_role, y ningún valor se escribe en los registros.
    val comercialUrl = (findProperty("supabase.comercial.url") as String? ?: localProps.getProperty("supabase.comercial.url", "")).trim()
    val comercialClave = (findProperty("supabase.comercial.publishableKey") as String? ?: localProps.getProperty("supabase.comercial.publishableKey", "")).trim()
    // Clave PÚBLICA de licencias de la aplicación en Play Console (no es un secreto): valida la firma de las compras. Sin ella, ninguna compra se acepta.
    val playClave = (findProperty("play.licenseKey") as String? ?: localProps.getProperty("play.licenseKey", "")).trim()
    val comercialGoogleWebClientId = (findProperty("supabase.comercial.googleWebClientId") as String? ?: localProps.getProperty("supabase.comercial.googleWebClientId", "")).trim()
    val pideComercialDeRelease = gradle.startParameter.taskNames.any {
        it.contains("comercial", ignoreCase = true) && !it.contains("depuracion", ignoreCase = true) && !it.contains("test", ignoreCase = true)
    }
    if (pideComercialDeRelease) {
        check(!comercialClave.startsWith("sb_secret_") && !claveEsServiceRole(comercialClave)) {
            "supabase.comercial.publishableKey parece una clave SECRETA (secret o service_role). Usa solo la clave publishable (o anon). No se muestra su valor."
        }
        // S1: la falta de configuración de producción es un AVISO. Antes de publicar (S8) pasará a ser un error.
        if (comercialUrl.isEmpty() || comercialClave.isEmpty()) {
            logger.warn("AVISO: falta la configuración de PRODUCCIÓN de la variante comercial (supabase.comercial.url / supabase.comercial.publishableKey). Compila igual y pedirá configurarla; antes de publicar esto será un ERROR.")
        }
        if (playClave.isEmpty()) {
            logger.warn("AVISO: falta play.licenseKey (clave pública de licencias de Play Console): la variante comercial rechazará TODAS las compras. Antes de publicar esto será un ERROR.")
        }
        if (!usaClaveComercial) {
            logger.warn("AVISO: la variante comercial se firma con la clave de DEPURACIÓN (provisional). Para firmarla con su clave propia crea android/firma-comercial.properties (fuera de Git).")
        }
    }
    fun literal(valor: String) = "\"" + valor.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (usaClavePropia) "release" else "debug")
        }
        // Se instala JUNTO a la app personal: otro applicationId = otra carpeta de datos (otra finsana.db), sin compartir nada.
        // Firmada con la clave de depuración local; nunca con la clave propia de release.
        create("prueba") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".prueba"
            versionNameSuffix = "-prueba"
            matchingFallbacks += "debug"
            buildConfigField("String", "SUPABASE_URL", literal(supabaseUrl))
            buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", literal(supabaseClave))
            buildConfigField("String", "SUPABASE_GOOGLE_WEB_CLIENT_ID", literal(googleWebClientId))
        }
        // COMERCIAL (alcance B): release sin depuración, identificador propio y clave de firma propia. NO hereda la firma de `release` (la de la app
        // personal): se fija explícitamente. Se instala junto a la app personal y a `prueba`. Identificador PROVISIONAL (D29).
        create("comercial") {
            initWith(getByName("release"))
            applicationIdSuffix = ".comercial"
            versionNameSuffix = "-comercial"
            isDebuggable = false
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (usaClaveComercial) "comercial" else "debug")
            matchingFallbacks += "release"
            buildConfigField("String", "SUPABASE_URL", literal(comercialUrl))
            buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", literal(comercialClave))
            buildConfigField("String", "SUPABASE_GOOGLE_WEB_CLIENT_ID", literal(comercialGoogleWebClientId))
            buildConfigField("String", "PLAY_CLAVE_PUBLICA", literal(playClave))
        }
        // Gemelo depurable de la comercial, SOLO para pruebas: proyecto técnico, firma de depuración, NUNCA se publica. Aquí irán los clientes
        // falsos y las autopruebas del alcance B.
        create("comercialDepuracion") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".comercial.depuracion"
            versionNameSuffix = "-comercial-depuracion"
            matchingFallbacks += "debug"
            buildConfigField("String", "SUPABASE_URL", literal(supabaseUrl))
            buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", literal(supabaseClave))
            buildConfigField("String", "SUPABASE_GOOGLE_WEB_CLIENT_ID", literal(googleWebClientId))
            buildConfigField("String", "PLAY_CLAVE_PUBLICA", literal("")) // el gemelo usa un Google Play simulado con su propio par de claves de prueba
        }
    }

    // Conjuntos de fuentes COMPARTIDOS (la app personal, debug y release, no incluye ninguno):
    //  - src/cuentas, src/testCuentas: acceso con cuentas y sesión, para `prueba`, `comercial` y `comercialDepuracion`.
    //  - src/comercialComun, src/testComercialComun: lo propio de la variante comercial (rutas, exportación, derechos), para `comercial` y su gemelo.
    //  - src/simulacion: lo que solo existe en variantes de PRUEBA (cliente de Supabase simulado): `prueba` y `comercialDepuracion`, nunca `comercial`.
    // `comercial` (release) y `comercialDepuracion` tienen cada una su propia carpeta (manifiesto, configuración y variante).
    sourceSets.configureEach {
        when (name) {
            "prueba", "comercial", "comercialDepuracion" -> kotlin.directories.add("src/cuentas/kotlin")
            "testPrueba", "testComercial", "testComercialDepuracion" -> kotlin.directories.add("src/testCuentas/kotlin")
        }
        when (name) {
            "comercial", "comercialDepuracion" -> kotlin.directories.add("src/comercialComun/kotlin")
            "testComercial", "testComercialDepuracion" -> kotlin.directories.add("src/testComercialComun/kotlin")
        }
        when (name) {
            "prueba", "comercialDepuracion" -> kotlin.directories.add("src/simulacion/kotlin")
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

    // Simulaciones (mockk, la misma versión que el backend) SOLO para las pruebas de las variantes comerciales: la prueba de equivalencia del análisis (criterio 2) arma el
    // servicio real del análisis con sus colaboradores simulados. No entra en ningún APK ni en las pruebas de la app personal ni de `prueba`.
    "testComercialImplementation"("io.mockk:mockk:1.14.11")
    "testComercialDepuracionImplementation"("io.mockk:mockk:1.14.11")

    // «Continuar con Google» (SOLO variante `prueba`; debug y release no las incluyen). Versiones ESTABLES verificadas en Google Maven:
    // androidx.credentials 1.6.0 (la 1.7 está en alfa) y googleid 1.2.1. Se usan los métodos con callback (getCredentialAsync), sin coroutines.
    "pruebaImplementation"("androidx.credentials:credentials:1.6.0")
    "pruebaImplementation"("androidx.credentials:credentials-play-services-auth:1.6.0")
    "pruebaImplementation"("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    // Las mismas, para las variantes comerciales (comparten el código de acceso de `src/cuentas`).
    for (comercial in listOf("comercialImplementation", "comercialDepuracionImplementation")) {
        // Google Play Billing (S8), SOLO en las variantes comerciales: la app personal y `prueba` no lo incluyen. 9.1.0 es la versión estable más reciente publicada.
        comercial("com.android.billingclient:billing-ktx:9.1.0")
        comercial("androidx.credentials:credentials:1.6.0")
        comercial("androidx.credentials:credentials-play-services-auth:1.6.0")
        comercial("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    }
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
    // AGP solo crea pruebas unitarias para debug: se habilitan también para la variante `prueba` (src/testPrueba).
    beforeVariants(selector().withBuildType("prueba")) { variante ->
        variante.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
    // Lo mismo para las dos variantes comerciales (src/testComercial y src/testComercialDepuracion, más src/testCuentas).
    for (tipo in listOf("comercial", "comercialDepuracion")) {
        beforeVariants(selector().withBuildType(tipo)) { variante ->
            variante.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
        }
    }
    onVariants { variante -> variante.sources.assets?.addGeneratedSourceDirectory(copiarFcl, CopiarFcl::destino) }
}
