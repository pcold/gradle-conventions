package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest

class ApplicationEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.application",
        configuration = "applicationConventions { mainClass = \"SampleKt\" }",
        requiredPlugins = mapOf("com.gradleup.shadow" to "shadow"),
        dependencyScripts = listOf("plugins {\n    alias(conventions.plugins.kotlin.jvm)\n    alias(conventions.plugins.ktor)\n}"),
    )
}
