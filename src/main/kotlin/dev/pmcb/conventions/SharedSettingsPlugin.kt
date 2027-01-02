package dev.pmcb.conventions

import org.gradle.api.Plugin
import org.gradle.api.initialization.Settings

class SharedSettingsPlugin : Plugin<Settings> {
    override fun apply(settings: Settings) {
        JdkFloor.requireAtLeast()
        val catalogName = settings.providers.gradleProperty("conventions.catalog").getOrElse("conventions")
        settings.dependencyResolutionManagement.versionCatalogs.create(catalogName) {
            from(settings.layout.rootDirectory.files(SharedCatalog.file))
        }
        settings.gradle.settingsEvaluated {
            NodeRepository.declare(this)
            LibraryRepository.declare(this)
        }
        settings.gradle.projectsLoaded { VersionPin.requireMatchingTag(rootProject) }
        settings.gradle.lifecycle.beforeProject { SecurityFloors.apply(this) }
        settings.gradle.lifecycle.afterProject { SharedCatalog.requireMatchingVersion(this) }
    }
}
