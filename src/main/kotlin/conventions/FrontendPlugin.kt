package conventions

import org.gradle.api.Project
import org.gradle.api.provider.Property

interface FrontendExtension {
    val nodeVersion: Property<String>
}

class FrontendPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val catalog = SharedCatalog.of(project)
        val frontend = project.extensions.create("frontend", FrontendExtension::class.java)
        frontend.nodeVersion.convention(SharedCatalog.version(catalog, "node-runtime"))
        project.pluginManager.withPlugin("com.github.node-gradle.node") {
            toolProperty<Boolean>(project, "node", "download").convention(true)
            toolProperty<String>(project, "node", "version").apply {
                set(frontend.nodeVersion)
                disallowChanges()
            }
        }
        project.afterEvaluate {
            frontend.nodeVersion.finalizeValue()
            NodeFloor.require(project, frontend.nodeVersion.get())
        }
    }
}
