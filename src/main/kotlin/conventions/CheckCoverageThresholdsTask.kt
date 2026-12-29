package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.io.File
import java.math.BigDecimal

@UntrackedTask(because = "It compares the configuration with the Git history")
abstract class CheckCoverageThresholdsTask : DefaultTask() {
    @get:Internal abstract val configFile: RegularFileProperty
    @get:Internal abstract val previousConfigFile: RegularFileProperty
    @get:Internal abstract val defaultConfigFile: RegularFileProperty
    @get:Internal abstract val configuredFiles: ConfigurableFileCollection
    @get:Internal abstract val previousFiles: ConfigurableFileCollection
    @get:Internal abstract val baseRef: Property<String>

    @TaskAction
    fun checkThresholds() {
        val file = configFile.get().asFile
        when {
            file == defaultConfigFile.get().asFile -> requireNoOtherConfig(file)
            !file.isFile -> throw GradleException("Coverage configuration $file does not exist.")
        }
        val current = readCurrent(file)
        val root = generateSequence(file.canonicalFile.parentFile) { it.parentFile }.firstOrNull { it.resolve(".git").exists() }
        if (root == null) {
            if (current.isEmpty()) return
            throw GradleException("The coverage threshold check requires a git repository.")
        }
        val history = CoverageHistory(root, baseRef.get())
        val path = path(root, file)
        val previous = previousConfigFile.orNull?.asFile?.let { path(root, it) }
        val sources = listOfNotNull(path, previous).distinct().associateWith(history::source).filterValues { it != null }
        if (previous != null && sources.isEmpty()) {
            throw GradleException("Neither $path nor the previous coverage configuration $previous exists at the merge base with '${baseRef.get()}'.")
        }
        if (sources.isEmpty()) requireNoMove(root, path, history)
        val violations = sources.flatMap { (source, text) -> violations(path, readLanded(source, text!!), current) }.distinct()
        if (violations.isNotEmpty()) {
            throw GradleException(violations.joinToString("\n", prefix = "Coverage thresholds must not be lowered or removed:\n"))
        }
    }

    private fun readCurrent(file: File): Map<String, BigDecimal> =
        try {
            if (file.isFile) CoverageThresholds.read(file.readText()) else emptyMap()
        } catch (failure: UnreadableThresholds) {
            throw GradleException("Cannot read the coverage thresholds in $file: ${failure.message}.", failure)
        }

    private fun readLanded(path: String, text: String): Map<String, BigDecimal> =
        try {
            CoverageThresholds.read(text)
        } catch (failure: UnreadableThresholds) {
            logger.warn("Not comparing with the coverage thresholds in $path at the merge base: ${failure.message}.")
            emptyMap()
        }

    private fun violations(path: String, landed: Map<String, BigDecimal>, current: Map<String, BigDecimal>): List<String> =
        landed.mapNotNull { (name, old) ->
            val new = current[name]
            when {
                new == null -> "$path: $name was removed; it was ${old.toPlainString()}."
                lowered(old, new) -> "$path: $name was lowered from ${old.toPlainString()} to ${new.toPlainString()}."
                else -> null
            }
        }

    private fun lowered(old: BigDecimal, new: BigDecimal): Boolean =
        if (old.signum() != 0 && (old.signum() < 0) != (new.signum() < 0)) new < BigDecimal(100) else old.signum() != 0 && new < old

    private fun requireNoOtherConfig(file: File) {
        val names = if (file.isFile) Regex("vitest\\.config\\.[cm]?[jt]s") else Regex("(vite|vitest)\\.config\\.[cm]?[jt]s")
        val other = file.parentFile.listFiles().orEmpty().sorted().firstOrNull { names.matches(it.name) && it !in configuredFiles.files }
            ?: return
        throw GradleException("Vitest can read $other instead of $file. Set frontend.coverageConfigFile or add it to frontend.coverageConfigs.")
    }

    private fun requireNoMove(root: File, path: String, history: CoverageHistory) {
        val claimed = previousFiles.files.map { path(root, it) }
        val moved = (history.vitestConfigs() - claimed).firstOrNull { candidate ->
            val file = root.resolve(candidate)
            readLanded(candidate, history.source(candidate)!!).isNotEmpty() && (!file.isFile || readCurrent(file).isEmpty())
        } ?: return
        throw GradleException("$path is new, but $moved lost its coverage thresholds. Set the previous coverage configuration file of $path to $moved.")
    }

    private fun path(root: File, file: File): String {
        val canonical = file.canonicalFile
        if (!canonical.startsWith(root)) throw GradleException("Coverage configuration $file is outside the git repository $root.")
        return canonical.relativeTo(root).invariantSeparatorsPath
    }
}
