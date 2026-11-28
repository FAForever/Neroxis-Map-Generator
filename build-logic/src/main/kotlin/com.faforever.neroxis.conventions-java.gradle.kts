import net.ltgt.gradle.errorprone.errorprone
import net.ltgt.gradle.nullaway.nullaway
import org.gradle.accessors.dm.LibrariesForLibs

plugins {
    `java-library`
    id("com.adarshr.test-logger")
    id("net.ltgt.errorprone")
    id("net.ltgt.nullaway")
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

repositories {
    mavenCentral()
}

val libs = the<LibrariesForLibs>()

dependencies {
    errorprone(libs.nullaway)
    errorprone(libs.errorprone.core)

    api(libs.jspecify)

    compileOnly(libs.lombok)
    annotationProcessor(libs.lombok)

    implementation(platform(libs.jackson.bom))
    implementation(libs.jackson.databind)

    implementation(libs.picocli)
    annotationProcessor(libs.picocli.codegen)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

nullaway {
    jspecifyMode = true
    onlyNullMarked = true
}

tasks.test {
    useJUnitPlatform()
    systemProperties = mapOf(
        "junit.jupiter.execution.parallel.enabled" to true,
        "junit.jupiter.execution.parallel.config.dynamic.max-pool-size-factor" to 1
    )
    modularity.inferModulePath = true
    maxHeapSize = "4096m"
}

tasks.withType(JavaCompile::class.java).configureEach {
    options.compilerArgs.add("-parameters")
    options.errorprone {
        disableAllChecks = true
        nullaway {
            error()
            assertsEnabled = true
            treatGeneratedAsUnannotated = true
        }
    }
}

testlogger {
    showPassed = false
}

tasks.jar {
    manifest {
        attributes["Implementation-Version"] = properties["generatorVersion"]
    }
    duplicatesStrategy = DuplicatesStrategy.WARN
}