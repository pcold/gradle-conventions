package conventions

import org.gradle.api.GradleException
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Project
import org.gradle.api.reflect.TypeOf
import org.gradle.kotlin.dsl.withGroovyBuilder

class NpmChecksPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val catalogVersion = SharedCatalog.version(SharedCatalog.of(project), "node-runtime")
        val npmProjects = project.objects.domainObjectContainer(NpmProject::class.java)
        project.extensions.add(object : TypeOf<NamedDomainObjectContainer<NpmProject>>() {}, "npmChecks", npmProjects)
        npmProjects.configureEach {
            taskPrefix.convention(name)
            sourcePatterns.convention(listOf("**"))
            nodeVersion.convention(catalogVersion)
        }
        project.pluginManager.apply("base")
        project.pluginManager.withPlugin(NODE_PLUGIN) {
            if (!project.pluginManager.hasPlugin("conventions.frontend")) {
                val node = project.extensions.getByName("node")
                mapOf("download" to true, "version" to catalogVersion).forEach { (setting, value) ->
                    node.withGroovyBuilder { getProperty(setting) }!!.withGroovyBuilder { "convention"(value) }
                }
            }
        }
        project.afterEvaluate {
            if (!pluginManager.hasPlugin(NODE_PLUGIN)) {
                throw GradleException("Apply the $NODE_PLUGIN plugin next to conventions.npm-checks in $displayName.")
            }
            NpmProjectTasks(this).register(npmProjects.toList())
        }
    }

    private companion object {
        const val NODE_PLUGIN = "com.github.node-gradle.node"
    }
}
