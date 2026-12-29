package conventions

import org.gradle.api.GradleException
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import java.lang.module.ModuleDescriptor.Version

interface FrontendExtension {
    val nodeVersion: Property<String>
    val directory: DirectoryProperty
    val coverageConfigFile: RegularFileProperty
    val previousCoverageConfigFile: RegularFileProperty
    val coverageConfigs: NamedDomainObjectContainer<CoverageConfig>
    val removedCoverageConfigFiles: ConfigurableFileCollection
    val coverageBaseRef: Property<String>
}

class FrontendPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val catalog = SharedCatalog.of(project)
        val floors = catalog.versionAliases
            .filter { it.startsWith("node.v") && it.endsWith(".floor") }
            .map { SharedCatalog.version(catalog, it) }
        val frontend = project.extensions.create("frontend", FrontendExtension::class.java)
        frontend.nodeVersion.convention(SharedCatalog.version(catalog, "node-runtime"))
        frontend.directory.convention(project.layout.projectDirectory.dir("ui"))
        CoverageThresholdChecks(project, frontend).register()
        project.pluginManager.withPlugin("com.github.node-gradle.node") {
            toolProperty<Boolean>(project, "node", "download").convention(true)
            toolProperty<String>(project, "node", "version").apply {
                set(frontend.nodeVersion)
                disallowChanges()
            }
        }
        project.afterEvaluate {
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
}
