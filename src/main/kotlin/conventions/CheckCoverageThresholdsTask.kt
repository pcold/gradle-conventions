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
    @get:Internal abstract val removedFiles: ConfigurableFileCollection
    @get:Internal abstract val moduleDirectories: ConfigurableFileCollection
    @get:Internal abstract val nestedModules: ConfigurableFileCollection
    @get:Internal abstract val baseRef: Property<String>

    @TaskAction
    fun checkThresholds() {
        val file = configFile.get().asFile
        if (!file.isFile && file != defaultConfigFile.get().asFile) throw GradleException("Coverage configuration $file does not exist.")
        requirePreferred(file)
        removedFiles.files.firstOrNull { it.exists() }?.let { throw GradleException("Removed coverage configuration $it still exists.") }
        if (file in removedFiles.files) return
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
        val shadowed = if (path in sources) null else shadowed(path, history)
        val landed = (sources + listOfNotNull(shadowed)).map { (source, text) -> readLanded(source, text!!) }
        val introduced = landed.all { it.isEmpty() } && (current.isNotEmpty() || (file.isFile && sources.isEmpty()))
        requireNoneReplaced(root, path, history, introduced)
        val violations = landed.flatMap { violations(path, it, current) }.distinct()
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

    private fun hasThresholds(text: String): Boolean =
        try {
            CoverageThresholds.read(text).isNotEmpty()
        } catch (_: UnreadableThresholds) {
            false
        }

    private fun violations(path: String, landed: Map<String, BigDecimal>, current: Map<String, BigDecimal>): List<String> =
        landed.mapNotNull { (name, old) ->
            val new = current[name]
            when {
                new == null -> "$path: $name was removed; it was ${if (name.endsWith("perFile")) "true" else old.toPlainString()}."
                lowered(old, new) -> "$path: $name was lowered from ${old.toPlainString()} to ${new.toPlainString()}."
                else -> null
            }
        }

    private fun lowered(old: BigDecimal, new: BigDecimal): Boolean =
        if (old.signum() != 0 && (old.signum() < 0) != (new.signum() < 0)) new < BigDecimal(100) else old.signum() != 0 && new < old

    private fun requirePreferred(file: File) {
        val index = CoverageHistory.lookupOrder.indexOf(file.name)
        if (index < 0) return
        val preferred = CoverageHistory.lookupOrder.take(if (file.isFile) index else CoverageHistory.lookupOrder.size)
            .map(file::resolveSibling).firstOrNull { it.isFile && it !in configuredFiles.files } ?: return
        throw GradleException("Vitest reads $preferred instead of $file. Set frontend.coverageConfigFile or add it to frontend.coverageConfigs.")
    }

    private fun shadowed(path: String, history: CoverageHistory): Pair<String, String?>? {
        val name = path.substringAfterLast('/')
        val rank = CoverageHistory.lookupOrder.indexOf(name).takeIf { it >= 0 } ?: return null
        return CoverageHistory.lookupOrder.map { path.removeSuffix(name) + it }.withIndex()
            .firstNotNullOfOrNull { (index, sibling) -> history.source(sibling)?.let { index to (sibling to it) } }
            ?.takeIf { it.first > rank }?.second
    }

    private fun requireNoneReplaced(root: File, path: String, history: CoverageHistory, introduced: Boolean) {
        val known = (configuredFiles + previousFiles + removedFiles).files.filter { it.canonicalFile.startsWith(root) }.map { path(root, it) }
        val owned = moduleDirectories.files.map { it.canonicalFile }
        val nested = nestedModules.files.map { it.canonicalFile }
        val replaced = (history.candidates() - known).firstOrNull { candidate ->
            val file = root.resolve(candidate)
            val inModule = owned.any(file::startsWith) && nested.none(file::startsWith)
            (inModule || introduced) && hasThresholds(history.source(candidate)!!) &&
                (inModule || !file.isFile || readCurrent(file).isEmpty())
        } ?: return
        throw GradleException(
            "$replaced has landed with coverage thresholds that are no longer checked. Set the previous coverage configuration " +
                "file of $path to it, add it to frontend.coverageConfigs if both are in use, " +
                "or to frontend.removedCoverageConfigFiles if what it covered is gone.",
        )
    }

    private fun path(root: File, file: File): String {
        val canonical = file.canonicalFile
        if (!canonical.startsWith(root)) throw GradleException("Coverage configuration $file is outside the git repository $root.")
        return canonical.relativeTo(root).invariantSeparatorsPath
    }
}
