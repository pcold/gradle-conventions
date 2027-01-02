package dev.pmcb.conventions.harness

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.BuildTask
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.gradle.testkit.runner.UnexpectedBuildFailure
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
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
    private val snapshotRoot: Path = projectDir,
    private val daemonArguments: String? = DAEMON_ARGUMENTS,
    private val buildCache: Boolean = false,
    private val toleratedDeprecations: Map<String, String> = emptyMap(),
    private val unsetVariables: Set<String> = emptySet(),
    private val testKitDir: () -> Path = TestKitHomes::current,
    private val offline: Boolean = true,
) {
    init {
        alwaysRuns.forEach { (task, reason) ->
            require(reason.isNotBlank()) { "$task always runs without a reason." }
        }
        toleratedDeprecations.forEach { (deprecation, ticket) ->
            require(ticketId.matches(ticket)) { "A tolerated deprecation has no ticket: $deprecation" }
        }
    }

    fun succeeds(vararg arguments: String): BuildResult = configureThenRun(arguments).second

    fun succeedsOnce(vararg arguments: String): BuildResult = build(arguments)

    fun reusesCache(vararg arguments: String): BuildResult = build(arguments).also(::requireReused)

    fun configurationOutput(vararg arguments: String): String = configureThenRun(arguments).first.output

    private fun configureThenRun(arguments: Array<out String>): Pair<BuildResult, BuildResult> {
        val configured = requireNoChangesDuringConfiguration(arguments)
        val (first, second) = buildTwice(arguments, reportedByTolerant(configured))
        val (upToDate, rerun) = second.tasks.partition { it.outcome in settled }
        val unexplained = rerun.filterNot { taskName(it) in alwaysRuns + gradleAlwaysRuns }
        verify(unexplained.isEmpty(), second) { "Tasks were not up to date on the second run: $unexplained" }
        val skipped = upToDate.filter { taskName(it) in alwaysRuns }
        verify(skipped.isEmpty(), second) { "Tasks declared as always running did not run again: $skipped" }
        val missing = alwaysRuns.keys - second.tasks.map(::taskName).toSet()
        verify(missing.isEmpty(), second) { "Tasks declared as always running were not in the build: $missing" }
        return configured to first
    }

    fun succeedsFromClean(vararg arguments: String): BuildResult =
        buildTwice(arrayOf("clean", *arguments)).first

    fun fails(message: String, vararg arguments: String): BuildResult {
        val first = runner(arguments).buildAndFail()
        val second = runner(arguments).buildAndFail()
        listOf(first, second).forEach { requireOnlyExpectedFailure(it, message) }
        if (first.tasks.any { it.outcome == TaskOutcome.FAILED }) requireReused(second)
        return first
    }

    fun failsOnce(message: String, vararg arguments: String): BuildResult =
        runner(arguments).buildAndFail().also { requireOnlyExpectedFailure(it, message) }

    fun failsWithAndWithoutCache(message: String, vararg arguments: String) {
        fails(message, *arguments)
        val result = runner(arrayOf(*arguments, "--no-configuration-cache"), strictArguments - "--configuration-cache")
            .buildAndFail()
        requireOnlyExpectedFailure(result, message)
    }

    private fun requireOnlyExpectedFailure(result: BuildResult, message: String) {
        verify(message in result.output, result) { "The build failed without the message: $message" }
        val deprecations = reportedDeprecations(result.output)
        val untolerated = deprecations - toleratedDeprecations.keys
        val explained = if (deprecations.isNotEmpty() && untolerated.isEmpty()) setOf(DEPRECATIONS_USED) else emptySet()
        val broken = brokenRules(result.output, message) - explained + untolerated
        verify(broken.isEmpty(), result) { "The build broke a Gradle rule: $broken" }
    }

    private fun brokenRules(output: String, expected: String): List<String> {
        val expectedStopsStoring = SINGLE_STORING_PROBLEM in output &&
            Regex("Configuration cache state could not be cached: .*\\n> .*${Regex.escape(expected)}").containsMatchIn(output)
        return strictFailures.filter { it in output && !(it == STORING_PROBLEM && expectedStopsStoring) }
    }

    private fun taskName(task: BuildTask): String = task.path.substringAfterLast(':')

    private fun buildTwice(arguments: Array<out String>, reported: Set<String> = emptySet()): Pair<BuildResult, BuildResult> {
        val first = build(arguments)
        val stale = toleratedDeprecations.keys - reported - reportedByTolerant(first)
        verify(stale.isEmpty(), first) { "Tolerated deprecations no longer occur: $stale" }
        val second = build(arguments)
        requireReused(second)
        return first to second
    }

    private fun reportedByTolerant(result: BuildResult): Set<String> =
        if (toleratedDeprecations.isEmpty()) emptySet() else reportedProblems(result.output)

    private fun requireReused(result: BuildResult) =
        verify(CACHE_REUSED in result.output, result) { "The run did not reuse the configuration cache." }

    private fun requireNoChangesDuringConfiguration(arguments: Array<out String>): BuildResult {
        val before = fileStates(snapshotRoot, gradleOwned)
        val result = build(arrayOf(*arguments, "--dry-run"))
        val changed = changedFiles(before, fileStates(snapshotRoot, gradleOwned))
        verify(changed.isEmpty(), result) { "Configuration changed files: $changed" }
        return result
    }

    private fun build(arguments: Array<out String>): BuildResult = try {
        runner(arguments).build()
    } catch (failure: UnexpectedBuildFailure) {
        if (toleratedDeprecations.isEmpty()) throw failure
        failure.buildResult.also(::requireOnlyToleratedDeprecations)
    }

    private fun requireOnlyToleratedDeprecations(result: BuildResult) {
        val causes = result.output.split("* What went wrong:\n").drop(1).map { it.lineSequence().first() }
        verify(causes.singleOrNull()?.startsWith(DEPRECATIONS_USED) == true, result) {
            "The build failed for more than deprecations: $causes"
        }
        val problems = reportedProblems(result.output)
        verify(problems.isNotEmpty(), result) { "$DEPRECATIONS_USED, but the problems report lists none." }
        val other = problems - toleratedDeprecations.keys
        verify(other.isEmpty(), result) { "Problems that are not tolerated were reported: $other" }
    }

    private fun runner(arguments: Array<out String>, strict: List<String> = strictArguments): GradleRunner {
        val cache = if (buildCache) "--build-cache" else "--no-build-cache"
        val network = listOfNotNull("--offline".takeIf { offline })
        val memory = listOfNotNull(daemonArguments?.let { "-Dorg.gradle.jvmargs=$it" })
        val runner = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withEnvironment(System.getenv() - unsetVariables + isolatedGit + encryptionKey + environment)
            .withArguments(arguments.toList() + strict + settings + network + cache + memory)
            .withTestKitDir(testKitDir().toFile())
        return if (injectPlugins) runner.withPluginClasspath() else runner
    }

    private fun verify(condition: Boolean, result: BuildResult, message: () -> String) {
        if (!condition) throw AssertionError("${message()}\n${result.output}")
    }

    companion object {
        const val DAEMON_ARGUMENTS =
            "-Xmx640m -XX:MaxMetaspaceSize=1g -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=240m -XX:+UseSerialGC"
        private const val CACHE_REUSED = "Configuration cache entry reused."
        private const val DEPRECATIONS_USED = "Deprecated Gradle features were used"
        private const val STORING_PROBLEM = "found storing the configuration cache"
        private const val SINGLE_STORING_PROBLEM = "\n1 problem was $STORING_PROBLEM"
        private val strictArguments = listOf(
            "--configuration-cache",
            "--configuration-cache-problems=fail",
            "--stacktrace",
            "--warning-mode=fail",
        )
        private val settings = listOf("--no-watch-fs", "-Pkotlin.compiler.execution.strategy=in-process", "-Pkotlin.incremental=false") +
            "-Dorg.gradle.java.installations.paths=${System.getProperty("jdk.homes")}"
        private val encryptionKey = mapOf("GRADLE_ENCRYPTION_KEY" to Base64.getEncoder().encodeToString(ByteArray(16)))
        private val strictFailures = listOf(
            STORING_PROBLEM,
            "found reusing the configuration cache",
            DEPRECATIONS_USED,
        )
        private val ticketId = Regex("""[A-Z]+-\d+""")
        private val isolatedGit = mapOf("GIT_CONFIG_GLOBAL" to "/dev/null", "GIT_CONFIG_NOSYSTEM" to "1")
        private val gradleAlwaysRuns = listOf("help", "dependencies", "buildEnvironment")
            .associateWith { "Gradle never marks this built-in task up to date." }
        private val settled = setOf(TaskOutcome.UP_TO_DATE, TaskOutcome.NO_SOURCE, TaskOutcome.SKIPPED)
        private val gradleOwned = Regex("""(.*/)?(\.gradle|\.kotlin|build/reports/(problems|configuration-cache))/.*""")

        fun changedFiles(before: Set<String>, after: Set<String>): Set<String> =
            fileNames((before - after) + (after - before))

        fun fileNames(states: Set<String>): Set<String> = states.map { it.substringBefore('|') }.toSet()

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
