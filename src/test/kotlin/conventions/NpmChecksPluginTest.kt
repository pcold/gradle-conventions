package conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class NpmChecksPluginTest {
    @TempDir
    lateinit var projectDir: Path

    private val tasks = listOf("docsInstall", "docsLint", "docsFormatCheck", "toolsInstall", "toolsTest")

    @BeforeEach
    fun writeConsumer() {
        write(
            "settings.gradle.kts",
            """
            pluginManagement { repositories { gradlePluginPortal() } }
            plugins { id("conventions.settings") }
            rootProject.name = "consumer"
            """.trimIndent(),
        )
        writeBuild()
        writeNpmProject("docs", "\"lint\": \"checks lint\", \"format:check\": \"checks format\"")
        writeNpmProject("packages/tools", "\"test\": \"checks test\"")
    }

    @Test
    fun runsTwoProjectsWithTheNodeOfTheFrontEnd() {
        writeBuild(plugins = "id(\"conventions.frontend\")")
        val first = build("check")
        (tasks + "nodeSetup").forEach { first.assertOutcome(it, TaskOutcome.SUCCESS) }
        assertFalse(first.tasks.any { it.path.startsWith(":npmChecksNodeSetup") }, first.output)
        listOf("lint", "format", "test").forEach { assertTrue(first.output.contains("$it on v${catalogVersion("node-runtime")}"), first.output) }
        assertTrue(projectDir.resolve("docs/node_modules/checks").exists())

        val second = build("check")
        assertTrue(second.output.contains("Configuration cache entry reused."), second.output)
        tasks.forEach { second.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun acceptsTheFrontEndPluginInEitherOrder() {
        writeBuild()
        val script = projectDir.resolve("build.gradle.kts").readText()
        write("build.gradle.kts", script.replace("id(\"conventions.npm-checks\")", "id(\"conventions.frontend\")\nid(\"conventions.npm-checks\")"))
        val output = build("check", "--dry-run").output
        assertTrue(output.contains(":nodeSetup SKIPPED"), output)
        assertFalse(output.contains("npmChecksNodeSetup"), output)
    }

    @Test
    fun runsWithoutAFrontEndAndKeepsNodeVersionsApart() {
        val floor = catalogVersion("node-v22-floor")
        writeBuild(tools = "nodeVersion = \"$floor\"")
        val first = build("check")
        tasks.forEach { first.assertOutcome(it, TaskOutcome.SUCCESS) }
        assertTrue(first.output.contains("test on v$floor"), first.output)
        listOf("lint", "format").forEach { assertTrue(first.output.contains("$it on v${catalogVersion("node-runtime")}"), first.output) }
        val second = build("check")
        assertTrue(second.output.contains("Configuration cache entry reused."), second.output)
        (tasks + "npmChecksNodeSetup$floor").forEach { second.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun suppliesNpmToScriptsOfASeparateNode() {
        val floor = catalogVersion("node-v22-floor")
        writeNpmProject("docs", "\"lint\": \"command -v npm && npm --version\"")
        writeBuild(docs = "nodeVersion = \"$floor\"")
        val output = build("docsLint").output
        assertTrue(output.contains(Regex("""npm-checks/node-$floor/node-v$floor-\S+/bin/npm\n\d+\.""")), output)
    }

    @Test
    fun failsCheckWhenOneScriptFailsUntilItsSourceChanges() {
        build("check")
        write("docs/src/index.js", "debugger;\n")
        repeat(2) {
            val failed = buildAndFail("check", "--continue")
            failed.assertOutcome("docsLint", TaskOutcome.FAILED)
            failed.assertOutcome("docsFormatCheck", if (it == 0) TaskOutcome.SUCCESS else TaskOutcome.UP_TO_DATE)
            failed.assertOutcome("toolsTest", TaskOutcome.UP_TO_DATE)
        }
        write("docs/src/index.js", "export const fixed = true;\n")
        val fixed = build("check")
        fixed.assertOutcome("docsLint", TaskOutcome.SUCCESS)
        fixed.assertOutcome("docsInstall", TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun tracksLockfilesAndMatchingSourcesOnly() {
        writeBuild(docs = "sourcePatterns = listOf(\"src/**\")\nexcludePatterns = listOf(\"src/generated/**\")")
        build("check")
        listOf("docs/notes.txt", "docs/src/generated/a.js", "docs/node_modules/a.js", "packages/tools/node_modules/a.js").forEach { write(it, "\n") }
        val ignored = build("check")
        tasks.forEach { ignored.assertOutcome(it, TaskOutcome.UP_TO_DATE) }

        listOf("docs/.gitignore", ".editorconfig").forEach {
            write(it, "\n")
            build("docsLint").assertOutcome("docsLint", TaskOutcome.SUCCESS)
        }
        val lockfile = projectDir.resolve("docs/package-lock.json").readText()
        write("docs/package-lock.json", lockfile + "\n")
        val locked = build("check")
        listOf("docsInstall", "docsLint").forEach { locked.assertOutcome(it, TaskOutcome.SUCCESS) }
        locked.assertOutcome("toolsInstall", TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun ignoresTheBuildDirectoryOfAnNpmProjectInTheModuleRoot() {
        writeNpmProject(".", "\"lint\": \"checks lint\"")
        writeBuild(docs = "}\nregister(\"root\") {\ndirectory = layout.projectDirectory\nscripts = listOf(\"lint\")")
        build("check", "--parallel").assertOutcome("rootLint", TaskOutcome.SUCCESS)
        write("build/other.txt", "\n")
        build("check", "--parallel").assertOutcome("rootLint", TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun passesInstallArguments() {
        writeNpmProject("docs", "\"lint\": \"checks lint\", \"format:check\": \"checks format\", \"postinstall\": \"exit 1\"")
        buildAndFail("docsInstall").assertOutcome("docsInstall", TaskOutcome.FAILED)
        writeBuild(docs = "installArgs = listOf(\"--ignore-scripts\")")
        build("docsInstall").assertOutcome("docsInstall", TaskOutcome.SUCCESS)
    }

    @Test
    fun failsWhenALockfileIsMissingOrOutdated() {
        write("docs/package-lock.json", "{ \"name\": \"fixture\", \"lockfileVersion\": 3, \"packages\": { \"\": { \"name\": \"fixture\" } } }\n")
        buildAndFail("check").assertOutcome("docsInstall", TaskOutcome.FAILED)
        projectDir.resolve("docs/package-lock.json").toFile().delete()
        buildAndFail("check").assertOutcome("docsInstall", TaskOutcome.FAILED)
    }

    @Test
    fun rejectsScriptsThatDoNotExistAndPatternsWithoutFiles() {
        writeBuild(docs = "scripts.add(\"missing\")")
        val missing = buildAndFail("check")
        missing.assertOutcome("docsMissing", TaskOutcome.FAILED)
        assertTrue(missing.output.contains(":docsMissing cannot run the npm script 'missing' because"), missing.output)
        writeBuild(docs = "sourcePatterns = listOf(\"source/**\")")
        assertFailure("has no source files. Set sourcePatterns to match files in")
    }

    @Test
    fun rejectsTaskNamesThatAreTaken() {
        writeBuild(tools = "taskPrefix = \"docs\"")
        assertFailure("task docsInstall is registered by the installation of docs and by the installation of tools.")
        writeBuild(docs = "scripts.add(\"format-check\")")
        assertFailure("task docsFormatCheck is registered by script 'format:check' of docs and by script 'format-check' of docs.")
        write("build.gradle.kts", projectDir.resolve("build.gradle.kts").readText().replace("format-check", "extra") + "tasks.register(\"docsLint\")\n")
        assertFailure("task docsLint is registered by another plugin or build script and by script 'lint' of docs.")
    }

    @Test
    fun rejectsUnusableConfiguration() {
        mapOf(
            "register(\"docs\") { scripts = listOf(\"lint\") }" to "npmChecks project docs needs a directory and at least one script.",
            "register(\"docs\") { directory = file(\"docs\") }" to "npmChecks project docs needs a directory and at least one script.",
            "listOf(\"a\", \"b\").forEach { register(it) { directory = file(\"docs\"); scripts = listOf(\"lint\") } }" to
                "npmChecks projects a, b share",
            "register(\"docs\") { directory = file(\"docs\"); scripts = listOf(\"lint\"); nodeVersion = \"22.9.0\" }" to
                "Node 22.9.0 does not meet a security floor.",
        ).forEach { (configuration, message) ->
            write("build.gradle.kts", buildScript(configuration))
            assertFailure(message)
        }
        writeBuild()
        write("build.gradle.kts", projectDir.resolve("build.gradle.kts").readText() + "node { download = false }\n")
        assertFailure("node.download must stay true in root project 'consumer'.")
        write("build.gradle.kts", "plugins { id(\"conventions.npm-checks\") }\n")
        assertFailure("Apply the com.github.node-gradle.node plugin next to conventions.npm-checks")
    }

    private fun writeBuild(docs: String = "", tools: String = "", plugins: String = "") = write(
        "build.gradle.kts",
        buildScript(
            """
            register("docs") {
                directory = file("docs")
                scripts = listOf("lint", "format:check")
                $docs
            }
            register("tools") {
                directory = file("packages/tools")
                scripts = listOf("test")
                $tools
            }
            """.trimIndent(),
            plugins,
        ),
    )

    private fun buildScript(configuration: String, plugins: String = ""): String =
        "plugins {\nalias(conventions.plugins.node.gradle)\nid(\"conventions.npm-checks\")\n$plugins\n}\nnpmChecks {\n$configuration\n}\n"

    private fun writeNpmProject(directory: String, scripts: String) {
        write("$directory/src/index.js", "export const value = 1;\n")
        write("$directory/package.json", "{ \"name\": \"fixture\", \"scripts\": { $scripts }, \"dependencies\": { \"checks\": \"file:checks\" } }\n")
        write("$directory/checks/package.json", "{ \"name\": \"checks\", \"version\": \"1.0.0\", \"bin\": { \"checks\": \"checks.js\" } }\n")
        write(
            "$directory/checks/checks.js",
            """
            #!/usr/bin/env node
            const command = process.argv[2];
            console.log(command + " on " + process.version);
            const source = require("fs").readFileSync("src/index.js", "utf8");
            process.exit(command === "lint" && source.includes("debugger") ? 1 : 0);
            """.trimIndent() + "\n",
        )
        write(
            "$directory/package-lock.json",
            """
            {
              "name": "fixture",
              "lockfileVersion": 3,
              "requires": true,
              "packages": {
                "": { "name": "fixture", "dependencies": { "checks": "file:checks" } },
                "checks": { "version": "1.0.0", "bin": { "checks": "checks.js" } },
                "node_modules/checks": { "resolved": "checks", "link": true }
              }
            }
            """.trimIndent() + "\n",
        )
    }

    private fun catalogVersion(alias: String): String =
        Regex("""(?m)^$alias = "([^"]+)"$""").find(Path.of("gradle/conventions.versions.toml").readText())!!.groupValues[1]

    private fun BuildResult.assertOutcome(task: String, outcome: TaskOutcome) = assertEquals(outcome, task(":$task")?.outcome, output)

    private fun assertFailure(message: String) {
        val output = buildAndFail("check").output
        assertTrue(output.contains(message), output)
    }

    private fun build(vararg arguments: String): BuildResult = runner(*arguments).build()

    private fun buildAndFail(vararg arguments: String): BuildResult = runner(*arguments).buildAndFail()

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir.toFile())
        .withPluginClasspath()
        .withArguments(*arguments, "--configuration-cache")

    private fun write(path: String, text: String) {
        projectDir.resolve(path).apply { parent.createDirectories() }.writeText(text)
    }
}
