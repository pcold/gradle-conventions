package dev.pmcb.conventions.harness

import dev.pmcb.conventions.ProducerCheckout
import java.nio.file.Path
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class Consumer(
    private val repository: Path,
    plugin: PluginUnderTest,
    private val scenario: Scenario = Scenario.SINGLE_PROJECT,
    testKitDir: () -> Path = TestKitHomes::current,
    offline: Boolean = true,
) {
    private val gradleRoot = repository.resolve(scenario.gradleRoot)
    private val sources: Path
    private val git = ProducerCheckout(repository.parent)

    val projectDir: Path = gradleRoot.resolve(scenario.module)
    val build = ConsumerBuild(
        gradleRoot,
        alwaysRuns = plugin.alwaysRuns,
        snapshotRoot = repository,
        buildCache = true,
        toleratedDeprecations = plugin.toleratedDeprecations,
        testKitDir = testKitDir,
        offline = offline,
    )

    init {
        sources = projectDir.resolve("src/main/kotlin").createDirectories()
        repository.resolve(".gitignore").writeText(".gradle/\n.kotlin/\nbuild/\n")
        writeBuildScripts(plugin)
        appendToBuildScript(plugin.configuration)
        val files = plugin.files.mapKeys { repository.resolve(it.key) } + plugin.moduleFiles.mapKeys { projectDir.resolve(it.key) }
        files.forEach { (file, text) -> file.apply { parent.createDirectories() }.writeText(text) }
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

    fun appendToBuildScript(line: String) = projectDir.resolve("build.gradle.kts").appendText("$line\n")

    fun append(line: String, file: String? = null) {
        val target = file?.let(repository::resolve) ?: sources.resolve(scenario.sourceName)
        target.appendText(line + scenario.lineEnding)
    }

    fun trackedFiles(): Set<String> = ConsumerBuild.fileStates(repository, buildOutput)

    private fun writeSource(name: String, line: String) =
        sources.resolve(name).writeText(line + scenario.lineEnding)

    private fun writeBuildScripts(plugin: PluginUnderTest) {
        writeSettings(gradleRoot)
        val tools = mapOf("org.jetbrains.kotlin.jvm" to "kotlin.jvm") + plugin.requiredPlugins +
            if (scenario.ownDetekt) mapOf("dev.detekt" to "detekt") else emptyMap()
        val aliases = tools.values.map { "alias(conventions.plugins.$it)" }
        val underTest = if (plugin.appliesToSettings) emptyList() else listOf("id(\"${plugin.id}\")")
        if (scenario.module.isEmpty()) {
            projectDir.resolve("build.gradle.kts").writeText(plugins(aliases + underTest))
        } else {
            gradleRoot.resolve("settings.gradle.kts").appendText("include(\"${scenario.module}\")\n")
            gradleRoot.resolve("build.gradle.kts").writeText(plugins(aliases.map { "$it apply false" }))
            projectDir.resolve("build.gradle.kts").writeText(plugins(tools.keys.map { "id(\"$it\")" } + underTest))
        }
        if (scenario.ownDetekt) {
            projectDir.resolve("build.gradle.kts").appendText("detekt { baseline = file(\"detekt-baseline.xml\") }\n")
            projectDir.resolve("detekt-baseline.xml").writeText(DETEKT_BASELINE)
        }
    }

    companion object {
        fun writeSettings(gradleRoot: Path) {
            val foojay = "id(\"org.gradle.toolchains.foojay-resolver-convention\") version \"1.0.0\""
            gradleRoot.resolve("settings.gradle.kts").writeText(
                "pluginManagement {\n    includeBuild(\"${PinnedCheckout.path}\")\n}\n" +
                    plugins(listOf("id(\"dev.pmcb.conventions.settings\")", foojay)) +
                    "dependencyResolutionManagement { repositories { mavenCentral() } }\n",
            )
            gradleRoot.resolve("gradle.properties").writeText(
                "conventions.version=${PinnedCheckout.VERSION}\ndaemonHeapFloor=640m\norg.gradle.jvmargs=-Xmx640m\n",
            )
        }

        private fun plugins(declarations: List<String>): String =
            declarations.joinToString("\n", "plugins {\n", "\n}\n") { "    $it" }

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
