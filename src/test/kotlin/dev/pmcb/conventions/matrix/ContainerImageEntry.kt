package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.TestRegistry
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest

class ContainerImageEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.container-image",
        configuration = "containerImage {\n    mainClass = \"ServiceKt\"\n    baseImage = \"${TestRegistry.baseImage}\"\n}",
        moduleFiles = mapOf("src/main/kotlin/Service.kt" to "fun main() = Unit\n"),
        requiredPlugins = mapOf("com.gradleup.shadow" to "shadow"),
        dependencyScripts = listOf(
            "plugins {\n    alias(conventions.plugins.kotlin.jvm)\n    alias(conventions.plugins.ktor)\n}\n$SERVICE_DEPENDENCIES",
            "plugins { `java-library` }\ndependencies {\n    implementation(conventions.jib.core)\n" +
                "    implementation(platform(conventions.jackson.bom))\n    implementation(conventions.guava)\n}",
        ),
    )
}

const val SERVICE_DEPENDENCIES = """
dependencies {
    implementation(conventions.ktor.server.netty)
    implementation(conventions.flyway.core)
    implementation(conventions.flyway.postgres)
    implementation(conventions.postgres)
}
"""
