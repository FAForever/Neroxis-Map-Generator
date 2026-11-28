plugins {
    id("com.faforever.neroxis.conventions-java")
    id("antlr")
    alias(libs.plugins.jmh)
}

dependencies {
    antlr(libs.antlr)
}

jmh {
    warmupIterations = 2
    iterations = 5
    fork = 1
}

tasks.register<AntlrTask>("generateLexerSource") {
    source = fileTree("src/main/antlr/com/faforever/neroxis/lua/LuaLexer.g4")
    outputDirectory = file("build/generated-src/antlr/main/com/faforever/neroxis/lua")
    arguments = listOf("-package", "com.faforever.neroxis.lua", "-visitor", "-no-listener")
}

tasks.named<AntlrTask>("generateGrammarSource") {
    dependsOn += tasks.named("generateLexerSource")
    source = fileTree("src/main/antlr/com/faforever/neroxis/lua/LuaParser.g4")
    arguments = listOf(
        "-lib",
        "build/generated-src/antlr/main/com/faforever/neroxis/lua",
        "-package",
        "com.faforever.neroxis.lua",
        "-visitor",
        "-no-listener"
    )
}