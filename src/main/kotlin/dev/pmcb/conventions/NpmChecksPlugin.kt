package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Project
import org.gradle.api.reflect.TypeOf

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
            if (!project.pluginManager.hasPlugin("dev.pmcb.conventions.frontend")) {
                mapOf("download" to true, "version" to catalogVersion).forEach { (setting, value) ->
                    toolProperty(project, "node", setting) { "convention"(value) }
                }
            }
            NodeRepository.preferShared(project)
        }
        project.afterEvaluate {
            if (!pluginManager.hasPlugin(NODE_PLUGIN)) {
                throw GradleException("Apply the $NODE_PLUGIN plugin next to dev.pmcb.conventions.npm-checks in $displayName.")
            }
            NpmProjectTasks(this).register(npmProjects.toList())
        }
    }

    private companion object {
        const val NODE_PLUGIN = "com.github.node-gradle.node"
    }
}
