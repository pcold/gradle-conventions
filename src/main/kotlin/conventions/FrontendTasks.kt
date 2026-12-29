package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.withGroovyBuilder
import org.gradle.language.jvm.tasks.ProcessResources

internal class FrontendTasks(private val project: Project, private val frontend: FrontendExtension, nodePlugin: String) {
    private val prefix = FrontendTaskNames.claimPrefix(project)
    private val npmTask = project.plugins.getPlugin(nodePlugin).javaClass.classLoader
        .loadClass("com.github.gradle.node.npm.task.NpmTask")
        .asSubclass(Task::class.java)
    private val rootFiles = project.files(project.fileTree(frontend.directory) { include("*") })
        .filter { it.name != ".eslintcache" && it.extension != "tsbuildinfo" }
    private val install = npm("uiInstall", "Installs the locked front-end dependencies.", frontend.installArgs.map { listOf("ci") + it }) {
        inputs.files(
            listOf("package.json", "package-lock.json", "npm-shrinkwrap.json", ".npmrc").map { frontend.directory.file(it) },
        ).withPropertyName("lockfiles")
        outputs.file(frontend.directory.file("node_modules/.package-lock.json")).withPropertyName("installedLockfile")
    }

    fun register() {
        val build = script("uiBuild", "Builds the front-end production bundle.", frontend.build) {
            val output = frontend.outputDir
            outputs.dir(output).withPropertyName("bundle")
            doLast {
                if (output.get().asFileTree.isEmpty) {
                    throw GradleException("$name wrote nothing to ${output.get()}. Set outputDir to the directory the script writes.")
                }
            }
        }
        val test = script("uiTest", "Runs the front-end tests with coverage.", frontend.test) {
            outputs.file(frontend.lcovReport).withPropertyName("lcovReport")
            outputs.dirs(frontend.additionalTestOutputs).withPropertyName("additionalTestOutputs")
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
            configure()
        }

    private fun stampSuccess(task: Task) {
        val stamp = project.layout.buildDirectory.file("${task.name}/passed")
        task.outputs.file(stamp).withPropertyName("successStamp")
        task.doLast { stamp.get().asFile.writeText("") }
    }
}
