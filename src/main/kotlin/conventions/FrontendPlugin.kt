package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.FileSystemOperations
import java.lang.module.ModuleDescriptor.Version
import javax.inject.Inject

class FrontendPlugin @Inject constructor(private val fileOperations: FileSystemOperations) : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val catalog = SharedCatalog.of(project)
        val floors = catalog.versionAliases
            .filter { it.startsWith("node.v") && it.endsWith(".floor") }
            .map { SharedCatalog.version(catalog, it) }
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
            toolProperty<Boolean>(project, "node", "download").apply {
                set(true)
                disallowChanges()
            }
            toolProperty<String>(project, "node", "version").apply {
                set(frontend.nodeVersion)
                disallowChanges()
            }
            NodeRepository.preferShared(project)
            FrontendTasks(project, frontend, fileOperations, NODE_PLUGIN).register()
        }
        project.afterEvaluate {
            if (!pluginManager.hasPlugin(NODE_PLUGIN)) {
                throw GradleException("Apply the $NODE_PLUGIN plugin next to conventions.frontend in $displayName.")
            }
            frontend.nodeVersion.finalizeValue()
            requireFloor(frontend.nodeVersion.get(), floors)
        }
    }

    private fun requireFloor(requested: String, floors: List<String>) {
        val floor = floors.firstOrNull { it.substringBefore('.') == requested.substringBefore('.') }
        if (floor == null || Version.parse(requested) < Version.parse(floor)) {
            throw GradleException(
                "Node $requested does not meet a security floor. Use a release at or above one of these " +
                    "in the same major version: ${floors.joinToString()}.",
            )
        }
    }

    private companion object {
        const val NODE_PLUGIN = "com.github.node-gradle.node"
    }
}
