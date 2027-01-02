package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.withGroovyBuilder
import java.io.File

internal class NodeInstallation(windows: Boolean, val setupTasks: List<String>, node: Provider<File>, npm: Provider<File>) {
    val executable: Provider<String> = node.map { it.resolve(if (windows) "node.exe" else "bin/node").path }
    val npmScript: Provider<String> = npm.map { it.resolve(if (windows) NPM_SCRIPT else "lib/$NPM_SCRIPT").path }
    val searchPath: List<Provider<String>> = listOf(npm, node).map { root -> root.map { if (windows) it.path else it.resolve("bin").path } }

    private companion object {
        const val NPM_SCRIPT = "node_modules/npm/bin/npm-cli.js"
    }
}

internal class NodeInstallations(private val project: Project) {
    private val sharedVersion = nodeSetting("version").toString()
    private val platform = nodeSetting("resolvedPlatform").withGroovyBuilder { "getName"().toString() to "getArch"().toString() }
    private val windows = platform.first == "win"
    private val separate = mutableMapOf<String, NodeInstallation>()

    fun of(version: String): NodeInstallation {
        if (nodeSetting("download") != true) {
            throw GradleException(
                "dev.pmcb.conventions.npm-checks installs Node $version, so node.download must stay true in ${project.displayName}.",
            )
        }
        if (version != sharedVersion) return separate.getOrPut(version) { install(version) }
        return NodeInstallation(windows, listOf("nodeSetup", "npmSetup"), sharedDirectory("nodeSetup"), sharedDirectory("npmSetup"))
    }

    private fun nodeSetting(name: String): Any =
        project.extensions.getByName("node").withGroovyBuilder { getProperty(name) }!!.withGroovyBuilder { "get"() }!!

    private fun sharedDirectory(task: String): Provider<File> = project.tasks.named(task).map { it.outputs.files.singleFile }

    private fun install(version: String): NodeInstallation {
        val (system, architecture) = platform
        val nodeArchive = project.configurations.detachedConfiguration(
            project.dependencies.create("org.nodejs:node:$version:$system-$architecture@${if (windows) "zip" else "tar.gz"}"),
        )
        val parent = project.layout.buildDirectory.dir("npm-checks/node-$version")
        val root = parent.map { it.dir("node-v$version-$system-$architecture").asFile }
        val setup = project.tasks.register("npmChecksNodeSetup$version", InstallNodeTask::class.java) {
            description = "Installs Node $version for the npm projects that request it."
            archive.from(nodeArchive)
            destination.set(parent)
        }
        return NodeInstallation(windows, listOf(setup.name), root, root)
    }
}
