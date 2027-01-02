package dev.pmcb.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.HexFormat

@UntrackedTask(because = "It reads git history that Gradle does not track.")
abstract class CheckMigrationsTask : DefaultTask() {
    @get:Input abstract val directory: Property<String>
    @get:Input @get:Optional abstract val latestMigrationFile: Property<String>
    @get:Input abstract val baseRef: Property<String>
    @get:Input abstract val modeChangePolicy: Property<ModeChangePolicy>
    @get:Internal abstract val projectDirectory: DirectoryProperty

    @TaskAction
    fun checkMigrations() {
        val root = generateSequence(projectDirectory.get().asFile) { it.parentFile }.firstOrNull { it.resolve(".git").exists() }
            ?: throw GradleException("migrations requires a git repository.")
        val relative = Path.of(directory.get())
        val folder = root.toPath().resolve(relative)
        if (
            directory.get().isBlank() || relative.isAbsolute || !Files.isDirectory(folder) ||
            folder.toRealPath() != root.toPath().toRealPath().resolve(relative)
        ) {
            throw GradleException(
                "migrations directory '${directory.get()}' must exist, be relative to the repository root and contain no symbolic links.",
            )
        }
        val prefix = relative.joinToString("/")
        val history = MigrationHistory(root, prefix, baseRef.get())
        val (links, files) = Files.walk(folder).use { paths -> paths.filter { !Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) }.toList() }
            .partition { Files.isSymbolicLink(it) }
        val present = files.associateBy { folder.relativize(it).joinToString("/") }
        val versioned = present.filterKeys { MigrationHistory.version(it) != null }

        val violations = links.map { "$prefix/${folder.relativize(it).joinToString("/")} is a symbolic link; use a regular file." } +
            present.keys.filter(MigrationHistory::malformed).map { "$prefix/$it is malformed; name it V<integer>__<description>.sql." } +
            landedViolations(prefix, history, versioned) +
            versionViolations(prefix, history, versioned) +
            listOfNotNull(lockViolation(root.toPath(), prefix, versioned.keys))
        if (violations.isNotEmpty()) {
            throw GradleException(violations.sorted().joinToString("\n", prefix = "migrations check failed:\n"))
        }
    }

    private fun landedViolations(prefix: String, history: MigrationHistory, versioned: Map<String, Path>): List<String> =
        history.landed.mapNotNull { (name, landed) ->
            val file = versioned[name]
            val head = history.head[name]
            when {
                file == null || head == null -> "$prefix/$name has landed and was deleted or renamed; $RESTORE"
                !sameContent(file, landed, head) -> "$prefix/$name has landed and was edited; $RESTORE"
                modeChangePolicy.get() == ModeChangePolicy.REJECT && (head.executable != landed.executable || modeDiffers(file, landed)) ->
                    "$prefix/$name has landed and only its file mode changed; restore the mode and commit it."
                else -> null
            }
        }

    private fun versionViolations(prefix: String, history: MigrationHistory, versioned: Map<String, Path>): List<String> {
        val duplicates = (versioned.keys + history.tip.keys).groupBy { MigrationHistory.version(it) }.filterValues { it.size > 1 }
            .map { (version, names) -> "$prefix has duplicate version $version: ${names.sorted().joinToString()}." }
        val added = versioned.filterKeys { it !in history.landed }
        val taken = added.filter { (name, file) -> history.tip[name]?.let { !sameContent(file, it, history.head[name]) } == true }
            .map { (name, _) -> "$prefix/$name has a duplicate version: ${baseRef.get()} has a different file with that name." }
        val highest = history.landed.keys.mapNotNull { MigrationHistory.version(it) }.maxOrNull() ?: return duplicates + taken
        val low = added.keys.filter { MigrationHistory.version(it)!! <= highest }
            .map { "$prefix/$it is new but its version is not above $highest, the highest version at the merge base." }
        return duplicates + taken + low
    }

    private fun lockViolation(root: Path, prefix: String, names: Set<String>): String? {
        val lock = latestMigrationFile.orNull ?: return null
        val file = root.resolve(lock)
        val latest = names.maxWithOrNull(compareBy({ MigrationHistory.version(it) }, { it })).orEmpty()
        val recorded = if (Files.isRegularFile(file)) Files.readString(file).removeSuffix("\n").removeSuffix("\r") else ""
        return if (recorded == latest) null else "$lock is stale; its only line must be '$latest', the highest version in $prefix."
    }

    private fun sameContent(file: Path, expected: MigrationHistory.Entry, head: MigrationHistory.Entry?): Boolean {
        if (head != null && head.id != expected.id) return false
        val bytes = Files.readAllBytes(file)
        val unconverted = String(bytes, Charsets.ISO_8859_1).replace("\r\n", "\n").toByteArray(Charsets.ISO_8859_1)
        return blobId(bytes, expected.id.length) == expected.id ||
            (head != null && blobId(unconverted, expected.id.length) == expected.id)
    }

    private fun blobId(bytes: ByteArray, length: Int): String {
        val digest = MessageDigest.getInstance(if (length == 40) "SHA-1" else "SHA-256")
        digest.update("blob ${bytes.size}\u0000".toByteArray())
        return HexFormat.of().formatHex(digest.digest(bytes))
    }

    private fun modeDiffers(file: Path, landed: MigrationHistory.Entry): Boolean =
        "posix" in file.fileSystem.supportedFileAttributeViews() &&
            (PosixFilePermission.OWNER_EXECUTE in Files.getPosixFilePermissions(file)) != landed.executable

    private companion object {
        const val RESTORE = "restore it, commit that and add a new migration."
    }
}
