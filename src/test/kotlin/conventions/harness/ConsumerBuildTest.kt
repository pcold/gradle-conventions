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
        "Configuration changed files: [build/early.txt]",
    )

    @Test
    fun rejectsFilesDeletedDuringConfiguration() {
        projectDir.resolve("keep.txt").writeText("keep\n")
        rejects(
            "file(\"keep.txt\").delete(); tasks.register(\"work\") { $output }",
            "Configuration changed files: [keep.txt]",
        )
    }

    @Test
    fun rejectsDeprecatedApi() = rejects(
        "org.gradle.internal.deprecation.DeprecationLogger.deprecate(\"Fixture\")" +
            ".willBeRemovedInGradle10().undocumented().nagUser(); tasks.register(\"work\") { $output }",
        "Deprecated Gradle features were used",
    )

    @Test
    fun toleratesOnlyListedDeprecationsThatStillOccur() {
        val nag = "org.gradle.internal.deprecation.DeprecationLogger.deprecate(\"%s\")" +
            ".willBeRemovedInGradle10().undocumented().nagUser(); "
        val build = ConsumerBuild(projectDir, toleratedDeprecations = mapOf("Known" to "ABC-1"))
        val work = "tasks.register(\"work\") { $output }"
        fixturePlugin(nag.format("Known") + work)
        build.succeeds("work")

        fixturePlugin(nag.format("Known") + nag.format("Other") + work)
        val other = assertThrows(AssertionError::class.java) { build.succeeds("work") }
        assertTrue(other.message!!.contains("Deprecated Gradle features were used: [Other"), other.message)

        fixturePlugin(work)
        val stale = assertThrows(AssertionError::class.java) { build.succeeds("work") }
        assertTrue(stale.message!!.contains("Tolerated deprecations no longer occur: [Known]"), stale.message)
        assertThrows(IllegalArgumentException::class.java) {
            ConsumerBuild(projectDir, toleratedDeprecations = mapOf("Known" to "later"))
        }
    }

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

    @Test
    fun rejectsAlwaysRunningTaskThatIsUpToDate() {
        fixturePlugin("tasks.register(\"work\") { $output; doLast { outputs.files.singleFile.writeText(\"ok\") } }")
        val build = ConsumerBuild(projectDir, alwaysRuns = mapOf("work" to "reason"))
        val error = assertThrows(AssertionError::class.java) { build.succeeds("work") }
        assertTrue(error.message!!.contains("Tasks declared as always running did not run again"), error.message)
    }

    @Test
    fun acceptsExpectedFailureThatStopsCacheStorage() {
        fixturePlugin(
            "val broken = provider<String> { error(\"expected\") }; " +
                "tasks.register(\"work\") { doLast { println(broken.get()) } }",
        )
        ConsumerBuild(projectDir).fails("expected", "work")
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
