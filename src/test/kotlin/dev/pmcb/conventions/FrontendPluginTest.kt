package dev.pmcb.conventions

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists

class FrontendPluginTest : FrontendFixture() {
    @Test
    fun bundlesProductionBuildIntoResources() {
        writeBuild("frontend { resourcePath = \"static/app\" }", "java")
        val first = consumer.succeeds("processResources", "check")
        listOf("uiInstall", "uiBuild", "uiTest", "uiLint", "uiFormatCheck").forEach { first.assertOutcome(it, TaskOutcome.SUCCESS) }
        assertTrue(projectDir.resolve("build/resources/main/static/app/greeting.js").exists())
        assertTrue(read("ui/coverage/lcov.info").contains("greeting.js"))

        val second = build("processResources", "check")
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
        val original = read(source)
        mapOf(
            "uiTest" to "export const greeting = \"bye\";\n",
            "uiLint" to original + "debugger;\n",
            "uiFormatCheck" to original + "export const spaced = 1; \n",
        ).forEach { (broken, text) ->
            write(source, text)
            val result = consumer.fails("Execution failed for task ':$broken'", "check", "--continue")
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
        consumer.fails("strict is required", "uiLint").assertOutcome("uiLint", TaskOutcome.FAILED)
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
        val manifest = read("web/package.json")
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
        val manifest = read("ui/package.json")
        write("ui/package.json", manifest.replace("checks build", "checks build out").replace("coverage/lcov.info", "lcov.info"))
        listOf("outputDir", "lcovReport").forEach { setting ->
            val message = "Set frontend.$setting to the path the script writes."
            val result = consumer.fails(message, "processResources", "uiTest", "--continue")
            listOf("uiBuild", "uiTest").forEach { result.assertOutcome(it, TaskOutcome.FAILED) }
            assertNull(result.task(":processResources"))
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
            consumer.fails("overlaps the inputs of uiBuild.", "uiBuild")
            listOf("src/greeting.js", "src/app/page.js", "public/build/page.js")
                .forEach { assertTrue(projectDir.resolve("ui/$it").exists(), it) }
        }
    }

    @Test
    fun refusesToClearConfigurationFileAsReport() {
        writeBuild("frontend { lcovReport = directory.file(\"package.json\") }")
        val manifest = read("ui/package.json")
        consumer.fails("overlaps the inputs of uiTest.", "uiTest")
        assertEquals(manifest, read("ui/package.json"))
    }

    @Test
    fun toleratesDirectoriesThatVanishBesideTheConfiguration() {
        projectDir.resolve("ui/vanished").createSymbolicLinkPointingTo(projectDir.resolve("missing"))
        val result = consumer.succeeds("check", "uiBuild")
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
        val manifest = read("ui/package.json")
        write("ui/package.json", manifest.replace("coverage/lcov.info", "coverage.lcov"))
        build("check", "uiBuild")
        listOf("ui/junit.xml", "ui/.eslintcache").forEach { write(it, "changed\n") }
        val result = build("check", "uiBuild")
        listOf("uiBuild", "uiTest", "uiLint", "uiFormatCheck").forEach { result.assertOutcome(it, TaskOutcome.UP_TO_DATE) }
    }

    @Test
    fun failsWithoutLockfile() {
        projectDir.resolve("ui/package-lock.json").deleteExisting()
        consumer.fails("Execution failed for task ':uiInstall'", "check").assertOutcome("uiInstall", TaskOutcome.FAILED)
    }
}
