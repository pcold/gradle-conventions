package conventions.harness

import conventions.ProducerCheckout
import java.nio.file.Path
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

private const val PINNED_VERSION = "0.1.0"

fun ProducerCheckout.pinned(tempDir: Path): Path =
    clone(tagged(PINNED_VERSION), PINNED_VERSION, tempDir.resolve("gradle-conventions"))

class Consumer(
    private val pluginCheckout: Path,
    private val repository: Path,
    plugin: PluginUnderTest,
    private val scenario: Scenario = Scenario.SINGLE_PROJECT,
) {
    private val gradleRoot = repository.resolve(scenario.gradleRoot)
    private val sources: Path
    private val git = ProducerCheckout(pluginCheckout.parent)

    val projectDir: Path = gradleRoot.resolve(scenario.module)
    val build = ConsumerBuild(gradleRoot, alwaysRuns = plugin.alwaysRuns)

    init {
        sources = projectDir.resolve("src/main/kotlin").createDirectories()
        repository.resolve(".gitignore").writeText(".gradle/\n.kotlin/\nbuild/\n")
        writeBuildScripts(plugin.id)
        writeSource(scenario.renamedFrom ?: scenario.sourceName, "fun answer(): Int = 42")
        git.commitAndTag(repository, "consumer")
        git.git(repository, "update-ref", "refs/remotes/origin/main", "HEAD")
        scenario.renamedFrom?.let {
            git.git(sources, "mv", it, scenario.sourceName)
        }
        scenario.hooksDir?.let { directory ->
            val hook = repository.resolve(directory).createDirectories().resolve("pre-push")
            hook.writeText("#!/bin/sh\nexit 0\n")
            hook.toFile().setExecutable(true)
            if (directory != ".git/hooks") git.git(repository, "config", "core.hooksPath", directory)
        }
    }

    fun append(line: String) =
        sources.resolve(scenario.sourceName).appendText(line + scenario.lineEnding)

    fun trackedFiles(): Set<String> = ConsumerBuild.fileStates(repository, buildOutput)

    private fun writeSource(name: String, line: String) =
        sources.resolve(name).writeText(line + scenario.lineEnding)

    private fun writeBuildScripts(pluginId: String) {
        val settings = "pluginManagement { includeBuild(\"$pluginCheckout\") }\n" +
            "dependencyResolutionManagement { repositories { mavenCentral() } }\n"
        gradleRoot.resolve("gradle.properties").writeText("conventions.version=$PINNED_VERSION\n")
        val versions = mapOf("org.jetbrains.kotlin.jvm" to "2.4.21") +
            if (scenario.ownDetekt) mapOf("dev.detekt" to "2.0.0-alpha.7") else emptyMap()
        val versioned = versions.map { (id, version) -> "id(\"$id\") version \"$version\"" }
        if (scenario.module.isEmpty()) {
            gradleRoot.resolve("settings.gradle.kts").writeText(settings)
            projectDir.resolve("build.gradle.kts").writeText(plugins(versioned + "id(\"$pluginId\")"))
        } else {
            gradleRoot.resolve("settings.gradle.kts").writeText(settings + "include(\"${scenario.module}\")\n")
            gradleRoot.resolve("build.gradle.kts").writeText(plugins(versioned.map { "$it apply false" }))
            projectDir.resolve("build.gradle.kts")
                .writeText(plugins(versions.keys.map { "id(\"$it\")" } + "id(\"$pluginId\")"))
        }
        if (scenario.ownDetekt) {
            projectDir.resolve("build.gradle.kts").appendText("detekt { baseline = file(\"detekt-baseline.xml\") }\n")
            projectDir.resolve("detekt-baseline.xml").writeText(DETEKT_BASELINE)
        }
    }

    private fun plugins(declarations: List<String>): String =
        declarations.joinToString("\n", "plugins {\n", "\n}\n") { "    $it" }

    companion object {
        private val buildOutput = Regex("""(.*/)?(\.gradle|\.kotlin|build)/.*""")
        private val DETEKT_BASELINE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <SmellBaseline>
              <ManuallySuppressedIssues/>
              <CurrentIssues>
                <ID>FunctionOnlyReturningConstant:Sample.kt:fun answer: Int</ID>
              </CurrentIssues>
            </SmellBaseline>
        """.trimIndent() + "\n"
    }
}
