package conventions

import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension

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
