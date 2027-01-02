package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitivity
import java.io.File
import java.util.Properties
import javax.inject.Inject

enum class EmptyPropertyBehavior { IGNORE, PASS_THROUGH }

abstract class ApplicationConventionsExtension @Inject constructor(project: Project) {
    private val rootDirectory = project.isolated.rootProject.projectDirectory

    abstract val mainClass: Property<String>
    abstract val archiveBaseName: Property<String>
    abstract val archiveFileName: Property<String>
    abstract val fatJarTask: Property<String>
    abstract val checkFatJarEnabled: Property<Boolean>
    abstract val zip64: Property<Boolean>
    abstract val mergeServiceFiles: Property<Boolean>
    abstract val developmentPropertiesFile: Property<String>
    abstract val emptyPropertyBehavior: Property<EmptyPropertyBehavior>

    fun loadDevelopmentEnvironment(task: JavaExec) {
        val root = rootDirectory
        val file = developmentPropertiesFile.map { root.file(it) }
        val emptyValues = emptyPropertyBehavior
        task.inputs.property("emptyPropertyBehavior", emptyValues)
        task.inputs.files(file)
            .withPropertyName("developmentProperties")
            .withPathSensitivity(PathSensitivity.NONE)
            .optional()
        task.doFirst {
            val source = file.get().asFile
            if (source.exists()) {
                requireIgnored(source)
                (this as JavaExec).environment(readProperties(source, emptyValues.get()))
            }
        }
    }
}

private fun requireIgnored(file: File) {
    val directory = file.parentFile.canonicalFile
    if (generateSequence(directory) { it.parentFile }.none { it.resolve(".git").exists() }) return
    val result = Git.run(directory, "check-ignore", "--quiet", "--", file.name)
    when (result.code) {
        0 -> return
        1 -> throw GradleException("$file is not ignored by Git. Add it to .gitignore, and remove it from the index if it is tracked.")
        else -> throw GradleException("Git cannot tell whether $file is ignored: ${result.error.trim()}")
    }
}

internal fun readProperties(file: File, emptyValues: EmptyPropertyBehavior): Map<String, String> {
    val properties = Properties()
    file.readText().removePrefix("\uFEFF").reader().use(properties::load)
    return properties.stringPropertyNames().associateWith(properties::getProperty)
        .filterValues { it.isNotEmpty() || emptyValues == EmptyPropertyBehavior.PASS_THROUGH }
}
