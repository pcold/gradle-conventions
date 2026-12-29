package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import java.io.File

abstract class VersionLiteralsTask : DefaultTask() {
    @get:Input abstract val includePatterns: ListProperty<String>
    @get:Input abstract val excludePatterns: ListProperty<String>
    @get:Input abstract val baseRef: Property<String>
    @get:Input abstract val sharedVersions: SetProperty<String>
    @get:Internal abstract val allowlistFile: RegularFileProperty
    @get:Internal abstract val projectDirectory: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun checkLiterals() {
        val root = Git.repositoryRoot(projectDirectory.get().asFile, "version-literals")
        val allowlist = allowlistFile.get().asFile
        val allowed = if (allowlist.isFile) entries(allowlist.readText()) else emptyList()
        val found = literals(Git.require(root, "ls-files", "-z")) { path ->
            File(root, path).takeIf { it.isFile }?.readText().orEmpty()
        }
        val gained = if (allowed.isEmpty()) emptyList() else allowed.minusEach(baseEntries(root, allowlist))
        val failures = found.minusEach(allowed).map {
            "$it is a version literal in a build script. Move the version to a version catalog or a convention plugin. " +
                "A settings script can read a plugin version from a Gradle property."
        } + allowed.minusEach(found).map {
            "${allowlist.name} lists '$it', which no build script contains. Delete the entry."
        } + gained.map {
            "${allowlist.name} gained '$it' over ${baseRef.get()}. The allowlist may only shrink."
        }
        if (failures.isNotEmpty()) {
            throw GradleException(failures.joinToString("\n", prefix = "version-literals:\n"))
        }
    }

    private fun baseEntries(root: File, allowlist: File): List<String> {
        val path = root.toPath().toRealPath().relativize(allowlist.toPath().toRealPath()).joinToString("/")
        if (path.startsWith("../")) {
            throw GradleException("version-literals requires an allowlist inside the git repository.")
        }
        val base = Git.mergeBase(root, baseRef.get(), "version-literals")
        val listed = Git.run(root, "cat-file", "blob", "$base:$path")
        if (listed.code == 0) return entries(listed.output)
        return literals(Git.require(root, "ls-tree", "-r", "-z", "--name-only", base)) { script ->
            Git.require(root, "cat-file", "blob", "$base:$script")
        }
    }

    private fun literals(paths: String, read: (String) -> String): List<String> =
        paths.split('\u0000').distinct()
            .filter { it.isNotEmpty() }
            .filter { Globs.matchesAny(it, includePatterns.get()) && !Globs.matchesAny(it, excludePatterns.get()) }
            .flatMap { path -> VersionLiterals.find(read(path), sharedVersions.get()).map { "$path:$it" } }

    private fun entries(text: String): List<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    private fun List<String>.minusEach(other: List<String>): List<String> {
        val remaining = other.toMutableList()
        return filterNot { remaining.remove(it) }
    }
}
