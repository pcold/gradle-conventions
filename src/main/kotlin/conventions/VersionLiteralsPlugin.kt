package conventions

import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal

abstract class VersionLiteralsExtension {
    @get:Input abstract val includePatterns: ListProperty<String>
    @get:Input abstract val excludePatterns: ListProperty<String>
    @get:Internal abstract val allowlistFile: RegularFileProperty
    @get:Input abstract val baseRef: Property<String>
    @get:Input abstract val catalogNames: SetProperty<String>
    @get:Input abstract val sharedVersion: Property<String>
}

class VersionLiteralsPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("versionLiterals", VersionLiteralsExtension::class.java)
        extension.includePatterns.convention(listOf("**/*.gradle.kts", "**/*.gradle"))
        extension.allowlistFile.convention(project.layout.projectDirectory.file("version-literal-allowlist.txt"))
        extension.baseRef.convention("origin/main")
        extension.sharedVersion.convention(project.providers.gradleProperty("conventions.version").orElse(SharedCatalog.pluginVersion))
        project.pluginManager.apply("base")
        val versionLiterals = project.tasks.register("versionLiterals", VersionLiteralsTask::class.java) {
            settings.set(extension)
            rootCatalogNames.set(project.extensions.findByType(VersionCatalogsExtension::class.java)?.catalogNames.orEmpty())
            projectDirectory.set(project.layout.projectDirectory)
        }
        project.tasks.named("check").configure { dependsOn(versionLiterals) }
    }
}
