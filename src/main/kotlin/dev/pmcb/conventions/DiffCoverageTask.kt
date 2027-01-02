package dev.pmcb.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText

@UntrackedTask(because = "It reads git state that Gradle does not track.")
abstract class DiffCoverageTask : DefaultTask() {
    @get:Input abstract val baseRef: Property<String>
    @get:Input abstract val floor: Property<String>
    @get:Internal abstract val kotlinReports: MapProperty<String, RegularFile>
    @get:Internal abstract val lcovReports: MapProperty<String, RegularFile>
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val reportFiles: ConfigurableFileCollection
    @get:Internal abstract val moduleDirectories: MapProperty<String, Directory>
    @get:Internal abstract val kotlinSources: ConfigurableFileCollection
    @get:Internal abstract val frontendSources: ConfigurableFileCollection
    @get:Internal abstract val projectDirectory: DirectoryProperty

    @TaskAction
    fun checkCoverage() {
        val minimum = floor.get().toIntOrNull()?.takeIf { it in 0..100 } ?: throw GradleException(
            "minDiffCoverage and DIFF_COVERAGE_FLOOR must be a whole number from 0 to 100, but the floor is '${floor.get()}'.",
        )
        val root = generateSequence(projectDirectory.get().asFile) { it.parentFile }.firstOrNull { it.resolve(".git").exists() }
            ?.toPath()?.toRealPath() ?: throw GradleException("diff-coverage requires a git repository.")
        if (kotlinReports.get().isEmpty() && lcovReports.get().isEmpty()) {
            throw GradleException("diff-coverage has no report. Set kotlinReports or lcovReports.")
        }
        val modules = moduleDirectories.get().mapValues { (_, directory) -> directory.asFile.toPath().toRealPath() }
        (kotlinReports.get().keys - modules.keys).firstOrNull()?.let {
            throw GradleException("kotlinReports names '$it', which is not the path of a module in this build.")
        }
        val kotlin = kotlinReports.get().mapValues { (_, report) -> CoverageReports.kover(report.asFile) }
        val frontend = lcovReports.get().map { (directory, report) -> frontendCoverage(root, directory, report.asFile) }
        val kotlinPaths = paths(root, kotlinSources)
        val frontendPaths = paths(root, frontendSources)

        val results = ChangedLines.since(root.toFile(), baseRef.get(), kotlinPaths + frontendPaths).mapValues { (path, lines) ->
            val measured = if (path in kotlinPaths) {
                val module = owner(modules, root.resolve(path))
                val report = kotlin[module] ?: throw GradleException(
                    "diff-coverage has no Kotlin report for module '$module', but $path changed. Set kotlinReports.",
                )
                listOfNotNull(report[packagePath(root.resolve(path))])
            } else {
                frontend.mapNotNull { it[path] }
            }
            lines.mapNotNull { line -> measured.mapNotNull { it[line] }.reduceOrNull(Boolean::or)?.let { line to it } }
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

    private fun owner(modules: Map<String, Path>, file: Path): String =
        modules.filterValues(file::startsWith).maxByOrNull { it.value.nameCount }?.key
            ?: throw GradleException("diff-coverage cannot measure $file, because no module of this build contains it.")

    private fun frontendCoverage(root: Path, directory: String, report: File): LineCoverage {
        val home = projectDirectory.get().dir(directory).asFile.canonicalFile.toPath()
        val coverage = CoverageReports.lcov(report) { source ->
            listOf(home, root).map { it.resolve(source) }.firstOrNull(Files::isRegularFile)
                ?.toRealPath()?.takeIf { it.startsWith(root) }?.let { relativePath(root, it) }
        }
        if (coverage.keys.none { root.resolve(it).startsWith(home) }) {
            throw GradleException("diff-coverage report $report measures no file of front-end directory '$directory' in this checkout.")
        }
        return coverage
    }

    private fun packagePath(file: Path): String =
        (KotlinHeader.packageSegments(file.readText()) + file.fileName.toString()).joinToString("/")
}
