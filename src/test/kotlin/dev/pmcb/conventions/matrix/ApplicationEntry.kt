package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest

class ApplicationEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.application",
        configuration = "applicationConventions { mainClass = \"SampleKt\" }",
        requiredPlugins = mapOf("com.gradleup.shadow" to "shadow"),
        dependencyScripts = listOf("plugins {\n    alias(conventions.plugins.kotlin.jvm)\n    alias(conventions.plugins.ktor)\n}"),
    )
}
