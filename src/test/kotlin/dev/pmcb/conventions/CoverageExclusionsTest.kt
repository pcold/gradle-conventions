package dev.pmcb.conventions

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.io.path.readText

class CoverageExclusionsTest : CoverageFixture() {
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
            import dev.pmcb.conventions.GeneratedPackages
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.kover) apply false
                id("dev.pmcb.conventions.coverage") apply false
            }
            subprojects { GeneratedPackages.of(this).add("sample.generated") }
            """,
        )
        consumer().succeedsOnce(":a:check")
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
        consumer().succeedsOnce(":a:check")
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
}
