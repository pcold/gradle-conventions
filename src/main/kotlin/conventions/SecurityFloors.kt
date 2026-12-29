package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.withGroovyBuilder
import java.lang.module.ModuleDescriptor.Version

object SecurityFloors {
    private val buildscriptLibraries = listOf("jackson-bom", "freemarker", "guava")

    fun apply(project: Project) {
        val buildscript = project.buildscript
        constrain(project, buildscript.configurations.getByName("classpath"), buildscript.dependencies, buildscriptLibraries)
        project.configurations.named { it.startsWith("ktlint") }.configureEach {
            constrain(project, this, project.dependencies, listOf("logback-classic"))
        }
        project.pluginManager.withPlugin("org.jlleitschuh.gradle.ktlint") {
            val version = SharedCatalog.version(SharedCatalog.of(project), "ktlint-cli")
            toolProperty<String>(project, "ktlint", "version").set(version)
        }
    }

    private fun constrain(
        project: Project,
        configuration: Configuration,
        dependencies: DependencyHandler,
        aliases: List<String>,
    ) {
        val libraries = project.provider {
            val catalog = SharedCatalog.of(project)
            aliases.map { catalog.findLibrary(it).get().get() }
        }
        configuration.dependencyConstraints.addAllLater(
            libraries.map { floors -> floors.map { dependencies.constraints.create(it) } },
        )
        configuration.incoming.afterResolve {
            requireFloors(libraries.get(), resolutionResult.allComponents)
        }
    }

    private fun requireFloors(
        libraries: List<MinimalExternalModuleDependency>,
        components: Set<ResolvedComponentResult>,
    ) {
        val floors = libraries.associate { it.module to it.versionConstraint.requiredVersion }
        val impliedFloors = components
            .filter { it.moduleVersion?.module in floors }
            .flatMap { component -> component.dependencies.filter { it.isConstraint }.map { it.requested } }
            .filterIsInstance<ModuleComponentSelector>()
            .associate { it.moduleIdentifier to it.version }
        val allFloors = impliedFloors + floors
        components.mapNotNull { it.moduleVersion }.forEach { selected ->
            val floor = allFloors[selected.module]
            if (floor != null && Version.parse(selected.version) < Version.parse(floor)) {
                throw GradleException("$selected is below the security floor $floor.")
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
internal fun <T : Any> toolProperty(project: Project, extension: String, name: String): Property<T> =
    project.extensions.getByName(extension).withGroovyBuilder { getProperty(name) } as Property<T>
