package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.pinned
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class CoveragePluginTest {
    @TempDir
    lateinit var projectDir: Path

    @BeforeEach
    fun writeBuild() {
        write("gradle.properties", "conventions.version=0.1.0\ndaemonHeapFloor=1g\norg.gradle.jvmargs=-Xmx1g\n")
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
            include("a", "b")
            """,
        )
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.kover) apply false
            }
            """,
        )
        listOf("a", "b").forEach { writeModule(it) }
    }

    @Test
    fun appliesMinimumPerModuleAndWritesReports() {
        val passed = build("check")
        listOf("a", "b").forEach { module ->
            assertEquals(TaskOutcome.SUCCESS, passed.task(":$module:koverVerify")!!.outcome, passed.output)
            assertTrue(xmlReport(module).readText().contains("<class name=\"sample/Sample\""))
            assertFalse(htmlReport(module).exists())
        }

        writeModule("a", "coverage { htmlReportEnabled = true }")
        writeModule("b", "coverage { minLineCoverage = 95 }")
        xmlReport("b").deleteExisting()
        val failed = assertFails("expected minimum is 95", "check", "--continue")
        assertEquals(TaskOutcome.SUCCESS, failed.task(":a:koverVerify")!!.outcome, failed.output)
        assertEquals(TaskOutcome.FAILED, failed.task(":b:koverVerify")!!.outcome, failed.output)
        assertTrue(htmlReport("a").exists())
        assertFalse(htmlReport("b").exists())
        assertTrue(xmlReport("b").exists())
    }

    @Test
    fun excludesPackagesClassesAndAnnotations() {
        write("a/src/main/kotlin/Marker.kt", "package sample\ninterface Markers {\n    annotation class Marker\n}\n")
        write("a/src/main/kotlin/Marked.kt", untested("sample", "Marked", "@Markers.Marker "))
        write("a/src/main/kotlin/Launcher.kt", untested("sample", "Launcher") + "class Launchpad {\n    companion object { fun three(): Int = 3 }\n}\n")
        write("a/src/main/kotlin/Bench.kt", untested("sample.bench.nested", "Bench"))
        write("a/src/main/kotlin/Tables.kt", untested("sample.generated", "Tables"))
        val exclusions = listOf(
            "coverage { excludedAnnotations.add(\"sample.Markers\\\$Marker\") }",
            "coverage { excludedClasses.add(\"sample.Launch*\") }",
            "coverage { excludedPackages.add(\"sample.bench\") }",
            "GeneratedPackages.of(project).add(\"sample.generated\")",
        )
        exclusions.forEach { omitted ->
            writeModule("a", "coverage { minLineCoverage = 90 }\n" + (exclusions - omitted).joinToString("\n"))
            assertFails("expected minimum is 90", ":a:check")
        }
        writeModule("a", "coverage { minLineCoverage = 90 }\n" + exclusions.joinToString("\n"))
        build(":a:check")
        val report = xmlReport("a").readText()
        listOf("Marked", "Launch", "bench/nested/Bench", "generated/Tables").forEach { assertFalse(report.contains("<class name=\"sample/$it"), report) }
    }

    @Test
    fun keepsPackagesRegisteredBeforeThePluginIsApplied() {
        write("a/src/main/kotlin/Tables.kt", untested("sample.generated", "Tables"))
        assertFails("expected minimum is 85", ":a:check")
        write(
            "build.gradle.kts",
            """
            import conventions.GeneratedPackages
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.kover) apply false
                id("conventions.coverage") apply false
            }
            subprojects { GeneratedPackages.of(this).add("sample.generated") }
            """,
        )
        build(":a:check")
    }

    @Test
    fun failsWithoutTestsAndWritesReport() {
        projectDir.resolve("a/src/test/kotlin/SampleTest.kt").deleteExisting()
        assertFails("lines covered percentage is 0", ":a:check", "--continue")
        assertTrue(xmlReport("a").readText().contains("<class name=\"sample/Sample\""))

        listOf("main/kotlin/Sample.kt", "test/kotlin/SampleTest.kt").forEach { projectDir.resolve("b/src/$it").deleteExisting() }
        build(":b:check")
        assertTrue(xmlReport("b").exists())
    }

    @Test
    fun measuresOnlyProductionSourceSets() {
        val sources = """
            val integrationTest = sourceSets.create("integrationTest") {
                compileClasspath += sourceSets.main.get().output
                runtimeClasspath += sourceSets.main.get().output
            }
            configurations["integrationTestImplementation"].extendsFrom(configurations.testImplementation.get())
            configurations["integrationTestRuntimeOnly"].extendsFrom(configurations.testRuntimeOnly.get())
            tasks.register<Test>("integrationTest") {
                testClassesDirs = integrationTest.output.classesDirs
                classpath = integrationTest.runtimeClasspath
            }
            sourceSets.create("fixtures")
            kover.currentProject.sources.excludedSourceSets = setOf("fixtures")
        """.trimIndent()
        write("a/src/fixtures/kotlin/Fixture.kt", untested("sample", "Fixture"))
        val lines = (1..MANY).joinToString("\n") { "        check(Sample().value1() == 1)" }
        write(
            "a/src/integrationTest/kotlin/ManyTest.kt",
            "package sample\nclass ManyTest : io.kotest.core.spec.style.FunSpec({\n    test(\"many\") {\n$lines\n    }\n})\n",
        )
        writeModule("a", "$sources\ncoverage { minLineCoverage = 95 }")
        val failed = assertFails("expected minimum is 95", ":a:check")
        assertEquals(TaskOutcome.SUCCESS, failed.task(":a:integrationTest")!!.outcome, failed.output)
        val report = xmlReport("a").readText()
        listOf("ManyTest", "Fixture").forEach { assertFalse(report.contains(it), report) }

        writeModule("a", sources)
        build(":a:check")
    }

    @Test
    fun keepsMinimumAndExclusionsWhenModuleConfiguresKover() {
        writeModule(
            "a",
            """
            coverage { minLineCoverage = 95 }
            kover.reports {
                verify { warningInsteadOfFailure = true }
                total {
                    filters { excludes { classes("sample.Other") } }
                    verify { rule("Weaker") { minBound(10) } }
                }
            }
            coverage { excludedClasses.add("sample.Launcher") }
            """,
        )
        listOf("Launcher", "Other").forEach { write("a/src/main/kotlin/$it.kt", untested("sample", it)) }
        assertFails("expected minimum is 95", ":a:check")
        val report = xmlReport("a").readText()
        listOf("Launcher", "Other").forEach { assertFalse(report.contains("/$it\""), report) }
    }

    @Test
    fun rejectsInvalidSettings() {
        listOf(0, 100).forEach {
            writeModule("a", "coverage { minLineCoverage = $it }")
            build("help")
        }
        listOf(-1, 101).forEach {
            writeModule("a", "coverage { minLineCoverage = $it }")
            assertFails("minLineCoverage in project ':a' must be between 0 and 100, but it is $it.", "help")
        }
        write("build.gradle.kts", "plugins { alias(conventions.plugins.kotlin.jvm) apply false }")
        writeModule("a")
        assertFails("Add the org.jetbrains.kotlinx.kover plugin with a version to the plugins block of project ':a'.", "help")
    }

    private fun writeModule(name: String, settings: String = "") {
        write(
            "$name/build.gradle.kts",
            """
            import conventions.GeneratedPackages
            plugins {
                id("conventions.kotlin-jvm")
                id("conventions.testing")
                id("conventions.coverage")
            }
            kotlinJvm { javaVersion = 21 }
            """.trimIndent() + "\n" + settings.trimIndent(),
        )
        val functions = (1..TESTED + 1).joinToString("\n") { "    fun value$it(): Int = $it" }
        write("$name/src/main/kotlin/Sample.kt", "package sample\nclass Sample {\n$functions\n}\n")
        val calls = (1..TESTED).joinToString("\n") { "        Sample().value$it()" }
        write(
            "$name/src/test/kotlin/SampleTest.kt",
            "package sample\nclass SampleTest : io.kotest.core.spec.style.FunSpec({\n    test(\"values\") {\n$calls\n    }\n})\n",
        )
    }

    private fun untested(packageName: String, name: String, annotation: String = ""): String =
        "package $packageName\n${annotation}class $name {\n    fun one(): Int = 1\n    fun two(): Int = 2\n}\n"

    private fun xmlReport(module: String): Path = projectDir.resolve("$module/build/reports/kover/report.xml")

    private fun htmlReport(module: String): Path = projectDir.resolve("$module/build/reports/kover/html/index.html")

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    private fun build(vararg arguments: String): BuildResult =
        if (arguments.any { it.endsWith("check") }) {
            consumer(KotlinJvmPluginTest.ALWAYS_RUNS + ALWAYS_RUNS).succeeds(*arguments)
        } else {
            consumer(toleratedDeprecations = CONFIGURATION_DEPRECATION).succeeds(*arguments)
        }

    private fun assertFails(message: String, vararg arguments: String): BuildResult = consumer().fails(message, *arguments)

    private fun consumer(
        alwaysRuns: Map<String, String> = emptyMap(),
        toleratedDeprecations: Map<String, String> = KOVER_DEPRECATIONS,
    ) = ConsumerBuild(projectDir, alwaysRuns = alwaysRuns, toleratedDeprecations = toleratedDeprecations)

    companion object {
        val ALWAYS_RUNS = mapOf(
            "koverVerify" to "Kover never marks it up to date.",
            "check" to "It depends on koverVerify.",
        )
        private val CONFIGURATION_DEPRECATION = mapOf(
            "The Configuration.setVisible(boolean) method has been deprecated. " +
                "This is scheduled to be removed in Gradle 11." to "SCA-349",
        )
        val KOVER_DEPRECATIONS = CONFIGURATION_DEPRECATION +
            ("The Task.getAnt() method has been deprecated. This is scheduled to be removed in Gradle 10." to "SCA-349")
        private const val TESTED = 9
        private const val MANY = 40

        @TempDir
        @JvmStatic
        lateinit var checkoutDir: Path

        private lateinit var checkout: Path

        @BeforeAll
        @JvmStatic
        fun checkOutPlugins() {
            checkout = ProducerCheckout(checkoutDir).pinned(checkoutDir)
        }
    }
}
