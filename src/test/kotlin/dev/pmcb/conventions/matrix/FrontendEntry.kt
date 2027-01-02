package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.FrontendFixture
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.catalogVersion
import java.io.File

class FrontendEntry : MatrixEntry {
    private val frontend = FrontendFixture.files.toFile()
    private val written = listOf("coverage/lcov.info", "node_modules/.bin/checks", "node_modules/.package-lock.json")

    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.frontend",
        writes = listOf("ui", "services/backend/app/ui").flatMap { directory -> written.map { "$directory/$it" } }.toSet(),
        moduleFiles = frontend.walk().filter(File::isFile).associate { "ui/${it.toRelativeString(frontend)}" to it.readText() },
        requiredPlugins = mapOf("com.github.node-gradle.node" to "node.gradle"),
        dependencyScripts = listOf("node-runtime", "node-v22-floor").map { version ->
            """
            plugins { alias(conventions.plugins.node.gradle) }
            node {
                download = true
                version = "${catalogVersion(version)}"
            }
            tasks.named { it == "resolveAll" }.configureEach { dependsOn("nodeSetup") }
            """.trimIndent()
        } + """
            repositories { gradlePluginPortal() }
            dependencies.add(configurations.create("nodePlugin").name, "com.github.node-gradle:gradle-node-plugin:${catalogVersion("node-gradle")}")
        """.trimIndent(),
    )
}
