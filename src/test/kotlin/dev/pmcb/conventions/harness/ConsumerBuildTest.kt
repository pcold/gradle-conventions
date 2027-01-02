package dev.pmcb.conventions.harness

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class ConsumerBuildTest {
    @TempDir
    lateinit var projectDir: Path

    private val output = "outputs.file(layout.buildDirectory.file(\"out.txt\"))"
    private val work = "tasks.register(\"work\") { $output }"
    private val failing = "tasks.register(\"work\") { doLast { error(\"expected\") } }"
    private val logger = "org.gradle.internal.deprecation.DeprecationLogger"
    private val nag = ".undocumented().nagUser()"
    private val known = "$logger.deprecate(\"Known\").willBeRemovedInGradle10()$nag"
    private val unknownWording =
        "$logger.deprecateBehaviour(\"Changing.\").startingWithGradle10(\"this does something else\")$nag"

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
    fun rejectsDeprecationsInAnyWording() {
        listOf(known, unknownWording, "$logger.deprecateAction(\"Acting\").willBecomeAnErrorInNextMajorGradleVersion()$nag").forEach {
            rejects("$it; $work", "Deprecated Gradle features were used")
        }
        fixturePlugin("$unknownWording; tasks.register(\"work\") { doLast { error(\"expected\") } }")
        val error = assertThrows(AssertionError::class.java) { ConsumerBuild(projectDir).fails("expected", "work") }
        assertTrue(error.message!!.contains("The build broke a Gradle rule: ["), error.message)
    }

    @Test
    fun toleratesKnownDeprecationsByExactMessage() {
        fixturePlugin("$known; $work")
        tolerating(KNOWN_MESSAGE).succeeds("work")

        fixturePlugin("tasks.register(\"work\") { $output; doLast { outputs.files.singleFile.writeText(\"ok\"); $known } }")
        tolerating(KNOWN_MESSAGE).succeeds("work")
    }

    @Test
    fun rejectsEverythingBesideTheToleratedDeprecation() {
        rejects(
            "$known; $unknownWording; $work",
            "Problems that are not tolerated were reported: [$UNKNOWN_MESSAGE]",
            tolerating(KNOWN_MESSAGE),
        )
        rejects("$known; $work", "Problems that are not tolerated were reported: [$KNOWN_MESSAGE]", tolerating("Known"))
        rejects(
            "$known; tasks.register(\"work\") { doLast { error(\"unexpected\") } }",
            "The build failed for more than deprecations: [Execution failed for task ':work'",
            tolerating(KNOWN_MESSAGE),
        )
        rejects(
            "$known; repeat(16) { $logger.deprecateBehaviour(\"Many.\").startingWithGradle10(\"\$it\")$nag }; $work",
            "Gradle left problems out of its report",
            tolerating(KNOWN_MESSAGE),
        )
    }

    @Test
    fun toleratesKnownDeprecationInExpectedFailure() {
        fixturePlugin("$known; $failing")
        tolerating(KNOWN_MESSAGE).fails("expected", "work")
    }

    @Test
    fun rejectsUnknownDeprecationInExpectedFailure() {
        fixturePlugin("$known; $unknownWording; $failing")
        val error = assertThrows(AssertionError::class.java) { tolerating(KNOWN_MESSAGE).fails("expected", "work") }
        val broken = "The build broke a Gradle rule: [Deprecated Gradle features were used, $UNKNOWN_MESSAGE]"
        assertTrue(error.message!!.contains(broken), error.message)
    }

    @Test
    fun rejectsDeprecationsLeftOutOfTheReportInExpectedFailure() {
        fixturePlugin("repeat(20) { $logger.deprecateBehaviour(\"Many.\").startingWithGradle10(\"\$it\")$nag }; $failing")
        val reported = (0..14).associate { "Many. This behavior has been deprecated. Starting with Gradle 10, $it." to "ABC-1" }
        val error = assertThrows(IllegalStateException::class.java) {
            ConsumerBuild(projectDir, toleratedDeprecations = reported).fails("expected", "work")
        }
        assertTrue(error.message!!.contains("Gradle left problems out of its report"), error.message)
    }

    @Test
    fun rejectsStaleAndUntrackedTolerance() {
        rejects(work, "Tolerated deprecations no longer occur: [$KNOWN_MESSAGE]", tolerating(KNOWN_MESSAGE))
        assertThrows(IllegalArgumentException::class.java) {
            ConsumerBuild(projectDir, toleratedDeprecations = mapOf(KNOWN_MESSAGE to "later"))
        }
    }

    @Test
    fun rejectsExpectedFailureThatHidesACacheProblem() {
        fixturePlugin(
            "ProcessBuilder(\"git\", \"--version\").start().waitFor(); " +
                "tasks.register(\"work\") { doLast { error(\"expected\") } }",
        )
        val error = assertThrows(AssertionError::class.java) { ConsumerBuild(projectDir).fails("expected", "work") }
        assertTrue(error.message!!.contains("The build broke a Gradle rule: ["), error.message)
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
    fun rejectsAlwaysRunningTaskMissingFromTheBuild() = rejects(
        work,
        "Tasks declared as always running were not in the build: [other]",
        ConsumerBuild(projectDir, alwaysRuns = mapOf("other" to "reason")),
    )

    @Test
    fun rejectsDependencyThatNoMatrixEntryDeclares() {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"fixture\"\n")
        projectDir.resolve("build.gradle.kts").writeText(
            "buildscript {\n    repositories { mavenCentral() }\n    dependencies { classpath(\"org.slf4j:slf4j-api:1.7.0\") }\n}\n",
        )
        val error = assertThrows(Throwable::class.java) { ConsumerBuild(projectDir).succeeds("help") }
        val message = "No cached version of org.slf4j:slf4j-api:1.7.0 available for offline mode."
        assertTrue(error.message.orEmpty().contains(message), error.message)
    }

    @Test
    fun rejectsDeprecationThatOnlyOccursWithoutTheCache() {
        val features = "(this as org.gradle.api.internal.project.ProjectInternal).services" +
            ".get(org.gradle.api.configuration.BuildFeatures::class.java)"
        val failing = "tasks.register(\"work\") { doLast { error(\"expected\") } }"
        val build = ConsumerBuild(projectDir)
        fixturePlugin(failing)
        build.failsWithAndWithoutCache("expected", "work")

        fixturePlugin("if (!$features.configurationCache.active.get()) $unknownWording; $failing")
        build.fails("expected", "work")
        val error = assertThrows(AssertionError::class.java) { build.failsWithAndWithoutCache("expected", "work") }
        val message = "The build broke a Gradle rule: [Deprecated Gradle features were used, $UNKNOWN_MESSAGE]"
        assertTrue(error.message!!.contains(message), error.message)
    }

    @Test
    fun acceptsExpectedFailureThatStopsCacheStorage() {
        fixturePlugin(
            "val broken = provider<String> { error(\"expected\") }; " +
                "tasks.register(\"work\") { doLast { println(broken.get()) } }",
        )
        ConsumerBuild(projectDir).fails("expected", "work")
    }

    private fun tolerating(message: String) = ConsumerBuild(projectDir, toleratedDeprecations = mapOf(message to "ABC-1"))

    private fun rejects(body: String, message: String, build: ConsumerBuild = ConsumerBuild(projectDir)) {
        fixturePlugin(body)
        val error = assertThrows(Throwable::class.java) { build.succeeds("work") }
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

    private companion object {
        const val KNOWN_MESSAGE = "Known has been deprecated. This is scheduled to be removed in Gradle 10."
        const val UNKNOWN_MESSAGE =
            "Changing. This behavior has been deprecated. Starting with Gradle 10, this does something else."
    }
}
