package dev.pmcb.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.nio.file.Files
import java.nio.file.Path
import javax.inject.Inject

@DisableCachingByDefault(because = "Unpacking the archive again is faster than a cache download.")
abstract class InstallNodeTask @Inject constructor(
    private val files: FileSystemOperations,
    private val archives: ArchiveOperations,
) : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val archive: ConfigurableFileCollection
    @get:OutputDirectory abstract val destination: DirectoryProperty

    @TaskAction
    fun install() {
        val file = archive.singleFile
        files.sync {
            from(if (file.extension == "zip") archives.zipTree(file) else archives.tarTree(file))
            into(destination)
        }
        val scripts = Path.of("lib/node_modules/npm/bin")
        val root = destination.get().asFile.listFiles().orEmpty().single().toPath()
        if (!Files.isDirectory(root.resolve(scripts))) return
        listOf("npm", "npx").forEach { command ->
            val link = root.resolve("bin/$command")
            Files.deleteIfExists(link)
            Files.createSymbolicLink(link, Path.of("..").resolve(scripts).resolve("$command-cli.js"))
        }
    }
}
