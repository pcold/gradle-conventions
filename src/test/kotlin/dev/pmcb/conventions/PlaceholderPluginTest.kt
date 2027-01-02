package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class PlaceholderPluginTest {
    @TempDir
    lateinit var projectDir: Path

    @Test
    fun appliesToSampleProject() {
        writeSampleProject()
        val result = ConsumerBuild(projectDir, injectPlugins = true).succeeds("help")
        assertEquals(TaskOutcome.SUCCESS, result.task(":help")!!.outcome)
    }

    @Test
    fun failsAtApplyOnJdkBelowFloor() {
        writeSampleProject()
        val jdk17 = jdkHomeBelowFloor()
        projectDir.resolve("gradle.properties").writeText("org.gradle.java.home=${jdk17.toAbsolutePath()}\n")
        ConsumerBuild(projectDir, injectPlugins = true)
            .fails("Gradle must run on JDK 21 or later (found JDK 17).", "help")
    }

    private fun writeSampleProject() {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        projectDir.resolve("build.gradle.kts").writeText("plugins { id(\"dev.pmcb.conventions.placeholder\") }\n")
    }

    private fun jdkHomeBelowFloor(): Path {
        val home = System.getProperty("jdk17.home")
        check(!home.isNullOrBlank())
        val path = Path.of(home)
        check(Files.isRegularFile(path.resolve("bin/java")))
        return path
    }
}
