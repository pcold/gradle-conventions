package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText

@UntrackedTask(because = "It reads git state that Gradle does not track.")
abstract class DiffCoverageTask : DefaultTask() {
    @get:Input abstract val baseRef: Property<String>
    @get:Input abstract val floor: Property<String>
    @get:InputFiles @get:Optional @get:PathSensitive(PathSensitivity.RELATIVE) abstract val kotlinReport: RegularFileProperty
    @get:InputFiles @get:Optional @get:PathSensitive(PathSensitivity.RELATIVE) abstract val lcovReport: RegularFileProperty
    @get:Internal abstract val kotlinSources: ConfigurableFileCollection
    @get:Internal abstract val frontendSources: ConfigurableFileCollection
    @get:Internal abstract val frontendDirectory: DirectoryProperty
    @get:Internal abstract val projectDirectory: DirectoryProperty

    @TaskAction
    fun checkCoverage() {
        val minimum = floor.get().toIntOrNull()?.takeIf { it in 0..100 } ?: throw GradleException(
            "minDiffCoverage and DIFF_COVERAGE_FLOOR must be a whole number from 0 to 100, but the floor is '${floor.get()}'.",
        )
        val root = generateSequence(projectDirectory.get().asFile) { it.parentFile }.firstOrNull { it.resolve(".git").exists() }
            ?.toPath()?.toRealPath() ?: throw GradleException("diff-coverage requires a git repository.")
        if (!kotlinReport.isPresent && !lcovReport.isPresent) {
            throw GradleException("diff-coverage has no report. Set kotlinReport or lcovReport.")
        }
        val kotlin = kotlinReport.orNull?.let { CoverageReports.kover(it.asFile) }
        val frontend = lcovReport.orNull?.let { report -> CoverageReports.lcov(report.asFile) { frontendPath(root, it) } }
        val kotlinPaths = paths(root, kotlinSources)
        val frontendPaths = if (frontend == null) emptySet() else paths(root, frontendSources)

        val results = ChangedLines.since(root.toFile(), baseRef.get(), kotlinPaths + frontendPaths).mapValues { (path, lines) ->
            val measured = if (path in kotlinPaths) {
                kotlin ?: throw GradleException("diff-coverage has no Kotlin report, but $path changed. Set kotlinReport.")
                kotlin[packagePath(root.resolve(path))]
            } else {
                frontend?.get(path)
            }
            lines.mapNotNull { line -> measured?.get(line)?.let { line to it } }
        }
        report(results, minimum)
    }

    private fun report(results: Map<String, List<Pair<Int, Boolean>>>, minimum: Int) {
        val coverable = results.values.sumOf { it.size }
        if (coverable == 0) {
            logger.lifecycle("diff-coverage: no coverable changed lines against ${baseRef.get()}")
            return
        }
        val covered = results.values.sumOf { lines -> lines.count { it.second } }
        val summary = "diff-coverage: $covered/$coverable changed lines covered (${covered * 100 / coverable}%), minimum $minimum%"
        val uncovered = results.mapValues { (_, lines) -> lines.filterNot { it.second }.map { it.first } }
            .filterValues { it.isNotEmpty() }
            .map { (path, lines) -> "$path has uncovered changed lines: ${lines.joinToString()}" }
        val message = (listOf(summary) + uncovered.sorted()).joinToString("\n")
        if (covered * 100 < minimum * coverable) throw GradleException(message)
        logger.lifecycle(message)
    }

    private fun paths(root: Path, sources: ConfigurableFileCollection): Set<String> =
        sources.files.mapTo(mutableSetOf()) { relativePath(root, it.toPath()) }

    private fun relativePath(root: Path, file: Path): String = root.relativize(file.toRealPath()).invariantSeparatorsPathString

    private fun frontendPath(root: Path, source: String): String? =
        listOf(frontendDirectory.get().asFile.toPath(), root).map { it.resolve(source) }.firstOrNull(Files::isRegularFile)
            ?.let { relativePath(root, it) }

    private fun packagePath(file: Path): String {
        val name = headerToken.findAll(file.readText()).firstNotNullOfOrNull { it.groups[1] }?.value.orEmpty()
        return "${name.replace("`", "").replace('.', '/')}/${file.fileName}".removePrefix("/")
    }

    private companion object {
        val headerToken = Regex(
            """//[^\n]*|/\*.*?\*/|"{3}.*?"{3}|"(?:\\.|[^"\\\n]++)*+"|`[^`\n]*`|\bpackage\s+([^\s;/]+)""",
            RegexOption.DOT_MATCHES_ALL,
        )
    }
}
