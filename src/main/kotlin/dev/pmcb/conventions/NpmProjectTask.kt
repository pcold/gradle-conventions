package dev.pmcb.conventions

import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.io.File
import javax.inject.Inject

@DisableCachingByDefault(because = "The result depends on the installed dependencies.")
abstract class NpmProjectTask @Inject constructor(private val processes: ExecOperations) : DefaultTask() {
    @get:Internal abstract val directory: DirectoryProperty
    @get:Input abstract val installArgs: ListProperty<String>
    @get:Input abstract val nodeVersion: Property<String>
    @get:Input abstract val npmScript: Property<String>
    @get:Internal abstract val nodeExecutable: Property<String>
    @get:Internal abstract val searchPath: ListProperty<String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.ABSOLUTE) abstract val trackedFiles: ConfigurableFileCollection

    protected fun npm(arguments: List<String>) {
        processes.exec {
            workingDir(directory)
            environment(NpmProxy.variables(environment.keys))
            val path = environment.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
            environment(path, (searchPath.get() + environment[path]?.toString().orEmpty()).joinToString(File.pathSeparator))
            commandLine(listOf(nodeExecutable.get(), npmScript.get()) + arguments)
        }
    }
}

@DisableCachingByDefault(because = "The installed dependencies are specific to the machine.")
abstract class NpmInstallTask @Inject constructor(processes: ExecOperations) : NpmProjectTask(processes) {
    @get:OutputFile abstract val installedLockfile: RegularFileProperty

    @TaskAction
    fun install() = npm(listOf("ci") + installArgs.get())
}

@DisableCachingByDefault(because = "The result depends on the installed dependencies.")
abstract class NpmScriptTask @Inject constructor(processes: ExecOperations) : NpmProjectTask(processes) {
    @get:Input abstract val script: Property<String>
    @get:InputFiles @get:PathSensitive(PathSensitivity.ABSOLUTE) @get:IgnoreEmptyDirectories abstract val sources: ConfigurableFileCollection
    @get:OutputFile abstract val successStamp: RegularFileProperty

    @TaskAction
    fun check() {
        val manifest = directory.file("package.json").get().asFile
        val scripts = (JsonSlurper().parse(manifest) as? Map<*, *>)?.get("scripts") as? Map<*, *>
        if (scripts?.containsKey(script.get()) != true) {
            throw GradleException("$path cannot run the npm script '${script.get()}' because $manifest does not define it.")
        }
        if (sources.isEmpty) {
            throw GradleException("$path has no source files. Set sourcePatterns to match files in ${directory.get()}.")
        }
        npm(listOf("run", script.get()))
        successStamp.get().asFile.writeText("")
    }
}
