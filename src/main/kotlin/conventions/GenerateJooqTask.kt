package conventions

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

@CacheableTask
abstract class GenerateJooqTask : JavaExec() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val migrationsDirectory: DirectoryProperty

    @get:Input
    abstract val schemaName: Property<String>

    @get:Input
    abstract val flywaySchema: Property<String>

    @get:Input
    abstract val packageName: Property<String>

    @get:Input
    abstract val postgresImage: Property<String>

    @get:Input
    @get:Optional
    abstract val postgresPortRange: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    override fun exec() {
        val paths = listOf(migrationsDirectory, outputDirectory).map { it.get().asFile.relativeTo(workingDir).path }
        val names = listOf(schemaName, flywaySchema, packageName, postgresImage).map { it.get() }
        setArgs(paths + names + listOfNotNull(postgresPortRange.orNull))
        super.exec()
    }
}
