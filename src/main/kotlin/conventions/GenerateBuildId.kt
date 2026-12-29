package conventions

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.security.MessageDigest
import java.util.HexFormat

abstract class GenerateBuildId : DefaultTask() {
    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val classes: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val runtimeDependencies: ConfigurableFileCollection

    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val additionalInputs: ConfigurableFileCollection

    @get:Input
    abstract val idLength: Property<Int>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val length = idLength.get()
        if (length < 1 || length > 64) {
            throw GradleException("idLength must be between 1 and 64.")
        }
        val manifest = mutableListOf<Pair<String, String>>()
        collect(classes, manifest)
        collect(runtimeDependencies, manifest)
        collect(additionalInputs, manifest)
        manifest.sortWith(compareBy({ it.first }, { it.second }))
        val digest = sha256(manifest.joinToString("\n") { "${it.first} ${it.second}" }.toByteArray())
        val output = outputFile.get().asFile
        output.parentFile.mkdirs()
        output.writeText(digest.take(length))
    }

    private fun collect(files: FileCollection, manifest: MutableList<Pair<String, String>>) {
        files.asFileTree.visit {
            if (!isDirectory) {
                manifest.add(path.replace('\\', '/') to sha256(file.readBytes()))
            }
        }
    }

    private fun sha256(bytes: ByteArray): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
}
