package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.catalogVersion
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists

class NpmChecksPluginTest : FrontendFixture() {
    private val tasks = listOf("docsInstall", "docsLint", "docsFormatCheck", "toolsInstall", "toolsTest")

    @BeforeEach
    fun writeNpmProjects() {
        writeNpmChecks()
        writeNpmProject("docs", "\"lint\": \"checks lint\", \"format:check\": \"checks format\"")
        writeNpmProject("packages/tools", "\"test\": \"checks test\"")
    }

    @Test
    fun runsTwoProjectsWithTheNodeOfTheFrontEnd() {
        writeNpmChecks(plugins = "id(\"conventions.frontend\")")
        val first = build("check")
        (tasks + "nodeSetup").forEach { first.assertOutcome(it, TaskOutcome.SUCCESS) }
        assertFalse(first.tasks.any { it.path.startsWith(":npmChecksNodeSetup") }, first.output)
        listOf("lint", "format", "test").forEach { assertTrue(first.output.contains("$it on v${catalogVersion("node-runtime")}"), first.output) }
        assertTrue(projectDir.resolve("docs/node_modules/checks").exists())

        val second = consumer.reusesCache("check")
        tasks.forEach { second.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun acceptsTheFrontEndPluginInEitherOrder() {
        declareSettingsRepositories()
        val frontend = "id(\"conventions.frontend\")"
        val npmChecks = "id(\"conventions.npm-checks\")"
        listOf("$frontend\n$npmChecks", "$npmChecks\n$frontend").forEach { plugins ->
            writeNpmChecks()
            write("build.gradle.kts", read("build.gradle.kts").replace(npmChecks, plugins))
            val output = build("check", "--dry-run").output
            assertTrue(output.contains(":nodeSetup SKIPPED"), output)
            assertFalse(output.contains("npmChecksNodeSetup"), output)
        }
    }

    @Test
    fun downloadsEveryNodeWhenOnlySettingsMayDeclareRepositories() {
        declareSettingsRepositories()
        val floor = catalogVersion("node-v22-floor")
        writeNpmChecks(tools = "nodeVersion = \"$floor\"")
        val result = build("docsInstall", "toolsInstall")
        listOf("nodeSetup", "npmChecksNodeSetup$floor").forEach { result.assertOutcome(it, TaskOutcome.SUCCESS) }
    }

    @Test
    fun passesTheGradleProxyToNpm() {
        writeNpmProject("docs", "\"lint\": \"node -p process.env.HTTPS_PROXY\", \"format:check\": \"checks format\"")
        val inherited = System.getenv().keys.filter { it.contains("proxy", ignoreCase = true) }.toSet()
        val output = ConsumerBuild(projectDir, injectPlugins = true, unsetVariables = inherited)
            .succeedsOnce("docsLint", "-Dhttps.proxyHost=proxy.example", "-Dhttps.proxyPort=3128").output
        assertTrue(output.contains("\nhttp://proxy.example:3128\n"), output)
    }

    @Test
    fun runsWithoutAFrontEndAndKeepsNodeVersionsApart() {
        val floor = catalogVersion("node-v22-floor")
        writeNpmChecks(tools = "nodeVersion = \"$floor\"")
        val first = build("check")
        tasks.forEach { first.assertOutcome(it, TaskOutcome.SUCCESS) }
        assertTrue(first.output.contains("test on v$floor"), first.output)
        listOf("lint", "format").forEach { assertTrue(first.output.contains("$it on v${catalogVersion("node-runtime")}"), first.output) }
        val second = consumer.reusesCache("check")
        (tasks + "npmChecksNodeSetup$floor").forEach { second.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun suppliesNpmToScriptsOfASeparateNode() {
        val floor = catalogVersion("node-v22-floor")
        writeNpmProject("docs", "\"lint\": \"command -v npm && npm --version\"")
        writeNpmChecks(docs = "nodeVersion = \"$floor\"")
        val output = build("docsLint").output
        assertTrue(output.contains(Regex("""npm-checks/node-$floor/node-v$floor-\S+/bin/npm\n\d+\.""")), output)
    }

    @Test
    fun failsCheckWhenOneScriptFailsUntilItsSourceChanges() {
        build("check")
        write("docs/src/index.js", "debugger;\n")
        repeat(2) {
            val failed = consumer.failsOnce("Execution failed for task ':docsLint'", "check", "--continue")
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
        writeNpmChecks(docs = "sourcePatterns = listOf(\"src/**\")\nexcludePatterns = listOf(\"src/generated/**\")")
        build("check")
        listOf("docs/notes.txt", "docs/src/generated/a.js", "docs/node_modules/a.js", "packages/tools/node_modules/a.js").forEach { write(it, "\n") }
        val ignored = build("check")
        tasks.forEach { ignored.assertOutcome(it, TaskOutcome.UP_TO_DATE) }

        listOf("docs/.gitignore", ".editorconfig").forEach {
            write(it, "\n")
            build("docsLint").assertOutcome("docsLint", TaskOutcome.SUCCESS)
        }
        val lockfile = read("docs/package-lock.json")
        write("docs/package-lock.json", lockfile + "\n")
        val locked = build("check")
        listOf("docsInstall", "docsLint").forEach { locked.assertOutcome(it, TaskOutcome.SUCCESS) }
        locked.assertOutcome("toolsInstall", TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun rerunsScriptsWhenAnInstallInputChanges() {
        writeNpmChecks(docs = "sourcePatterns = listOf(\"src/**\")\ninstallInputs.from(\"patches\")")
        write("patches/checks.patch", "first\n")
        build("check")
        write("patches/checks.patch", "second\n")
        val patched = build("check")
        listOf("docsInstall", "docsLint", "docsFormatCheck").forEach { patched.assertOutcome(it, TaskOutcome.SUCCESS) }
        listOf("toolsInstall", "toolsTest").forEach { patched.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun ignoresTheBuildDirectoryOfAnNpmProjectInTheModuleRoot() {
        writeNpmProject(".", "\"lint\": \"checks lint\"")
        writeNpmChecks(docs = "}\nregister(\"root\") {\ndirectory = layout.projectDirectory\nscripts = listOf(\"lint\")")
        build("check", "--parallel").assertOutcome("rootLint", TaskOutcome.SUCCESS)
        write("build/other.txt", "\n")
        build("check", "--parallel").assertOutcome("rootLint", TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun passesInstallArguments() {
        writeNpmProject("docs", "\"lint\": \"checks lint\", \"format:check\": \"checks format\", \"postinstall\": \"exit 1\"")
        assertFailure("Execution failed for task ':docsInstall'")
        writeNpmChecks(docs = "installArgs = listOf(\"--ignore-scripts\")")
        build("docsInstall").assertOutcome("docsInstall", TaskOutcome.SUCCESS)
    }

    @Test
    fun failsWhenALockfileIsMissingOrOutdated() {
        write("docs/package-lock.json", "{ \"name\": \"fixture\", \"lockfileVersion\": 3, \"packages\": { \"\": { \"name\": \"fixture\" } } }\n")
        assertFailure("Execution failed for task ':docsInstall'")
        projectDir.resolve("docs/package-lock.json").deleteExisting()
        assertFailure("Execution failed for task ':docsInstall'")
    }

    @Test
    fun rejectsScriptsThatDoNotExistAndPatternsWithoutFiles() {
        writeNpmChecks(docs = "scripts.add(\"missing\")")
        assertFailure(":docsMissing cannot run the npm script 'missing' because")
        writeNpmChecks(docs = "sourcePatterns = listOf(\"source/**\")")
        assertFailure("has no source files. Set sourcePatterns to match files in")
    }

    @Test
    fun rejectsTaskNamesThatAreTaken() {
        writeNpmChecks(tools = "taskPrefix = \"docs\"")
        assertFailure("task docsInstall is registered by the installation of docs and by the installation of tools.")
        writeNpmChecks(docs = "scripts.add(\"format-check\")")
        assertFailure("task docsFormatCheck is registered by script 'format:check' of docs and by script 'format-check' of docs.")
        write("build.gradle.kts", read("build.gradle.kts").replace("format-check", "extra") + "tasks.register(\"docsLint\")\n")
        assertFailure("task docsLint is registered by another plugin or build script and by script 'lint' of docs.")
    }

    @Test
    fun rejectsTheDirectoryOfTheFrontEnd() {
        val frontend = "id(\"conventions.frontend\")"
        val script = buildScript("register(\"ui\") { directory = file(\"ui\"); scripts = listOf(\"lint\") }", frontend)
        val reversed = script.replace("\n$frontend", "").replace("plugins {", "plugins {\n$frontend")
        listOf(script, reversed).forEach {
            write("build.gradle.kts", it)
            assertFailure("Both the front end and npmChecks project ui of root project 'consumer' install the dependencies in")
        }
    }

    @Test
    fun rejectsDirectoriesOfOtherModules() {
        write("settings.gradle.kts", read("settings.gradle.kts") + "\ninclude(\"site\")\n")
        write("site/build.gradle.kts", buildScript("register(\"site\") { directory = file(\"../docs\"); scripts = listOf(\"lint\") }"))
        assertFailure("Both npmChecks project docs of root project 'consumer' and npmChecks project site of project ':site' install")
        val frontend = "plugins {\nalias(conventions.plugins.node.gradle)\nid(\"conventions.frontend\")\n}\n"
        write("site/build.gradle.kts", frontend + "frontend { directory = file(\"../docs\") }\n")
        assertFailure("Both npmChecks project docs of root project 'consumer' and the front end install")
    }

    @Test
    fun rejectsUnusableConfiguration() {
        mapOf(
            "register(\"docs\") { scripts = listOf(\"lint\") }" to "npmChecks project docs needs a directory and at least one script.",
            "register(\"docs\") { directory = file(\"docs\") }" to "npmChecks project docs needs a directory and at least one script.",
            "listOf(\"a\", \"b\").forEach { register(it) { directory = file(\"docs\"); scripts = listOf(\"lint\") } }" to
                "Both npmChecks project a of root project 'consumer' and npmChecks project b of root project 'consumer' install",
            "register(\"docs\") { directory = file(\"docs\"); scripts = listOf(\"lint\"); nodeVersion = \"22.9.0\" }" to
                "Node 22.9.0 does not meet a security floor.",
        ).forEach { (configuration, message) ->
            write("build.gradle.kts", buildScript(configuration))
            assertFailure(message)
        }
        writeNpmChecks()
        write("build.gradle.kts", read("build.gradle.kts") + "node { download = false }\n")
        assertFailure("node.download must stay true in root project 'consumer'.")
        write("build.gradle.kts", "plugins { id(\"conventions.npm-checks\") }\n")
        assertFailure("Apply the com.github.node-gradle.node plugin next to conventions.npm-checks")
    }

    private fun writeNpmChecks(docs: String = "", tools: String = "", plugins: String = "") = write(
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

    private fun assertFailure(message: String) {
        consumer.failsOnce(message, "check")
    }

    private fun declareSettingsRepositories() = write(
        "settings.gradle.kts",
        read("settings.gradle.kts") + "\ndependencyResolutionManagement { repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS }\n",
    )
}
