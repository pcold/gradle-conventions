package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.Directory
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.withGroovyBuilder
import org.gradle.language.jvm.tasks.ProcessResources

internal class FrontendTasks(
    private val project: Project,
    private val frontend: FrontendExtension,
    private val fileOperations: FileSystemOperations,
    nodePlugin: String,
) {
    private val prefix = FrontendTaskNames.claimPrefix(project)
    private val npmTask = project.plugins.getPlugin(nodePlugin).javaClass.classLoader
        .loadClass("com.github.gradle.node.npm.task.NpmTask")
        .asSubclass(Task::class.java)
    private val rootFiles = rootFiles(frontend.ignoredFiles)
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

    private fun shareNode() {
        val nodeDir = toolProperty<Directory>(project, "node", "resolvedNodeDir")
        val executable = if (System.getProperty("os.name").startsWith("Windows")) "node.exe" else "bin/node"
        frontend.nodeExecutable.set(install.map { nodeDir.get().file(executable).asFile.path })
        frontend.nodeExecutable.disallowChanges()
    }

    private fun script(name: String, summary: String, script: FrontendScript, configure: Task.() -> Unit): TaskProvider<out Task> =
        npm(name, summary, script.script.map { listOf("run", it) }) {
            dependsOn(install)
            inputs.property("installArgs", frontend.installArgs)
            inputs.files(
                rootFiles,
                frontend.directory.file(".gitignore"),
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

    @Suppress("UNCHECKED_CAST")
    private fun npm(name: String, summary: String, arguments: Provider<List<String>>, configure: Task.() -> Unit): TaskProvider<out Task> =
        project.tasks.register(if (prefix.isEmpty()) name else prefix + name.replaceFirstChar(Char::uppercase), npmTask) {
            group = "frontend"
            description = summary
            withGroovyBuilder {
                (getProperty("args") as ListProperty<String>).set(arguments)
                (getProperty("workingDir") as RegularFileProperty).fileProvider(frontend.directory.asFile)
            }
            inputs.property("nodeVersion", frontend.nodeVersion)
            inputs.property("npmVersion", toolProperty<String>(project, "node", "npmVersion"))
            configure()
        }

    private fun rootFiles(ignored: Provider<Set<String>>): FileCollection =
        project.files(project.fileTree(frontend.directory) { include("*") })
            .filter { it.name !in ignored.get() && it.extension !in setOf("info", "tsbuildinfo") }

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
