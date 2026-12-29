package conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText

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
        kover("sample/app" to mapOf(2 to 1, 3 to 1, 4 to 0))
        lcov("src/total.ts", 2 to 1, 3 to 1, 4 to 0)
    }

    @Test
    fun coveredChangesPassAndReuseTheConfigurationCache() {
        write(KOTLIN, "package sample.app\ntwo\nthree\n")
        write(FRONTEND, "line\ntwo\nthree\n")
        commit()
        assertPasses("4/4 changed lines covered (100%), minimum 80%")
        assertTrue(assertPasses("4/4 changed lines covered").output.contains("Configuration cache entry reused."))
        write(KOTLIN, "package sample.app\ntwo\nthree\nfour\n")
        assertFails("4/5 changed lines covered (80%), minimum 90%", floor = "90")
        assertPasses("4/5 changed lines covered (80%), minimum 80%", floor = "")
    }

    @Test
    fun uncoveredKotlinChangesFail() {
        write(KOTLIN, "package sample.app\ntwo\nthree\nfour\n")
        val output = assertFails("2/3 changed lines covered (66%)")
        assertTrue(output.contains("$KOTLIN has uncovered changed lines: 4"), output)
        kover("sample/app" to mapOf(2 to 1, 3 to 0, 4 to 1), "sample/app" to mapOf(2 to 0, 3 to 1, 4 to 0))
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
        writeBuild("kotlinReport = file(\"coverage/kover.xml\")", lcov = "")
        assertPasses("no coverable changed lines")
    }

    @Test
    fun untrackedFilesCountAndExcludedFilesDoNot() {
        write("src/main/kotlin/sample/app/New.kt", "package sample.app\ntwo\n")
        write("ui/src/total.test.ts", "one\ntwo\n")
        write("coverage/kover.xml", report("sample/app", "New.kt", mapOf(2 to 0)))
        assertFails("0/1 changed lines covered (0%)")
        lcov("src/total.test.ts", 1 to 0, 2 to 0)
        writeBuild("$REPORTS\nkotlinSources.exclude(\"**/New.kt\")")
        assertPasses("no coverable changed lines")
    }

    @Test
    fun sourceDirectoriesAreConfigurable() {
        write("src/app/kotlin/Main.kt", "package sample.app\ntwo\n")
        write("web/lib/total.ts", "one\n")
        write("coverage/kover.xml", report("sample/app", "Main.kt", mapOf(2 to 0)))
        lcov("lib/total.ts", 1 to 0)
        assertPasses("no coverable changed lines")
        writeBuild(
            """
            $REPORTS
            kotlinSources.srcDir("src/app/kotlin")
            frontendDirectory = file("web")
            frontendSources.srcDir("web/lib")
            """,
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
        write("coverage/kover.xml", report("sample/app", "Renamed.kt", (2..20).associateWith { 0 } + (21 to 1)))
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
        write("coverage/kover.xml", report("sample/app", "Café &quot;x&quot;.kt", mapOf(2 to 1, 3 to 0, 4 to 0, 5 to 0)))
        assertFails("1/2 changed lines covered (50%)")
    }

    @Test
    fun fileOutsideItsPackageDirectoryIsMeasured() {
        write("src/main/kotlin/Flat.kt", "package sample.`app`\ntwo\n")
        write("coverage/kover.xml", report("sample/app", "Flat.kt", mapOf(2 to 0)))
        assertFails("src/main/kotlin/Flat.kt has uncovered changed lines: 2")
        write("src/main/kotlin/Flat.kt", "val one = 1\n")
        write("coverage/kover.xml", report("", "Flat.kt", mapOf(1 to 0)))
        assertFails("src/main/kotlin/Flat.kt has uncovered changed lines: 1")
    }

    @Test
    fun missingOrEmptyReportsFail() {
        listOf("kover.xml", "lcov.info").forEach { name ->
            kover("sample/app" to mapOf(2 to 1))
            lcov("src/total.ts", 2 to 1)
            write("coverage/$name", "\n")
            assertFails("$name is missing or empty")
            projectDir.resolve("coverage/$name").deleteExisting()
            assertFails("$name is missing or empty")
        }
        writeBuild("", lcov = "")
        assertFails("diff-coverage has no report. Set kotlinReport or lcovReport.")
        lcov("src/total.ts", 2 to 1)
        writeBuild("")
        assertPasses("no coverable changed lines")
        write(KOTLIN, "package sample.app\ntwo\n")
        assertFails("diff-coverage has no Kotlin report, but $KOTLIN changed. Set kotlinReport.")
    }

    @Test
    fun enabledCheckNeedsAResolvableBaseRef() {
        writeBuild("$REPORTS\nbaseRef = \"absent\"")
        assertEquals(null, runner("check").build().task(":diffCoverage"))
        writeBuild("$REPORTS\nbaseRef = \"absent\"\ncheckEnabled = true")
        assertFails("cannot find the merge base of HEAD and base ref 'absent'", task = "check")
        writeBuild("$REPORTS\ncheckEnabled = true")
        assertEquals(TaskOutcome.SUCCESS, runner("check").build().task(":diffCoverage")!!.outcome)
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
        writeBuild("kotlinReport = file(\"../coverage/kover.xml\")", lcov = "", path = "app/build.gradle.kts")
        assertPasses("no coverable changed lines", task = ":app:diffCoverage")
        write("app/$KOTLIN", "package sample.app\ntwo\nthree\nfour\n")
        val output = assertFails("2/3 changed lines covered", task = ":app:diffCoverage")
        assertTrue(output.contains("app/$KOTLIN has uncovered changed lines: 4"), output)
    }

    @Test
    fun runsOnlyTheSelectedReportTasks() {
        val checkouts = ProducerCheckout(tempDir)
        val checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", tempDir.resolve("gradle-conventions"))
        write("gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx2g\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                includeBuild("$checkout")
                repositories { gradlePluginPortal() }
            }
            plugins {
                id("conventions.settings")
                id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
            }
            """.trimIndent(),
        )
        fun writeKotlinBuild(settings: String) = write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                alias(conventions.plugins.kover)
                id("conventions.kotlin-jvm")
                id("conventions.testing")
                id("conventions.diff-coverage")
            }
            kotlinJvm { javaVersion = 21 }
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
        writeKotlinBuild("lcovReport = layout.file(frontendTest.map { it.outputs.files.singleFile })")
        write(KOTLIN, "package sample.app\n\nclass Total {\n    fun one(): Int = 1\n}\n")
        val test = "package sample.app\nclass TotalTest : io.kotest.core.spec.style.FunSpec({\n    test(\"total\") { Total()CALL }\n})\n"
        write("src/test/kotlin/TotalTest.kt", test.replace("CALL", ".one()"))
        val passed = checkoutRunner().build()
        assertTrue(passed.output.contains("2/2 changed lines covered"), passed.output)
        listOf(":koverXmlReport", ":frontendTest").forEach { assertEquals(TaskOutcome.SUCCESS, passed.task(it)!!.outcome) }
        listOf(":check", ":checkDaemonHeap", ":koverVerify").forEach { assertEquals(null, passed.task(it), it) }
        assertTrue(checkoutRunner().build().output.contains("Configuration cache entry reused."))

        write("src/test/kotlin/TotalTest.kt", test.replace("CALL", ""))
        val failed = checkoutRunner().buildAndFail()
        assertTrue(failed.output.contains("$KOTLIN has uncovered changed lines: 4"), failed.output)

        write("coverage/kover.xml", report("sample/app", "Total.kt", mapOf(4 to 1)))
        writeKotlinBuild("kotlinReport = file(\"coverage/kover.xml\")")
        val selected = checkoutRunner().build()
        listOf(":koverXmlReport", ":test", ":frontendTest").forEach { assertEquals(null, selected.task(it), it) }
    }

    private fun writeBuild(
        settings: String = REPORTS,
        lcov: String = "lcovReport = file(\"coverage/lcov.info\")",
        path: String = "build.gradle.kts",
    ) = write(
        path,
        "plugins { id(\"conventions.diff-coverage\") }\ndiffCoverage {\nbaseRef = \"main\"\n$lcov\n${settings.trimIndent()}\n}\n",
    )

    private fun kover(vararg packages: Pair<String, Map<Int, Int>>) = write(
        "coverage/kover.xml",
        packages.joinToString("", "$DOCTYPE<report name=\"sample\">", "</report>") { (name, lines) -> packageElement(name, "Total.kt", lines) },
    )

    private fun report(name: String, file: String, lines: Map<Int, Int>): String =
        "$DOCTYPE<report name=\"sample\">${packageElement(name, file, lines)}</report>"

    private fun packageElement(name: String, file: String, lines: Map<Int, Int>): String =
        lines.entries.joinToString("", "<package name=\"$name\"><sourcefile name=\"$file\">", "</sourcefile></package>") { (line, covered) ->
            "<line nr=\"$line\" mi=\"1\" ci=\"$covered\" mb=\"0\" cb=\"0\"/>"
        }

    private fun lcov(source: String, vararg lines: Pair<Int, Int>) = write(
        "coverage/lcov.info",
        lines.joinToString("", "TN:\nSF:$source\n", "end_of_record\n") { (line, hits) -> "DA:$line,$hits\n" },
    )

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private fun assertPasses(message: String, task: String = "diffCoverage", floor: String? = null): BuildResult {
        val result = runner(task, floor).build()
        assertTrue(result.output.contains(message), result.output)
        return result
    }

    private fun assertFails(message: String, task: String = "diffCoverage", floor: String? = null): String {
        val output = runner(task, floor).buildAndFail().output
        assertTrue(output.contains(message), output)
        return output
    }

    private fun runner(task: String, floor: String? = null): GradleRunner = checkoutRunner(task, floor).withPluginClasspath()

    private fun checkoutRunner(task: String = "diffCoverage", floor: String? = null): GradleRunner {
        val environment = System.getenv() - "DIFF_COVERAGE_FLOOR" + listOfNotNull(floor?.let { "DIFF_COVERAGE_FLOOR" to it })
        return GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withEnvironment(environment)
            .withArguments(task, "--configuration-cache")
    }

    private fun commit() {
        git("add", "-A")
        git("commit", "-m", "change")
    }

    private fun git(vararg args: String) = ProducerCheckout(tempDir).git(projectDir, *args)

    private companion object {
        const val KOTLIN = "src/main/kotlin/sample/app/Total.kt"
        const val FRONTEND = "ui/src/total.ts"
        const val REPORTS = "kotlinReport = file(\"coverage/kover.xml\")"
        const val DOCTYPE = "<?xml version=\"1.0\" ?><!DOCTYPE report PUBLIC \"-//JACOCO//DTD Report 1.1//EN\" \"report.dtd\">"
    }
}
