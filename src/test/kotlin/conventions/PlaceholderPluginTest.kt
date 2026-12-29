package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText

class PlaceholderPluginTest {
    @TempDir
    lateinit var projectDir: Path

    @Test
    fun appliesToSampleProject() {
        writeSampleProject()
        val result = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments("help")
            .build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":help")!!.outcome)
    }

    @Test
    fun failsAtApplyOnJdkBelowFloor() {
        writeSampleProject()
        val jdk17 = jdkHomeBelowFloor()
        projectDir.resolve("gradle.properties").writeText("org.gradle.java.home=${jdk17.toAbsolutePath()}\n")
        val result = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments("help")
            .buildAndFail()
        assertTrue(result.output.contains("Gradle must run on JDK 21 or later (found JDK 17)."))
    }

    private fun writeSampleProject() {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        projectDir.resolve("build.gradle.kts").writeText("plugins { id(\"conventions.placeholder\") }\n")
    }

    private fun jdkHomeBelowFloor(): Path {
        val candidates = listOfNotNull(
            System.getenv("JAVA_HOME_17_X64"),
            "/usr/lib/jvm/java-17-openjdk-amd64",
            "/usr/lib/jvm/java-1.17.0-openjdk-amd64",
        )
        val found = candidates.map { Path.of(it) }.firstOrNull { Files.isRegularFile(it.resolve("bin/java")) }
        check(found != null)
        return found
    }
}
