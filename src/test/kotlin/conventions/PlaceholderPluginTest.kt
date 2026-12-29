package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class PlaceholderPluginTest {
    @TempDir
    lateinit var projectDir: Path

    @Test
    fun appliesToSampleProject() {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        projectDir.resolve("build.gradle.kts").writeText("plugins { id(\"conventions.placeholder\") }\n")
        val result = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments("help")
            .build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":help")!!.outcome)
    }
}
