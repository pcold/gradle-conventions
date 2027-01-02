package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class DiffCoveragePluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("project").createDirectories() }

    @BeforeEach
    fun writeProject() {
        write(".gitignore", ".gradle/\nbuild/\n.kotlin/\ncoverage/\n")
        write("settings.gradle.kts", "rootProject.name = \"sample\"\n")
        writeBuild()
        write(KOTLIN, "package sample.app\n")
        write(FRONTEND, "line\n")
        git("init", "-b", "main")
        git("config", "user.name", "dev")
        git("config", "user.email", "dev@example.com")
        commit()
        git("checkout", "-b", "work")
        kover("sample/app/Total.kt" to mapOf(2 to 1, 3 to 1, 4 to 0))
        lcov("src/total.ts", 2 to 1, 3 to 1, 4 to 0)
    }

    @Test
    fun coveredChangesPass() {
        write(KOTLIN, "package sample.app\ntwo\nthree\n")
        write(FRONTEND, "line\ntwo\nthree\n")
        commit()
        assertPasses("4/4 changed lines covered (100%), minimum 80%")
        write(KOTLIN, "package sample.app\ntwo\nthree\nfour\n")
        assertFails("4/5 changed lines covered (80%), minimum 90%", floor = "90")
        assertPasses("4/5 changed lines covered (80%), minimum 80%", floor = "")
    }

    @Test
    fun uncoveredKotlinChangesFail() {
        write(KOTLIN, "package sample.app\ntwo\nthree\nfour\n")
        val output = assertFails("2/3 changed lines covered (66%)")
        assertTrue(output.contains("$KOTLIN has uncovered changed lines: 4"), output)
        kover("sample/app/Total.kt" to mapOf(2 to 1, 3 to 0, 4 to 1), "sample/app/Total.kt" to mapOf(2 to 0, 3 to 1, 4 to 0))
        assertPasses("3/3 changed lines covered")
    }

    @Test
    fun uncoveredFrontendChangesFail() {
        write(FRONTEND, "line\ntwo\nthree\nfour\n")
        val expected = "$FRONTEND has uncovered changed lines: 4"
        assertFails(expected)
        listOf("./src/total.ts", FRONTEND, projectDir.resolve(FRONTEND).toString()).forEach {
            lcov(it, 2 to 1, 3 to 1, 4 to 0)
            assertFails(expected)
        }
        writeBuild(lcov = "")
        assertPasses("no coverable changed lines")
    }

    @Test
    fun untrackedFilesCountAndExcludedFilesDoNot() {
        write("src/main/kotlin/sample/app/New.kt", "package sample.app\ntwo\n")
        write("src/main/java/sample/app/Mixed.kt", "package sample.app\ntwo\n")
        kover("sample/app/New.kt" to mapOf(2 to 0), "sample/app/Mixed.kt" to mapOf(2 to 0))
        assertFails("0/2 changed lines covered (0%)")
        writeBuild("$REPORTS\nkotlinSources.exclude(\"**/New.kt\", \"**/Mixed.kt\")")
        listOf("test", "spec").forEach {
            write("ui/src/total.$it.ts", "one\ntwo\n")
            lcov("src/total.$it.ts", 1 to 0, 2 to 0)
            assertPasses("no coverable changed lines")
        }
    }

    @Test
    fun sourceDirectoriesAreConfigurable() {
        write("src/app/kotlin/Main.kt", "package sample.app\ntwo\n")
        write("web/lib/total.ts", "one\n")
        kover("sample/app/Main.kt" to mapOf(2 to 0))
        assertPasses("no coverable changed lines")
        lcov("lib/total.ts", 1 to 0)
        writeBuild(
            """
            $REPORTS
            kotlinSources.srcDir("src/app/kotlin")
            frontendSources.srcDir("web/lib")
            """,
            lcov = "lcovReports.put(\"web\", $LCOV_FILE)",
        )
        val output = assertFails("0/2 changed lines covered")
        assertTrue(output.contains("src/app/kotlin/Main.kt has") && output.contains("web/lib/total.ts has"), output)
    }

    @Test
    fun generatedFilesDoNotCount() {
        write(KOTLIN, "package sample.app\ntwo\nthree\nfour\n")
        listOf("linguist-generated", "linguist-generated=true").forEach {
            write(".gitattributes", "$KOTLIN $it\n")
            assertPasses("no coverable changed lines")
        }
        write(".gitattributes", "$KOTLIN -linguist-generated -diff\n")
        assertFails("2/3 changed lines covered")
    }

    @Test
    fun renamesCountOnlyChangedLines() {
        val lines = (2..20).joinToString("") { "line $it\n" }
        write(KOTLIN, "package sample.app\n$lines")
        commit()
        git("branch", "-f", "main")
        git("mv", KOTLIN, "src/main/kotlin/sample/app/Renamed.kt")
        write("src/main/kotlin/sample/app/Renamed.kt", "package sample.app\n${lines}added\n")
        commit()
        kover("sample/app/Renamed.kt" to (2..20).associateWith { 0 } + (21 to 1))
        git("config", "diff.renames", "false")
        assertPasses("1/1 changed lines covered")
    }

    @Test
    fun userDiffFormattingIsIgnored() {
        mapOf(
            "diff.mnemonicPrefix" to "true",
            "color.diff" to "always",
            "diff.external" to "false",
            "diff.interHunkContext" to "9",
            "diff.context" to "9",
        ).forEach { (name, value) -> git("config", name, value) }
        val name = "src/main/kotlin/sample/app/Café \"x\".kt"
        write(name, "package sample.app\none\ntwo\nthree\n")
        commit()
        git("branch", "-f", "main")
        write(name, "package sample.app\n++ added\ntwo\nthree\nfour\n")
        kover("sample/app/Café &quot;x&quot;.kt" to mapOf(2 to 1, 3 to 0, 4 to 0, 5 to 0))
        assertFails("1/2 changed lines covered (50%)")
    }

    @Test
    fun userGitSettingsDoNotChangeTheMeasuredLines() {
        val renamed = listOf("First", "Second")
        val body = (2..20).joinToString("") { "line $it\n" }
        renamed.forEach { write("src/main/kotlin/$it.kt", "package sample.app\n$it\n$body") }
        write(KOTLIN, "package sample.app\na\na\nd\n")
        write(FRONTEND, "val a\n\n  /**\n  one\n  end\n")
        commit()
        git("branch", "-f", "main")
        renamed.forEach {
            git("mv", "src/main/kotlin/$it.kt", "src/main/kotlin/${it}Renamed.kt")
            write("src/main/kotlin/${it}Renamed.kt", "package sample.app\n$it\n${body}added\n")
        }
        write(KOTLIN, "package sample.app\nd\na\na\n")
        write(FRONTEND, "val a\n\n  /**\n  two\n  end\n\n  /**\n  one\n  end\n")
        commit()
        val onlyLast = (1..21).associateWith { 0 } + (22 to 1)
        kover(
            "sample/app/Total.kt" to mapOf(2 to 1, 3 to 0, 4 to 0),
            *renamed.map { "sample/app/${it}Renamed.kt" to onlyLast }.toTypedArray(),
        )
        lcov("src/total.ts", 3 to 1, 4 to 1, 5 to 1, 6 to 1, 7 to 0)
        val settings = mapOf("diff.algorithm" to "patience", "diff.indentHeuristic" to "false", "diff.renameLimit" to "1")
        settings.forEach { (name, value) -> git("config", name, value) }
        val context = mapOf("GIT_DIFF_OPTS" to "--unified=3")
        assertPasses("7/7 changed lines covered (100%)", environment = context)
    }

    @Test
    fun kotlinFilesAreMatchedByTheirDeclaredPackage() {
        val header = "/* Covers src/**/*.kt in this package only.\n*/\n\n// package wrong.line\n@file:JvmName(\"package wrong.text\")\n"
        write("src/main/kotlin/Flat.kt", "package sample.`app`\ntwo\n")
        write("src/main/kotlin/Marked.kt", "\uFEFFpackage sample.app\ntwo\n")
        write("src/main/kotlin/Licensed.kt", "${header}package sample.app\nseven\n")
        write("src/main/kotlin/Rootless.kt", "val one = \"${"\\n".repeat(5000)}\"\nval two = \"\"\"\npackage wrong.raw\n\"\"\"\n")
        kover(
            "sample/app/Flat.kt" to mapOf(2 to 0),
            "sample/app/Marked.kt" to mapOf(2 to 0),
            "sample/app/Licensed.kt" to mapOf(7 to 0),
            "Rootless.kt" to mapOf(1 to 0),
        )
        assertFails("0/4 changed lines covered (0%)")
    }

    @Test
    fun missingOrEmptyReportsFail() {
        listOf("kover.xml", "lcov.info").forEach { name ->
            kover("sample/app/Total.kt" to mapOf(2 to 1))
            lcov("src/total.ts", 2 to 1)
            write("coverage/$name", "\n")
            assertFails("$name is missing or empty")
            projectDir.resolve("coverage/$name").deleteExisting()
            assertFails("$name is missing or empty")
        }
        writeBuild("", lcov = "")
        assertFails("diff-coverage has no report. Set kotlinReports or lcovReports.")
        lcov("src/total.ts", 2 to 1)
        writeBuild("")
        assertPasses("no coverable changed lines")
        write(KOTLIN, "package sample.app\ntwo\n")
        assertFails("diff-coverage has no Kotlin report for module ':', but $KOTLIN changed. Set kotlinReports.")
    }

    @Test
    fun enabledCheckNeedsAResolvableBaseRef() {
        writeBuild("$REPORTS\nbaseRef = \"absent\"")
        assertEquals(null, consumer(emptyMap()).succeeds("check").task(":diffCoverage"))
        writeBuild("$REPORTS\nbaseRef = \"absent\"\ncheckEnabled = true")
        assertFails("cannot find the merge base of HEAD and base ref 'absent'", task = "check")
        writeBuild("$REPORTS\ncheckEnabled = true")
        assertEquals(TaskOutcome.SUCCESS, consumer(ALWAYS_RUNS).succeeds("check").task(":diffCoverage")!!.outcome)
    }

    @Test
    fun minimumMustBeAPercentage() {
        listOf("101", "-1", "most").forEach { assertFails("from 0 to 100, but the floor is '$it'", floor = it) }
        writeBuild("$REPORTS\nminDiffCoverage = 101")
        assertFails("from 0 to 100, but the floor is '101'")
        write(KOTLIN, "package sample.app\ntwo\nthree\nfour\n")
        writeBuild("$REPORTS\nminDiffCoverage = 100")
        assertFails("2/3 changed lines covered (66%), minimum 100%")
        assertPasses("2/3 changed lines covered (66%), minimum 0%", floor = "0")
    }

    @Test
    fun moduleMeasuresOnlyItsOwnFiles() {
        write("settings.gradle.kts", "include(\"app\")\n")
        write("build.gradle.kts", "\n")
        write(KOTLIN, "package sample.app\ntwo\nthree\nfour\n")
        writeBuild(koverReport(":app", "../coverage/kover.xml"), lcov = "", path = "app/build.gradle.kts")
        assertPasses("no coverable changed lines", task = ":app:diffCoverage")
        write("app/$KOTLIN", "package sample.app\ntwo\nthree\nfour\n")
        val output = assertFails("2/3 changed lines covered", task = ":app:diffCoverage")
        assertTrue(output.contains("app/$KOTLIN has uncovered changed lines: 4"), output)
    }

    @Test
    fun nestedModulesAreMeasuredByTheirOwnReports() {
        writeModules("services", "services:api")
        write("services/src/main/java/Total.kt", "package sample.app\ntwo\n")
        write("services/api/$KOTLIN", "package sample.app\ntwo\n")
        write("services/api/src/app/kotlin/Main.kt", "package sample.app\ntwo\n")
        kover("sample/app/Total.kt" to mapOf(2 to 1), report = "coverage/services.xml")
        kover("sample/app/Total.kt" to mapOf(2 to 0), "sample/app/Main.kt" to mapOf(2 to 0), report = "coverage/api.xml")
        val reports = "${koverReport(":services", "coverage/services.xml")}\n${koverReport(":services:api", "coverage/api.xml")}"
        writeBuild(reports, lcov = "")
        val standard = assertFails("1/2 changed lines covered (50%)")
        assertTrue(standard.contains("services/api/$KOTLIN has uncovered changed lines: 2"), standard)
        writeBuild("$reports\nkotlinSources.srcDir(\"services/api/src/app/kotlin\")", lcov = "")
        val custom = assertFails("1/3 changed lines covered (33%)")
        assertTrue(custom.contains("services/api/src/app/kotlin/Main.kt has uncovered changed lines: 2"), custom)
    }

    @Test
    fun changedModuleNeedsItsOwnReport() {
        writeModules("services", "services:api")
        writeBuild("$REPORTS\n${koverReport(":services", "coverage/kover.xml")}", lcov = "")
        assertPasses("no coverable changed lines")
        write("services/api/$KOTLIN", "package sample.app\ntwo\n")
        assertFails("no Kotlin report for module ':services:api', but services/api/$KOTLIN changed. Set kotlinReports.")
        writeBuild(koverReport(":services:api", "coverage/api.xml"), lcov = "")
        assertFails("api.xml is missing or empty")
        writeBuild(koverReport("services:api", "coverage/kover.xml"), lcov = "")
        assertFails("kotlinReports names 'services:api', which is not the path of a module in this build.")
    }

    @Test
    fun sourceOutsideEveryModuleFails() {
        projectDir.resolve(".git").moveTo(tempDir.resolve(".git"))
        write("../shared/Main.kt", "package sample.app\ntwo\n")
        writeBuild("$REPORTS\nkotlinSources.srcDir(\"../shared\")", lcov = "")
        assertFails("shared/Main.kt, because no module of this build contains it.")
    }

    @Test
    fun mappedModuleIsMeasuredFromAnotherModule() {
        writeModules("report", "library")
        write("build.gradle.kts", "\n")
        write("library/$KOTLIN", "package sample.app\ntwo\n")
        kover("sample/app/Total.kt" to mapOf(2 to 0))
        writeBuild(koverReport(":library", "../coverage/kover.xml"), lcov = "", path = "report/build.gradle.kts")
        assertFails("library/$KOTLIN has uncovered changed lines: 2", task = ":report:diffCoverage")
    }

    @Test
    fun eachFrontendDirectoryHasItsOwnReport() {
        listOf("ui", "apps/admin").forEach { write("$it/src/total.ts", "line\ntwo\n") }
        lcov("src/total.ts", 2 to 1)
        lcov("src/total.ts", 2 to 0, report = "coverage/admin.info")
        writeBuild("$REPORTS\nlcovReports.put(\"apps/admin\", layout.projectDirectory.file(\"coverage/admin.info\"))")
        val output = assertFails("1/2 changed lines covered (50%)")
        assertTrue(output.contains("apps/admin/src/total.ts has uncovered changed lines: 2"), output)
    }

    @Test
    fun truncatedReportsFail() {
        listOf("kover.xml", "lcov.info").forEach { name ->
            kover("sample/app/Total.kt" to mapOf(2 to 1))
            lcov("src/total.ts", 2 to 1)
            val report = projectDir.resolve("coverage/$name")
            report.writeText(report.readText().trimEnd().dropLast(1))
            assertFails("$name is cut short or malformed.")
        }
    }

    @Test
    fun lcovReportMustMeasureAFileInTheCheckout() {
        val outside = tempDir.resolve("other/total.ts").apply { parent.createDirectories() }
        outside.writeText("line\n")
        listOf("src/absent.ts", outside.toString()).forEach {
            lcov(it, 1 to 1)
            assertFails("lcov.info measures no file of front-end directory 'ui' in this checkout.")
        }
        lcov("src/total.ts")
        assertFails("lcov.info measures no file of front-end directory 'ui' in this checkout.")
    }

    @Test
    fun lcovReportMustMeasureItsOwnFrontendDirectory() {
        write(FRONTEND, "line\ntwo\nthree\nfour\n")
        writeBuild(lcov = "lcovReports.put(\"web\", $LCOV_FILE)")
        listOf(FRONTEND, projectDir.resolve(FRONTEND).toString()).forEach {
            lcov(it, 2 to 1, 3 to 1, 4 to 0)
            assertFails("lcov.info measures no file of front-end directory 'web' in this checkout.")
        }
        write("web/src/other.ts", "line\n")
        assertFails("lcov.info measures no file of front-end directory 'web' in this checkout.")
    }

    @Test
    fun runsOnlyTheSelectedReportTasks() {
        write("gradle.properties", "conventions.version=0.1.0\ndaemonHeapFloor=640m\norg.gradle.jvmargs=-Xmx640m\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                includeBuild("${PinnedCheckout.path}")
                repositories { gradlePluginPortal() }
            }
            plugins {
                id("dev.pmcb.conventions.settings")
                id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
            }
            include("services", "services:api")
            """.trimIndent(),
        )
        fun writeKotlinModule(path: String, plugins: String = "") = write(
            "$path/build.gradle.kts",
            """
            plugins {
                id("org.jetbrains.kotlin.jvm")
                id("org.jetbrains.kotlinx.kover")
                id("dev.pmcb.conventions.kotlin-jvm")
                $plugins
            }
            kotlinJvm { javaVersion = 21 }
            """.trimIndent(),
        )
        writeKotlinModule("services")
        writeKotlinModule("services/api", "id(\"dev.pmcb.conventions.testing\")")
        fun writeRootBuild(settings: String) = write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.kover) apply false
                id("dev.pmcb.conventions.diff-coverage")
            }
            val frontendTest = tasks.register("frontendTest") {
                val report = layout.buildDirectory.file("lcov.info")
                outputs.file(report)
                doLast { report.get().asFile.writeText("SF:src/total.ts\nDA:1,1\nend_of_record\n") }
            }
            diffCoverage {
                baseRef = "main"
                $settings
            }
            """.trimIndent(),
        )
        writeRootBuild("lcovReports.put(\"ui\", layout.file(frontendTest.map { it.outputs.files.singleFile }))")
        write("services/api/$KOTLIN", "package sample.app\n\nclass Total {\n    fun one(): Int = 1\n}\n")
        write(
            "services/api/src/test/kotlin/TotalTest.kt",
            "package sample.app\nclass TotalTest : io.kotest.core.spec.style.FunSpec({\n    test(\"total\") { Total().one() }\n})\n",
        )
        val passed = pinnedConsumer(CoverageFixture.KOVER_DEPRECATIONS).succeeds("diffCoverage")
        assertTrue(passed.output.contains("2/2 changed lines covered"), passed.output)
        listOf(":services:koverXmlReport", ":services:api:koverXmlReport", ":frontendTest").forEach {
            assertEquals(TaskOutcome.SUCCESS, passed.task(it)!!.outcome, it)
        }
        listOf(":check", ":checkDaemonHeap", ":services:api:koverVerify").forEach { assertEquals(null, passed.task(it), it) }

        kover("sample/app/Total.kt" to mapOf(4 to 1))
        writeRootBuild(koverReport(":services:api", "coverage/kover.xml"))
        val selected = pinnedConsumer(CoverageFixture.CONFIGURATION_DEPRECATION).succeeds("diffCoverage")
        listOf(":services:api:koverXmlReport", ":services:api:test", ":frontendTest").forEach { assertEquals(null, selected.task(it), it) }
    }

    private fun writeModules(vararg modules: String) {
        write("settings.gradle.kts", modules.joinToString("\n") { "include(\"$it\")" })
        modules.forEach { write("${it.replace(':', '/')}/build.gradle.kts", "\n") }
    }

    private fun writeBuild(
        settings: String = REPORTS,
        lcov: String = "lcovReports.put(\"ui\", $LCOV_FILE)",
        path: String = "build.gradle.kts",
    ) = write(
        path,
        "plugins { id(\"dev.pmcb.conventions.diff-coverage\") }\ndiffCoverage {\nbaseRef = \"main\"\n$lcov\n${settings.trimIndent()}\n}\n",
    )

    private fun kover(vararg files: Pair<String, Map<Int, Int>>, report: String = "coverage/kover.xml") = write(
        report,
        files.joinToString("", "$DOCTYPE<report name=\"sample\">", "</report>") { (path, lines) ->
            val type = path.removeSuffix(".kt") + "Kt"
            val source = "<class name=\"$type\"/><sourcefile name=\"${path.substringAfterLast('/')}\">"
            val opening = "<package name=\"${type.substringBeforeLast('/')}\">$source"
            lines.entries.joinToString("", opening, "</sourcefile></package>") {
                "<line nr=\"${it.key}\" mi=\"1\" ci=\"${it.value}\" mb=\"0\" cb=\"0\"/>"
            }
        },
    )

    private fun lcov(source: String, vararg lines: Pair<Int, Int>, report: String = "coverage/lcov.info") = write(
        report,
        lines.joinToString("", "TN:\nSF:$source\n", "end_of_record\n") { (line, hits) -> "DA:$line,$hits\n" },
    )

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private fun assertPasses(
        message: String,
        task: String = "diffCoverage",
        floor: String? = null,
        environment: Map<String, String> = emptyMap(),
    ): BuildResult {
        val result = consumer(TASK_RUNS, floor, environment).succeeds(task)
        assertTrue(result.output.contains(message), result.output)
        return result
    }

    private fun assertFails(message: String, task: String = "diffCoverage", floor: String? = null): String =
        consumer(emptyMap(), floor).fails(message, task).output

    private fun pinnedConsumer(toleratedDeprecations: Map<String, String>) =
        consumer(TASK_RUNS, toleratedDeprecations = toleratedDeprecations, injectPlugins = false)

    private fun consumer(
        alwaysRuns: Map<String, String>,
        floor: String? = null,
        environment: Map<String, String> = emptyMap(),
        toleratedDeprecations: Map<String, String> = emptyMap(),
        injectPlugins: Boolean = true,
    ) = ConsumerBuild(
        projectDir,
        injectPlugins,
        environment + listOfNotNull(floor?.let { "DIFF_COVERAGE_FLOOR" to it }),
        alwaysRuns,
        toleratedDeprecations = toleratedDeprecations,
        unsetVariables = setOf("DIFF_COVERAGE_FLOOR"),
    )

    private fun commit() {
        git("add", "-A")
        git("commit", "-m", "change")
    }

    private fun git(vararg args: String) = ProducerCheckout(tempDir).git(projectDir, *args)

    companion object {
        private val TASK_RUNS = mapOf("diffCoverage" to "It reads git state that Gradle does not track.")
        val ALWAYS_RUNS = TASK_RUNS + ("check" to "It depends on diffCoverage.")
        private const val KOTLIN = "src/main/kotlin/sample/app/Total.kt"
        private const val FRONTEND = "ui/src/total.ts"
        private val REPORTS = koverReport(":", "coverage/kover.xml")
        private const val LCOV_FILE = "layout.projectDirectory.file(\"coverage/lcov.info\")"
        private fun koverReport(module: String, file: String) =
            "kotlinReports.put(\"$module\", layout.projectDirectory.file(\"$file\"))"
        private const val DOCTYPE = "<?xml version=\"1.0\" ?><!DOCTYPE report PUBLIC \"-//JACOCO//DTD Report 1.1//EN\" \"report.dtd\">"
    }
}
