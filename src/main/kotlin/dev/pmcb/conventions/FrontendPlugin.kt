package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.FileSystemOperations
import javax.inject.Inject

class FrontendPlugin @Inject constructor(private val fileOperations: FileSystemOperations) : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val catalog = SharedCatalog.of(project)
        val frontend = project.extensions.create("frontend", FrontendExtension::class.java)
        frontend.nodeVersion.convention(SharedCatalog.version(catalog, "node-runtime"))
        frontend.directory.convention(project.layout.projectDirectory.dir("ui"))
        frontend.sourceDirs.from(frontend.directory.dir("src"))
        frontend.ignoredFiles.addAll(".DS_Store", ".eslintcache")
        frontend.outputDir.convention(frontend.directory.dir("dist"))
        frontend.lcovReport.convention(frontend.directory.file("coverage/lcov.info"))
        frontend.build.script.convention("build")
        frontend.test.script.convention("test:coverage")
        frontend.lint.script.convention("lint")
        frontend.formatCheck.script.convention("format:check")
        project.pluginManager.apply("base")
        project.pluginManager.withPlugin(NODE_PLUGIN) {
            mapOf("download" to true, "version" to frontend.nodeVersion).forEach { (name, value) ->
                toolProperty(project, "node", name) {
                    "set"(value)
                    "disallowChanges"()
                }
            }
            NodeRepository.preferShared(project)
            FrontendTasks(project, frontend, fileOperations).register()
        }
        project.afterEvaluate {
            if (!pluginManager.hasPlugin(NODE_PLUGIN)) {
                throw GradleException("Apply the $NODE_PLUGIN plugin next to dev.pmcb.conventions.frontend in $displayName.")
            }
            frontend.nodeVersion.finalizeValue()
            NodeFloor.require(project, frontend.nodeVersion.get())
            NpmDirectories.claim(project, frontend)
        }
    }

    private companion object {
        const val NODE_PLUGIN = "com.github.node-gradle.node"
    }
}
