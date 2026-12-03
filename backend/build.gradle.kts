plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.spring") version "2.3.21"
    kotlin("plugin.jpa") version "2.3.21"
    id("org.springframework.boot") version "3.5.16"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.finsana"
version = "0.1.0-SNAPSHOT"

// El BOM de Spring Boot 3.5 gestiona Kotlin 1.9.x; se alinea con el plugin de Kotlin usado.
extra["kotlin.version"] = "2.3.21"

repositories {
    mavenCentral()
    // jFuzzyLogic NO está en Maven Central (verificado con Gradle: "Could not find
    // net.sourceforge.jFuzzyLogic:jFuzzyLogic:3.0"). Se obtiene de JitPack, limitado a ese grupo.
    maven("https://jitpack.io") {
        content { includeGroup("com.github.pcingola") }
    }
}

dependencies {
    // Núcleo compartido con la futura app Android (../nucleo, sustituido mediante includeBuild en settings.gradle.kts).
    implementation("com.finsana:finsana-nucleo:0.1.0-SNAPSHOT")

    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    // Motor difuso. Se fija el commit (no "master") para que el build sea reproducible.
    // El JAR es un fat-jar que ya incluye el runtime de ANTLR 3.
    implementation("com.github.pcingola:jFuzzyLogic:1f421d1b17")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("io.mockk:mockk:1.14.11")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Las entidades JPA deben ser abiertas para que Hibernate pueda crear proxies.
allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
    }
}
