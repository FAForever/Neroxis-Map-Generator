plugins {
    id("com.faforever.neroxis.conventions-java")
    id("com.faforever.neroxis.conventions-application")
}

application {
    mainClass = "com.faforever.neroxis.generator.MapGeneratorCommand"
    mainModule = "com.faforever.neroxis.generator"
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.commons.codec)
}

tasks.jar {
    manifest {
        attributes["Implementation-Title"] = "Neroxis Map Generator"
    }
}

tasks.shadowJar {
    archiveFileName = "NeroxisGen_${findProperty("generatorVersion")}.jar"
}