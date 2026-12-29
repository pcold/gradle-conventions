package conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class FrontendPluginTest {
    @TempDir
    lateinit var projectDir: Path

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
        copyFrontend("ui")
    }

    @Test
    fun bundlesProductionBuildIntoResources() {
        writeBuild("frontend { resourcePath = \"static/app\" }", "java")
        val first = build("processResources", "check")
        listOf("uiInstall", "uiBuild", "uiTest", "uiLint", "uiFormatCheck").forEach { first.assertOutcome(it, TaskOutcome.SUCCESS) }
        assertTrue(projectDir.resolve("build/resources/main/static/app/greeting.js").exists())
        assertTrue(projectDir.resolve("ui/coverage/lcov.info").readText().contains("greeting.js"))

        val second = build("processResources", "check")
        assertTrue(second.output.contains("Configuration cache entry reused."), second.output)
        listOf("uiInstall", "uiBuild", "uiTest", "uiLint", "uiFormatCheck", "processResources")
            .forEach { second.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun leavesResourcesAloneByDefault() {
        writeBuild(plugin = "java")
        assertNull(build("processResources").task(":uiBuild"))
    }

    @Test
    fun failsCheckOnEachFrontendProblem() {
        val source = "ui/src/greeting.js"
        val original = projectDir.resolve(source).readText()
        mapOf(
            "uiTest" to "export const greeting = \"bye\";\n",
            "uiLint" to original + "debugger;\n",
            "uiFormatCheck" to original + "export const spaced = 1; \n",
        ).forEach { (broken, text) ->
            write(source, text)
            val result = buildAndFail("check", "--continue")
            listOf("uiTest", "uiLint", "uiFormatCheck").forEach {
                result.assertOutcome(it, if (it == broken) TaskOutcome.FAILED else TaskOutcome.SUCCESS)
            }
        }
    }

    @Test
    fun rerunsLintAfterTypeScriptConfigChange() {
        build("uiLint").assertOutcome("uiLint", TaskOutcome.SUCCESS)
        build("uiLint").assertOutcome("uiLint", TaskOutcome.UP_TO_DATE)
        write("ui/tsconfig.json", "{ \"compilerOptions\": { \"strict\": false } }\n")
        repeat(2) { buildAndFail("uiLint").assertOutcome("uiLint", TaskOutcome.FAILED) }
    }

    @Test
    fun discoversOptionalInputsAndIgnoresToolCaches() {
        build("uiFormatCheck")
        listOf(
            "ui/.gitignore",
            "ui/.prettierignore",
            "ui/eslint.config.js",
            "ui/prettier.config.js",
            "ui/vite.config.ts",
            "ui/tsconfig.app.json",
            "ui/public/robots.txt",
            ".editorconfig",
        ).forEach {
            write(it, "\n")
            build("uiFormatCheck").assertOutcome("uiFormatCheck", TaskOutcome.SUCCESS)
        }
        listOf("ui/.DS_Store", "ui/.eslintcache", "ui/tsconfig.tsbuildinfo", "ui/node_modules/.vite/results.json").forEach { write(it, "\n") }
        val result = build("uiFormatCheck")
        result.assertOutcome("uiInstall", TaskOutcome.UP_TO_DATE)
        result.assertOutcome("uiFormatCheck", TaskOutcome.UP_TO_DATE)
        projectDir.resolve("ui/index.html").deleteExisting()
        build("uiFormatCheck").assertOutcome("uiFormatCheck", TaskOutcome.SUCCESS)
    }

    @Test
    fun tracksInputsOutsideTheFrontendDirectory() {
        writeBuild(
            """
            frontend {
                extraInputs.from(fileTree("docs") { exclude("internal.md") })
                test.inputs.from("DESIGN.md")
            }
            """.trimIndent(),
        )
        listOf("DESIGN.md", "docs/guide.md", "docs/internal.md").forEach { write(it, "first\n") }
        build("check")

        write("docs/internal.md", "second\n")
        val ignored = build("check")
        listOf("uiTest", "uiLint").forEach { ignored.assertOutcome(it, TaskOutcome.UP_TO_DATE) }

        write("DESIGN.md", "second\n")
        val testOnly = build("check")
        testOnly.assertOutcome("uiTest", TaskOutcome.SUCCESS)
        testOnly.assertOutcome("uiLint", TaskOutcome.UP_TO_DATE)

        write("docs/guide.md", "second\n")
        val shared = build("check")
        listOf("uiTest", "uiLint").forEach { shared.assertOutcome(it, TaskOutcome.SUCCESS) }
        shared.assertOutcome("uiInstall", TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun configuresPathsScriptsAndArguments() {
        copyFrontend("web")
        val manifest = projectDir.resolve("web/package.json").readText()
            .replace("\"checks build\"", "\"checks build out\", \"postinstall\": \"exit 1\"")
            .replace("\"lint\"", "\"analyze\"")
            .replace("coverage/lcov.info", "reports/lcov.info")
        write("web/package.json", manifest)
        write("web/lib/extra.js", "first\n")
        writeBuild(
            """
            frontend {
                directory = layout.projectDirectory.dir("web")
                installArgs = listOf("--ignore-scripts")
                sourceDirs.from("web/lib")
                outputDir = directory.dir("out")
                lcovReport = directory.file("reports/lcov.info")
                additionalTestOutputs.from("web/test-report")
                lint.script = "analyze"
            }
            """.trimIndent(),
        )
        build("check", "uiBuild")
        assertTrue(projectDir.resolve("web/out/greeting.js").exists())
        build("check").assertOutcome("uiTest", TaskOutcome.UP_TO_DATE)

        projectDir.resolve("web/test-report").toFile().deleteRecursively()
        val restored = build("check")
        restored.assertOutcome("uiTest", TaskOutcome.SUCCESS)
        restored.assertOutcome("uiLint", TaskOutcome.UP_TO_DATE)

        projectDir.resolve("web/reports/lcov.info").deleteExisting()
        build("check").assertOutcome("uiTest", TaskOutcome.SUCCESS)

        write("web/lib/extra.js", "second\n")
        build("check").assertOutcome("uiLint", TaskOutcome.SUCCESS)
    }

    @Test
    fun failsWhenScriptsWriteElsewhere() {
        writeBuild("frontend { resourcePath = \"static\" }", "java")
        build("processResources", "uiTest")
        val manifest = projectDir.resolve("ui/package.json").readText()
        write("ui/package.json", manifest.replace("checks build", "checks build out").replace("coverage/lcov.info", "lcov.info"))
        repeat(2) {
            val result = buildAndFail("processResources", "uiTest", "--continue")
            result.assertOutcome("uiBuild", TaskOutcome.FAILED)
            result.assertOutcome("uiTest", TaskOutcome.FAILED)
            assertNull(result.task(":processResources"))
            listOf("outputDir", "lcovReport").forEach {
                assertTrue(result.output.contains("Set frontend.$it to the path the script writes."), result.output)
            }
        }
    }

    @Test
    fun clearsEarlierBundleBeforeBuilding() {
        build("uiBuild")
        write("ui/dist/stale.js", "stale\n")
        write("ui/eslint.config.js", "\n")
        build("uiBuild").assertOutcome("uiBuild", TaskOutcome.SUCCESS)
        assertFalse(projectDir.resolve("ui/dist/stale.js").exists())
        assertTrue(projectDir.resolve("ui/dist/greeting.js").exists())
    }

    @Test
    fun refusesToClearInputs() {
        write("ui/src/app/page.js", "\n")
        write("ui/public/build/page.js", "\n")
        listOf("directory", "directory.dir(\"src\")", "directory.dir(\"src/app\")", "directory.dir(\"public/build\")").forEach { output ->
            writeBuild("frontend { outputDir = $output }")
            val result = buildAndFail("uiBuild")
            assertTrue(result.output.contains("overlaps the inputs of uiBuild."), result.output)
            listOf("src/greeting.js", "src/app/page.js", "public/build/page.js")
                .forEach { assertTrue(projectDir.resolve("ui/$it").exists(), it) }
        }
    }

    @Test
    fun refusesToClearConfigurationFileAsReport() {
        writeBuild("frontend { lcovReport = directory.file(\"package.json\") }")
        val manifest = projectDir.resolve("ui/package.json").readText()
        val result = buildAndFail("uiTest")
        assertTrue(result.output.contains("overlaps the inputs of uiTest."), result.output)
        assertEquals(manifest, projectDir.resolve("ui/package.json").readText())
    }

    @Test
    fun keepsSettingsRepositoriesInKotlinModule(@TempDir checkoutDir: Path) {
        val checkouts = ProducerCheckout(checkoutDir)
        val checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", checkoutDir.resolve("gradle-conventions"))
        write("gradle.properties", "conventions.version=0.1.0\n")
        write("src/main/kotlin/Greeting.kt", "val greeting = listOf(1).map { it + 1 }\n")
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                alias(conventions.plugins.node.gradle)
                id("conventions.kotlin-jvm")
                id("conventions.frontend")
            }
            kotlinJvm { javaVersion = 21 }
            """.trimIndent(),
        )
        listOf("PREFER_PROJECT", "PREFER_SETTINGS", "FAIL_ON_PROJECT_REPOS").forEach { mode ->
            write(
                "settings.gradle.kts",
                """
                pluginManagement {
                    includeBuild("$checkout")
                    repositories { gradlePluginPortal() }
                }
                plugins { id("conventions.settings") }
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.$mode
                    repositories { mavenCentral() }
                }
                """.trimIndent(),
            )
            listOf(".gradle", "build").forEach { projectDir.resolve(it).toFile().deleteRecursively() }
            val result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withArguments("compileKotlin", "uiLint", "--configuration-cache")
                .build()
            listOf("nodeSetup", "compileKotlin", "uiLint").forEach { result.assertOutcome(it, TaskOutcome.SUCCESS) }
        }
    }

    @Test
    fun downloadsNodeBesideProjectRepositories() {
        declareSettingsRepositories("repositories { mavenCentral() }")
        writeBuild("repositories { mavenCentral() }")
        build("uiInstall").assertOutcome("nodeSetup", TaskOutcome.SUCCESS)
    }

    @Test
    fun downloadsNodeWhenOnlySettingsMayDeclareRepositories() {
        declareSettingsRepositories("repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS")
        build("uiInstall").assertOutcome("nodeSetup", TaskOutcome.SUCCESS)
    }

    @Test
    fun rejectsNodeMirrorOutsideSettingsRepositories() {
        declareSettingsRepositories("repositories { mavenCentral() }")
        val mirror = "node { distBaseUrl = \"https://example.com/node\" }"
        writeBuild(mirror)
        val later = buildAndFail("help").output
        assertTrue(later.contains("cannot be changed any further"), later)

        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.node.gradle)
                id("conventions.frontend") apply false
            }
            $mirror
            apply(plugin = "conventions.frontend")
            """.trimIndent(),
        )
        val earlier = buildAndFail("help").output
        assertTrue(earlier.contains("Declare the Node mirror as a repository in the settings file"), earlier)
    }

    @Test
    fun toleratesDirectoriesThatVanishBesideTheConfiguration() {
        projectDir.resolve("ui/vanished").createSymbolicLinkPointingTo(projectDir.resolve("missing"))
        val result = build("check", "uiBuild")
        listOf("uiBuild", "uiTest", "uiLint", "uiFormatCheck").forEach { result.assertOutcome(it, TaskOutcome.SUCCESS) }
    }

    @Test
    fun reinstallsAfterInstallInputChange() {
        writeBuild("frontend { installInputs.from(\"ui/patches\") }")
        write("ui/patches/fix.patch", "first\n")
        build("uiLint")
        write("ui/patches/fix.patch", "second\n")
        val result = build("uiLint")
        listOf("uiInstall", "uiLint").forEach { result.assertOutcome(it, TaskOutcome.SUCCESS) }
    }

    @Test
    fun ignoresFilesThatScriptsWriteBesideTheConfiguration() {
        writeBuild(
            """
            frontend {
                lcovReport = directory.file("coverage.lcov")
                ignoredFiles.addAll("coverage.lcov", "junit.xml")
            }
            """.trimIndent(),
        )
        val manifest = projectDir.resolve("ui/package.json").readText()
        write("ui/package.json", manifest.replace("coverage/lcov.info", "coverage.lcov"))
        build("check", "uiBuild")
        listOf("ui/junit.xml", "ui/.eslintcache").forEach { write(it, "changed\n") }
        val result = build("check", "uiBuild")
        listOf("uiBuild", "uiTest", "uiLint", "uiFormatCheck").forEach { result.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun failsWithoutLockfile() {
        projectDir.resolve("ui/package-lock.json").deleteExisting()
        buildAndFail("check").assertOutcome("uiInstall", TaskOutcome.FAILED)
    }

    @Test
    fun sharesNodeAndInstallWithOtherTasks() {
        writeBuild(
            """
            frontend { nodeVersion = "22.23.2" }
            node { npmVersion = "11.0.0" }
            tasks.register<Exec>("printVersion") {
                val node = frontend.nodeExecutable
                inputs.property("node", node)
                commandLine("echo")
                doFirst { commandLine(node.get(), "--version") }
            }
            """.trimIndent(),
        )
        val manifest = projectDir.resolve("ui/package.json").readText()
        write("ui/package.json", manifest.replace("checks lint", "node --version && npm --version"))
        val versions = build("uiLint").output
        assertTrue(versions.contains(Regex("(?m)^v22\\.23\\.2\n11\\.0\\.0$")), versions)

        val result = build("printVersion")
        assertTrue(result.output.contains("v22.23.2"), result.output)
        assertEquals(1, result.tasks.count { it.path == ":nodeSetup" })
        assertEquals(1, result.tasks.count { it.path == ":uiInstall" })
        assertNull(result.task(":npmInstall"))
    }

    @Test
    fun passesGradleProxyAndExtraArgumentsToNpm() {
        writeBuild("tasks.named<Exec>(\"uiLint\") { args(\"--\", \"extra\") }")
        val manifest = projectDir.resolve("ui/package.json").readText()
        val print = "node -p \\\"[process.env.HTTPS_PROXY, process.env.NO_PROXY, process.argv[1]].join(' ')\\\""
        write("ui/package.json", manifest.replace("checks lint", print))
        build("uiInstall")
        val proxy = listOf("proxyHost=proxy.example", "proxyPort=3128", "proxyUser=user", "proxyPassword=p@ss").map { "-Dhttps.$it" }
        val output = runner("uiLint", "-Dhttp.nonProxyHosts=localhost|*.example.com", *proxy.toTypedArray())
            .withEnvironment(System.getenv().filterKeys { !it.contains("proxy", ignoreCase = true) } + ("GOPROXY" to "direct"))
            .build().output
        assertTrue(output.contains("http://user:p%40ss@proxy.example:3128 localhost,.example.com extra"), output)
    }

    @Test
    fun requiresTaskPrefixForSecondModule() {
        write("settings.gradle.kts", projectDir.resolve("settings.gradle.kts").readText() + "\ninclude(\"admin\")\n")
        write("admin/build.gradle.kts", projectDir.resolve("build.gradle.kts").readText())
        copyFrontend("admin/ui")
        val output = buildAndFail("help").output
        assertTrue(output.contains("Projects : and :admin register front-end tasks with the same names."), output)

        write("admin/gradle.properties", "conventions.frontend.taskPrefix=admin\n")
        val result = build("check")
        result.assertOutcome("uiLint", TaskOutcome.SUCCESS)
        result.assertOutcome("admin:adminUiLint", TaskOutcome.SUCCESS)
        assertFalse(result.tasks.any { it.path == ":admin:uiLint" })
        assertTrue(build("check").output.contains("Configuration cache entry reused."))
    }

    private fun declareSettingsRepositories(content: String) {
        val settings = projectDir.resolve("settings.gradle.kts").readText()
        write("settings.gradle.kts", "$settings\ndependencyResolutionManagement { $content }\n")
    }

    @Test
    fun supportsModulesWithDifferentPluginBlocks(@TempDir checkoutDir: Path) {
        val checkouts = ProducerCheckout(checkoutDir)
        val checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", checkoutDir.resolve("gradle-conventions"))
        write("gradle.properties", "conventions.version=0.1.0\n")
        write("build.gradle.kts", "")
        val kotlin = listOf("alias(conventions.plugins.kotlin.jvm)", "id(\"conventions.kotlin-jvm\")")
        val frontend = listOf("alias(conventions.plugins.node.gradle)", "id(\"conventions.frontend\")")
        mapOf("app" to kotlin + frontend, "admin" to frontend, "site" to frontend.reversed()).forEach { (module, plugins) ->
            write("$module/build.gradle.kts", "plugins {\n${plugins.joinToString("\n")}\n}\n")
            copyFrontend("$module/ui")
        }
        val runner = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withArguments("uiLint", "adminUiLint", "siteUiLint", "--configuration-cache", "--stacktrace")

        val importedCatalog = """
            dependencyResolutionManagement.versionCatalogs.create("conventions") {
                from(files("$checkout/gradle/conventions.versions.toml"))
                version("gradle-conventions", "0.1.0")
            }
        """.trimIndent()
        listOf("plugins { id(\"conventions.settings\") }", importedCatalog).forEach { catalog ->
            write(
                "settings.gradle.kts",
                """
                pluginManagement {
                    includeBuild("$checkout")
                    repositories { gradlePluginPortal() }
                }
                """.trimIndent() + "\n$catalog\ninclude(\"app\", \"admin\", \"site\")\n",
            )
            listOf("app", "admin", "site").forEach { projectDir.resolve("$it/build").toFile().deleteRecursively() }
            listOf("admin", "site").forEach { projectDir.resolve("$it/gradle.properties").deleteIfExists() }
            val clash = runner.buildAndFail().output
            assertTrue(clash.contains("register front-end tasks with the same names."), clash)
            listOf("admin", "site").forEach { write("$it/gradle.properties", "conventions.frontend.taskPrefix=$it\n") }
            val result = runner.build()
            listOf("app:uiLint", "admin:adminUiLint", "site:siteUiLint").forEach { result.assertOutcome(it, TaskOutcome.SUCCESS) }
            assertTrue(runner.build().output.contains("Configuration cache entry reused."))
        }
    }

    private fun copyFrontend(directory: String) {
        val fixture = Path.of(javaClass.getResource("/frontend")!!.toURI())
        fixture.toFile().copyRecursively(projectDir.resolve(directory).toFile())
    }

    private fun writeBuild(configuration: String = "", plugin: String = "base") = write(
        "build.gradle.kts",
        """
        plugins {
            `$plugin`
            id("conventions.frontend")
            alias(conventions.plugins.node.gradle)
        }
        """.trimIndent() + "\n$configuration\n",
    )

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private fun BuildResult.assertOutcome(task: String, expected: TaskOutcome) =
        assertEquals(expected, task(":$task")?.outcome, "$task\n$output")

    private fun build(vararg arguments: String): BuildResult = runner(*arguments).build()

    private fun buildAndFail(vararg arguments: String): BuildResult = runner(*arguments).buildAndFail()

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir.toFile())
        .withPluginClasspath()
        .withArguments(*arguments, "--configuration-cache", "--stacktrace")
}
