plugins {
    `kotlin-dsl`
}

group = "com.faforever.neroxis"

repositories {
    gradlePluginPortal()
}

dependencies {
    implementation(libs.test.logger.gradle.plugin)
    implementation(libs.shadow.gradle.plugin)
    implementation(libs.jlink.gradle.plugin)
    implementation(libs.errorprone.gradle.plugin)
    implementation(libs.nullaway.gradle.plugin)

    // Expose the generated version catalog accessors (LibrariesForLibs) to the precompiled convention plugins
    implementation(files(libs.javaClass.superclass.protectionDomain.codeSource.location))
}

kotlin {
    jvmToolchain(25)
}
