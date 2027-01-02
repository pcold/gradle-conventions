package dev.pmcb.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.provider.Property
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

@DisableCachingByDefault(because = "Hashing the inputs costs about as much as a cache lookup.")
abstract class GenerateBuildId : DefaultTask() {
    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classes: ConfigurableFileCollection

    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resources: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val runtimeDependencies: ConfigurableFileCollection

    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val additionalInputs: ConfigurableFileCollection

    @get:Input
    abstract val idLength: Property<Int>

    @get:Input
    abstract val resourcePath: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val length = idLength.get()
        if (length < 1 || length > 64) {
            throw GradleException("idLength must be between 1 and 64.")
        }
        val relative = resourcePath.get().replace('\\', '/')
        if (!isSafeResourcePath(relative)) {
            throw GradleException("resourcePath must be a relative path.")
        }
        val manifest = mutableListOf<Pair<String, String>>()
        val generatedRoot = outputDirectory.get().asFile.canonicalFile.toPath()
        collect(classes, manifest, generatedRoot)
        collect(resources, manifest, generatedRoot)
        collect(runtimeDependencies, manifest, generatedRoot)
        collect(additionalInputs, manifest, generatedRoot)
        manifest.sortWith(compareBy({ it.first }, { it.second }))
        val digest = sha256(manifest.joinToString("\n") { "${it.first} ${it.second}" }.toByteArray())
        val root = outputDirectory.get().asFile
        root.deleteRecursively()
        root.mkdirs()
        val output = root.resolve(relative)
        output.parentFile.mkdirs()
        output.writeText(digest.take(length))
    }

    private fun collect(
        files: FileCollection,
        manifest: MutableList<Pair<String, String>>,
        generatedRoot: Path,
    ) {
        files.asFileTree.visit {
            if (!isDirectory && !file.canonicalFile.toPath().startsWith(generatedRoot)) {
                manifest.add(path.replace('\\', '/') to sha256(file.readBytes()))
            }
        }
    }

    private fun isSafeResourcePath(path: String): Boolean {
        if (path.isBlank() || Path.of(path).isAbsolute) {
            return false
        }
        return path.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    private fun sha256(bytes: ByteArray): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
}
