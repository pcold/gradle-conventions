package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.TaskAction
import java.io.File

abstract class VersionLiteralsTask : DefaultTask() {
    @get:Nested abstract val settings: Property<VersionLiteralsExtension>
    @get:Input abstract val rootCatalogNames: SetProperty<String>
    @get:Internal abstract val projectDirectory: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun checkLiterals() {
        val top = Git.run(projectDirectory.get().asFile, "rev-parse", "--show-toplevel")
        if (top.code != 0) throw GradleException("version-literals requires a git repository.")
        val root = File(top.output.trim())
        val allowlist = settings.get().allowlistFile.get().asFile
        val allowed = if (allowlist.isFile) entries(allowlist.readText()) else emptyList()
        val found = literals(root) { path -> File(root, path).takeIf { it.isFile }?.readText() }
        val gained = if (allowed.isEmpty()) emptyList() else allowed.minusEach(baseEntries(root, allowlist))
        val failures = found.minusEach(allowed).map {
            "$it is a version literal in a build script. Read the version from a version catalog or a convention plugin, " +
                "or read a plugin version from providers.gradleProperty."
        } + allowed.minusEach(found).map {
            "${allowlist.name} lists '$it', which no build script contains. Delete the entry."
        } + gained.map {
            "${allowlist.name} gained '$it' over ${settings.get().baseRef.get()}. The allowlist may only shrink."
        }
        if (failures.isNotEmpty()) throw GradleException(failures.joinToString("\n", prefix = "version-literals:\n"))
    }

    private fun baseEntries(root: File, allowlist: File): List<String> {
        val path = root.toPath().toRealPath().relativize(allowlist.toPath().toRealPath()).joinToString("/")
        if (path.startsWith("../")) throw GradleException("version-literals requires an allowlist inside the git repository.")
        val ref = settings.get().baseRef.get()
        val mergeBase = Git.run(root, "merge-base", "HEAD", ref)
        if (mergeBase.code != 0) {
            throw GradleException("version-literals cannot find the merge base with '$ref'. Fetch it; a shallow clone may omit it.")
        }
        val base = mergeBase.output.trim()
        val read = { file: String -> Git.run(root, "cat-file", "blob", "$base:$file").takeIf { it.code == 0 }?.output }
        return read(path)?.let(::entries) ?: literals(root, "--with-tree=$base", read = read)
    }

    private fun literals(root: File, vararg options: String, read: (String) -> String?): List<String> {
        val included = settings.get().includePatterns.get().map { ":(glob)$it" }.ifEmpty { return emptyList() }
        val excluded = settings.get().excludePatterns.get().map { ":(glob,exclude)$it" }
        val shared = setOf(settings.get().sharedVersion.get(), SharedCatalog.pluginVersion)
        val catalogs = settings.get().catalogNames.get() + rootCatalogNames.get()
        return Git.require(root, "ls-files", "-z", *options, "--", *(included + excluded).toTypedArray())
            .split('\u0000').filter { it.isNotEmpty() }.distinct()
            .flatMap { path ->
                VersionLiterals(read(path).orEmpty(), !path.endsWith(".gradle"), shared, catalogs).find().map { "$path:$it" }
            }
    }

    private fun entries(text: String): List<String> =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    private fun List<String>.minusEach(other: List<String>): List<String> {
        val remaining = other.toMutableList()
        return filterNot { remaining.remove(it) }
    }
}
