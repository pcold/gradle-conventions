package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.ModuleIdentifier
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.GroovyBuilderScope
import org.gradle.kotlin.dsl.withGroovyBuilder
import java.lang.module.ModuleDescriptor.Version

object SecurityFloors {
    private val buildscriptLibraries = listOf("jackson-bom", "freemarker", "guava")

    fun apply(project: Project) {
        val buildscript = project.buildscript
        buildscript.dependencies.components.all(JacksonPlatformRule::class.java)
        constrain(project, buildscript.configurations.getByName("classpath"), buildscript.dependencies, buildscriptLibraries)
        project.configurations.named { it.startsWith("ktlint") }.configureEach {
            constrain(project, this, project.dependencies, listOf("logback-classic", "logback-core"))
        }
        project.configurations.named { it == ContainerImagePlugin.JIB }.configureEach {
            constrain(project, this, project.dependencies, listOf("jackson-bom", "guava"))
        }
        project.pluginManager.withPlugin("org.jlleitschuh.gradle.ktlint") {
            val version = SharedCatalog.version(SharedCatalog.of(project), "ktlint-cli")
            toolProperty(project, "ktlint", "version") { "set"(version) }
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
        components.mapNotNull { it.moduleVersion }.forEach { selected ->
            val floor = floors[selected.module] ?: jacksonFloor(selected.module, floors)
            if (floor != null && Version.parse(selected.version) < Version.parse(floor)) {
                throw GradleException("$selected is below the security floor $floor.")
            }
        }
    }

    private fun jacksonFloor(module: ModuleIdentifier, floors: Map<ModuleIdentifier, String>): String? {
        if (!module.group.startsWith("com.fasterxml.jackson.")) return null
        val floor = floors.entries.firstOrNull { it.key.name == "jackson-bom" }?.value
        return if (module.name == "jackson-annotations") floor?.substringBeforeLast('.') else floor
    }
}

@CacheableRule
abstract class JacksonPlatformRule : ComponentMetadataRule {
    override fun execute(context: ComponentMetadataContext) {
        if (context.details.id.group.startsWith("com.fasterxml.jackson.")) {
            context.details.belongsTo("com.fasterxml.jackson:jackson-bom:2.12.0", false)
        }
    }
}

internal fun <T> toolProperty(project: Project, extension: String, name: String, action: GroovyBuilderScope.() -> T): T =
    project.extensions.getByName(extension).withGroovyBuilder { getProperty(name) }!!.withGroovyBuilder(action)

@Suppress("UNCHECKED_CAST")
internal fun <T : Any> propertyOf(target: Any, name: String): Property<T> =
    target.withGroovyBuilder { getProperty(name) } as Property<T>
