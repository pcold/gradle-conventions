package dev.pmcb.conventions

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readText

class CoveragePluginTest : CoverageFixture() {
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
    fun failsWithoutTestsAndWritesReport() {
        projectDir.resolve("a/src/test/kotlin/SampleTest.kt").deleteExisting()
        assertFails("lines covered percentage is 0", ":a:check", "--continue")
        assertTrue(xmlReport("a").readText().contains("<class name=\"sample/Sample\""))

        listOf("main/kotlin/Sample.kt", "test/kotlin/SampleTest.kt").forEach { projectDir.resolve("b/src/$it").deleteExisting() }
        build(":b:check")
        assertTrue(xmlReport("b").exists())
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
}
