package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.TaskProvider
import org.gradle.language.jvm.tasks.ProcessResources
import java.io.File

internal class FrontendTasks(
    private val project: Project,
    private val frontend: FrontendExtension,
    private val fileOperations: FileSystemOperations,
) {
    private val prefix = FrontendTaskNames.claimPrefix(project)
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val nodeExecutable = installation("nodeSetup").map { it.resolve(if (windows) "node.exe" else "bin/node") }
    private val npmScript = installation("npmSetup")
        .map { it.resolve(if (windows) "node_modules/npm/bin/npm-cli.js" else "lib/node_modules/npm/bin/npm-cli.js") }
    private val binaries = listOf("npmSetup", "nodeSetup").map { name -> installation(name).map { if (windows) it else it.resolve("bin") } }
    private val install = npm("uiInstall", "Installs the locked front-end dependencies.", frontend.installArgs.map { listOf("ci") + it }) {
        inputs.files(
            listOf("package.json", "package-lock.json", "npm-shrinkwrap.json", ".npmrc").map { frontend.directory.file(it) },
            frontend.installInputs,
        ).withPropertyName("installInputs")
        outputs.file(frontend.directory.file("node_modules/.package-lock.json")).withPropertyName("installedLockfile")
    }

    fun register() {
        val build = script("uiBuild", "Builds the front-end production bundle.", frontend.build) {
            outputs.dir(frontend.outputDir).withPropertyName("bundle")
            requireWritten(this, frontend.outputDir, "outputDir")
        }
        val test = script("uiTest", "Runs the front-end tests with coverage.", frontend.test) {
            outputs.file(frontend.lcovReport).withPropertyName("lcovReport")
            outputs.dirs(frontend.additionalTestOutputs).withPropertyName("additionalTestOutputs")
            requireWritten(this, frontend.lcovReport, "lcovReport")
            stampSuccess(this)
        }
        val lint = script("uiLint", "Lints the front end.", frontend.lint, ::stampSuccess)
        val formatCheck = script("uiFormatCheck", "Checks the front-end formatting.", frontend.formatCheck, ::stampSuccess)
        project.tasks.named("check") { dependsOn(test, lint, formatCheck) }
        shareNode()
        project.afterEvaluate {
            frontend.resourcePath.finalizeValue()
            if (frontend.resourcePath.isPresent) {
                tasks.named("processResources", ProcessResources::class.java) {
                    from(build) { into(frontend.resourcePath.get()) }
                }
            }
        }
    }

    private fun installation(setupTask: String): Provider<File> =
        project.tasks.named(setupTask).map { it.outputs.files.singleFile }

    private fun shareNode() {
        frontend.nodeExecutable.set(install.map { nodeExecutable.get().path })
        frontend.nodeExecutable.disallowChanges()
    }

    private fun script(name: String, summary: String, script: FrontendScript, configure: Task.() -> Unit): TaskProvider<Exec> =
        npm(name, summary, script.script.map { listOf("run", it) }) {
            dependsOn(install)
            inputs.property("installArgs", frontend.installArgs)
            inputs.files(
                rootFiles(),
                frontend.directory.dir("public"),
                project.file(".editorconfig"),
                project.rootDir.resolve(".editorconfig"),
                frontend.sourceDirs,
                frontend.installInputs,
                frontend.extraInputs,
                script.inputs,
            ).withPropertyName("sources").ignoreEmptyDirectories()
            configure()
        }

    private fun npm(name: String, summary: String, arguments: Provider<List<String>>, configure: Task.() -> Unit): TaskProvider<Exec> =
        project.tasks.register(if (prefix.isEmpty()) name else prefix + name.replaceFirstChar(Char::uppercase), Exec::class.java) {
            group = "frontend"
            description = summary
            dependsOn("nodeSetup", "npmSetup")
            inputs.property("arguments", arguments)
            inputs.property("nodeVersion", frontend.nodeVersion)
            inputs.property("npmScript", npmScript.map { it.path })
            val task = this
            val directory = frontend.directory
            val node = nodeExecutable
            val npm = npmScript
            val searchPath = binaries
            doFirst {
                val consumerArguments = task.args.orEmpty()
                task.environment(NpmProxy.variables(task.environment.keys))
                val variable = task.environment.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
                val inherited = task.environment[variable]?.toString().orEmpty()
                task.environment(variable, (searchPath.map { it.get().path } + inherited).joinToString(File.pathSeparator))
                task.setWorkingDir(directory.get().asFile)
                task.commandLine(listOf(node.get().path, npm.get().path) + arguments.get() + consumerArguments)
            }
            configure()
        }

    private fun rootFiles(): Provider<List<File>> =
        project.providers.of(FrontendRootFiles::class.java) {
            parameters.directory.set(frontend.directory)
            parameters.ignoredFiles.set(frontend.ignoredFiles)
        }

    private fun requireWritten(task: Task, output: Provider<out FileSystemLocation>, setting: String) {
        val files = fileOperations
        task.doFirst {
            val location = output.get().asFile
            if (inputs.files.any { it.startsWith(location) || location.startsWith(it) }) {
                throw GradleException(
                    "$location overlaps the inputs of $name. Set frontend.$setting to a path that holds only output, " +
                        "or add the name of a generated file to frontend.ignoredFiles.",
                )
            }
            files.delete { delete(location) }
        }
        task.doLast {
            val location = output.get().asFile
            if (location.walk().none { it.isFile }) {
                throw GradleException("$name did not write $location. Set frontend.$setting to the path the script writes.")
            }
        }
    }

    private fun stampSuccess(task: Task) {
        val stamp = project.layout.buildDirectory.file("${task.name}/passed")
        task.outputs.file(stamp).withPropertyName("successStamp")
        task.doLast { stamp.get().asFile.writeText("") }
    }
}
