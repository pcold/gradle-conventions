package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import java.nio.file.Files
import java.nio.file.Path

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

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun checkSize() {
        val root = Git.repositoryRoot(projectDirectory.get().asFile, "diff-size")
        val ref = baseRef.get()
        val counted = count(root.toPath(), Git.mergeBase(root, ref, "diff-size"))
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
        return Globs.matchesAny(normalized, testGlobs.get())
    }

    private fun lineCount(path: Path): Int {
        if (!Files.isRegularFile(path)) return 0
        val bytes = Files.readAllBytes(path)
        if (bytes.isEmpty() || bytes.any { it == 0.toByte() }) return 0
        val newlines = bytes.count { it == '\n'.code.toByte() }
        return if (bytes.last() == '\n'.code.toByte()) newlines else newlines + 1
    }
}
