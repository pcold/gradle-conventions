package dev.pmcb.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path

@UntrackedTask(because = "It reads git state that Gradle does not track.")
abstract class DiffSizeTask : DefaultTask() {
    @get:Input abstract val baseRef: Property<String>
    @get:Input abstract val cap: Property<Int>
    @get:Input abstract val planSize: Property<Int>
    @get:Input abstract val testGlobs: ListProperty<String>
    @get:Input abstract val hooksDirectory: Property<String>
    @get:Input abstract val exceptionEnvironment: Property<String>
    @get:Input abstract val exceptionEnvironmentValue: Property<String>
    @get:Internal abstract val projectDirectory: DirectoryProperty
    @get:Internal abstract val exceptionFile: RegularFileProperty

    @TaskAction
    fun checkSize() {
        val top = Git.run(projectDirectory.get().asFile, "rev-parse", "--show-toplevel")
        if (top.code != 0 || top.output.isBlank()) {
            throw GradleException("diff-size requires a git repository.")
        }
        val root = java.io.File(top.output.trim())
        val ref = baseRef.get()
        if (Git.run(root, "rev-parse", "--verify", "--quiet", ref).code != 0) {
            throw GradleException("diff-size cannot resolve base ref '$ref'. Fetch the default branch; a shallow clone may omit it.")
        }
        val mergeBase = Git.run(root, "merge-base", "HEAD", ref)
        if (mergeBase.code != 0 || mergeBase.output.isBlank()) {
            throw GradleException("diff-size cannot find the merge base with '$ref'. Fetch the default branch; a shallow clone may omit it.")
        }
        val counted = count(root.toPath(), mergeBase.output.trim())
        logger.lifecycle("diff-size: $counted non-test lines changed against $ref")
        val excepted = exceptionFile.orNull?.asFile?.exists() == true ||
            (exceptionEnvironment.get().isNotBlank() && exceptionEnvironmentValue.get().isNotBlank())
        if (excepted) {
            if (counted > cap.get()) {
                logger.warn("diff-size: $counted non-test lines changed, over the cap of ${cap.get()}; passing on the size-exception marker")
            }
            return
        }
        if (counted > cap.get()) {
            throw GradleException("diff-size: $counted non-test lines changed, over the cap of ${cap.get()}.")
        }
        if (counted > planSize.get()) {
            logger.warn("diff-size: $counted non-test lines changed, over the plan size of ${planSize.get()}.")
        }
    }

    private fun count(root: Path, mergeBase: String): Int {
        var total = 0
        val fields = Git.require(root.toFile(), "diff", "--numstat", "-z", "-M", mergeBase).split('\u0000')
        var index = 0
        while (index < fields.size) {
            val record = fields[index]
            if (record.isBlank()) {
                index++
                continue
            }
            val parts = record.split('\t', limit = 3)
            val path = if (parts.size == 3 && parts[2].isEmpty()) {
                val renamed = fields.getOrElse(index + 2) { "" }
                index += 3
                renamed
            } else {
                index++
                parts.getOrElse(2) { "" }
            }
            if (parts.size == 3 && parts[0] != "-" && parts[1] != "-" && path.isNotEmpty() && !ignored(path)) {
                total += parts[0].toInt() + parts[1].toInt()
            }
        }
        Git.require(root.toFile(), "ls-files", "--others", "--exclude-standard", "-z").split('\u0000').filter { it.isNotBlank() }.forEach { path ->
            if (!ignored(path)) {
                total += lineCount(root.resolve(path))
            }
        }
        return total
    }

    private fun ignored(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        val first = normalized.substringBefore('/')
        val hook = hooksDirectory.get().trim('/').replace('\\', '/') + "/pre-push"
        if (first == ".gradle" || first == ".kotlin" || first == "build" || normalized == hook) {
            return true
        }
        val candidate = Path.of(normalized)
        return testGlobs.get().any { glob ->
            matches(candidate, glob) || (glob.startsWith("**/") && matches(candidate, glob.removePrefix("**/")))
        }
    }

    private fun matches(path: Path, glob: String): Boolean =
        FileSystems.getDefault().getPathMatcher("glob:$glob").matches(path)

    private fun lineCount(path: Path): Int {
        if (!Files.isRegularFile(path)) return 0
        val bytes = Files.readAllBytes(path)
        if (bytes.isEmpty() || bytes.any { it == 0.toByte() }) return 0
        val newlines = bytes.count { it == '\n'.code.toByte() }
        return if (bytes.last() == '\n'.code.toByte()) newlines else newlines + 1
    }
}
