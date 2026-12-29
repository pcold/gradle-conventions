package conventions

import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension

class VersionLiteralsPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("versionLiterals", VersionLiteralsExtension::class.java)
        extension.includePatterns.convention(listOf("**/*.gradle.kts", "**/*.gradle"))
        extension.excludePatterns.convention(emptyList())
        extension.allowlistFile.convention(project.layout.projectDirectory.file("version-literal-allowlist.txt"))
        extension.baseRef.convention("origin/main")
        extension.sharedVersion.convention(
            project.providers.gradleProperty("conventions.version").orElse(SharedCatalog.pluginVersion),
        )
        project.pluginManager.apply("base")
        val versionLiterals = project.tasks.register("versionLiterals", VersionLiteralsTask::class.java) {
            group = "verification"
            description = "Fails on dependency and plugin version literals in build scripts."
            includePatterns.set(extension.includePatterns)
            excludePatterns.set(extension.excludePatterns)
            allowlistFile.set(extension.allowlistFile)
            baseRef.set(extension.baseRef)
            catalogNames.addAll(extension.catalogNames)
            catalogNames.addAll(project.extensions.findByType(VersionCatalogsExtension::class.java)?.catalogNames.orEmpty())
            sharedVersions.add(extension.sharedVersion)
            sharedVersions.add(SharedCatalog.pluginVersion)
            projectDirectory.set(project.layout.projectDirectory)
        }
        project.tasks.named("check").configure { dependsOn(versionLiterals) }
    }
}
