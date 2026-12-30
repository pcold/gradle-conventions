package conventions.matrix

import conventions.FrontendFixture
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.catalogVersion
import java.io.File

class NpmChecksEntry : MatrixEntry {
    private val npmProject = FrontendFixture.files.toFile()
    private val floor = catalogVersion("node-v22-floor")

    override val plugin = PluginUnderTest(
        "conventions.npm-checks",
        writes = listOf("docs", "services/backend/app/docs").flatMap { directory ->
            listOf("node_modules/.bin/checks", "node_modules/.package-lock.json").map { "$directory/$it" }
        }.toSet(),
        configuration = "npmChecks { register(\"docs\") { directory = file(\"docs\"); scripts = listOf(\"lint\", \"format:check\") } }",
        moduleFiles = npmProject.walk().filter(File::isFile).associate { "docs/${it.toRelativeString(npmProject)}" to it.readText() },
        requiredPlugins = mapOf("com.github.node-gradle.node" to "node.gradle"),
        dependencyScripts = listOf(
            """
            plugins {
                alias(conventions.plugins.node.gradle)
                id("conventions.npm-checks")
            }
            npmChecks { register("docs") { directory = file("docs"); scripts = listOf("lint"); nodeVersion = "$floor" } }
            tasks.named { it == "resolveAll" }.configureEach { dependsOn("npmChecksNodeSetup$floor") }
            """.trimIndent(),
        ),
    )
}
