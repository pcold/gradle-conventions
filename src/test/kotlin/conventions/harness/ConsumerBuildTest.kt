package conventions.harness

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class ConsumerBuildTest {
    @TempDir
    lateinit var projectDir: Path

    private val output = "outputs.file(layout.buildDirectory.file(\"out.txt\"))"

    @Test
    fun acceptsCacheSafePlugin() {
        fixturePlugin("tasks.register(\"work\") { $output; doLast { outputs.files.singleFile.writeText(\"ok\") } }")
        ConsumerBuild(projectDir).succeeds("work")
    }

    @Test
    fun rejectsProjectUseAtExecutionTime() = rejects(
        "tasks.register(\"work\") { $output; doLast { println(project.name) } }",
        "invocation of 'Task.project' at execution time is unsupported",
    )

    @Test
    fun rejectsExternalProcessAtConfigurationTime() = rejects(
        "ProcessBuilder(\"git\", \"--version\").start().waitFor(); tasks.register(\"work\") { $output }",
        "external process started 'git --version'",
    )

    @Test
    fun rejectsTaskThatIsNeverUpToDate() = rejects(
        "tasks.register(\"work\") { doLast { println(\"ran\") } }",
        "Tasks were not up to date on the second run: [:work=SUCCESS]",
    )

    @Test
    fun rejectsFilesWrittenDuringConfiguration() = rejects(
        "file(\"build\").mkdirs(); file(\"build/early.txt\").writeText(\"early\"); tasks.register(\"work\") { $output }",
        "Configuration wrote files: [build/early.txt]",
    )

    @Test
    fun rejectsDeprecatedApi() = rejects(
        "org.gradle.internal.deprecation.DeprecationLogger.deprecate(\"Fixture\")" +
            ".willBeRemovedInGradle10().undocumented().nagUser(); tasks.register(\"work\") { $output }",
        "Deprecated Gradle features were used",
    )

    @Test
    fun rejectsExpectedFailureThatHidesACacheProblem() {
        fixturePlugin(
            "ProcessBuilder(\"git\", \"--version\").start().waitFor(); " +
                "tasks.register(\"work\") { doLast { error(\"expected\") } }",
        )
        val error = assertThrows(AssertionError::class.java) { ConsumerBuild(projectDir).fails("expected", "work") }
        assertTrue(error.message!!.contains("The build broke a Gradle rule."), error.message)
    }

    @Test
    fun acceptsAlwaysRunningTaskOnlyWithAReason() {
        fixturePlugin("tasks.register(\"work\") { doLast { println(\"ran\") } }")
        ConsumerBuild(projectDir, alwaysRuns = mapOf("work" to "reason")).succeeds("work")
        assertThrows(IllegalArgumentException::class.java) {
            ConsumerBuild(projectDir, alwaysRuns = mapOf("work" to ""))
        }
    }

    private fun rejects(body: String, message: String) {
        fixturePlugin(body)
        val error = assertThrows(Throwable::class.java) { ConsumerBuild(projectDir).succeeds("work") }
        assertTrue(error.message.orEmpty().contains(message), error.message)
    }

    private fun fixturePlugin(body: String) {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"fixture\"\n")
        projectDir.resolve("build.gradle.kts").writeText(
            """
            class FixturePlugin : Plugin<Project> {
                override fun apply(target: Project) = target.run { $body; Unit }
            }
            apply<FixturePlugin>()
            """.trimIndent() + "\n",
        )
    }
}
