package conventions.harness

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isRegularFile
import kotlin.io.path.relativeTo

class ConsumerBuild(
    private val projectDir: Path,
    private val injectPlugins: Boolean = false,
    private val environment: Map<String, String> = emptyMap(),
    private val alwaysRuns: Map<String, String> = emptyMap(),
) {
    init {
        alwaysRuns.forEach { (task, reason) ->
            require(reason.isNotBlank()) { "$task always runs without a reason." }
        }
    }

    fun succeeds(vararg arguments: String): BuildResult {
        requireNoWritesDuringConfiguration(arguments)
        val (first, second) = buildTwice(arguments)
        val rerun = second.tasks.filterNot { it.outcome in settled || it.path.substringAfterLast(':') in alwaysRuns + gradleAlwaysRuns }
        verify(rerun.isEmpty(), second) { "Tasks were not up to date on the second run: $rerun" }
        return first
    }

    fun succeedsFromClean(vararg arguments: String): BuildResult =
        buildTwice(arrayOf("clean", *arguments)).first

    fun fails(message: String, vararg arguments: String): BuildResult {
        val first = runner(arguments).buildAndFail()
        val second = runner(arguments).buildAndFail()
        listOf(first, second).forEach { result ->
            verify(message in result.output, result) { "The build failed without the message: $message" }
            verify(strictFailures.none { it in result.output }, result) { "The build broke a Gradle rule." }
        }
        if (first.tasks.any { it.outcome == TaskOutcome.FAILED }) requireReused(second)
        return first
    }

    private fun buildTwice(arguments: Array<out String>): Pair<BuildResult, BuildResult> {
        val first = runner(arguments).build()
        val second = runner(arguments).build()
        requireReused(second)
        return first to second
    }

    private fun requireReused(result: BuildResult) =
        verify(CACHE_REUSED in result.output, result) { "The second run did not reuse the configuration cache." }

    private fun requireNoWritesDuringConfiguration(arguments: Array<out String>) {
        val before = fileStates(projectDir, gradleOwned)
        val result = runner(arrayOf(*arguments, "--dry-run")).build()
        val changed = (fileStates(projectDir, gradleOwned) - before).map { it.substringBefore('|') }
        verify(changed.isEmpty(), result) { "Configuration wrote files: $changed" }
    }

    private fun runner(arguments: Array<out String>): GradleRunner {
        val runner = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withEnvironment(System.getenv() + isolatedGit + environment)
            .withArguments(*arguments, *strictArguments)
        return if (injectPlugins) runner.withPluginClasspath() else runner
    }

    private fun verify(condition: Boolean, result: BuildResult, message: () -> String) {
        if (!condition) throw AssertionError("${message()}\n${result.output}")
    }

    companion object {
        private const val CACHE_REUSED = "Configuration cache entry reused."
        private val strictArguments = arrayOf(
            "--configuration-cache",
            "--configuration-cache-problems=fail",
            "--warning-mode=fail",
            "--stacktrace",
            "-Dorg.gradle.jvmargs=-Xmx1g -XX:MaxMetaspaceSize=1g",
        )
        private val strictFailures = listOf(
            "found storing the configuration cache",
            "found reusing the configuration cache",
            "Deprecated Gradle features were used",
        )
        private val isolatedGit = mapOf("GIT_CONFIG_GLOBAL" to "/dev/null", "GIT_CONFIG_NOSYSTEM" to "1")
        private val gradleAlwaysRuns = mapOf("help" to "Gradle never marks help up to date.")
        private val settled = setOf(TaskOutcome.UP_TO_DATE, TaskOutcome.NO_SOURCE, TaskOutcome.SKIPPED)
        private val gradleOwned = Regex("""(.*/)?(\.gradle|\.kotlin|build/reports/(problems|configuration-cache))/.*""")

        fun fileStates(root: Path, ignored: Regex): Set<String> = Files.walk(root).use { paths ->
            paths.filter { it.isRegularFile() }
                .map { it.relativeTo(root).invariantSeparatorsPathString to it }
                .filter { (name, _) -> !ignored.matches(name) }
                .map { (name, path) -> "$name|${path.fileSize()}|${path.getLastModifiedTime().toMillis()}" }
                .toList()
                .toSet()
        }
    }
}
