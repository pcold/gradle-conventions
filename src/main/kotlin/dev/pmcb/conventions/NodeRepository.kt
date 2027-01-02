package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.resolve.RepositoriesMode

internal object NodeRepository {
    private const val NAME = "conventionsNode"
    private const val MODE = "conventions.nodeRepositoryMode"
    private const val PREFERRED = "conventions.nodeRepositoryPreferred"
    private const val LOCATION = "https://nodejs.org/dist"

    fun declare(settings: Settings) {
        val shared = settings.dependencyResolutionManagement
        if (shared.repositories.isEmpty() && shared.repositoriesMode.get() == RepositoriesMode.PREFER_PROJECT) return
        shared.repositories.ivy {
            name = NAME
            setUrl("$LOCATION/")
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        settings.gradle.extensions.extraProperties.set(MODE, shared.repositoriesMode.get().name)
    }

    fun preferShared(project: Project) {
        val shared = project.gradle.extensions.extraProperties
        val applied = project.extensions.extraProperties
        if (!shared.has(MODE) || applied.has(PREFERRED)) return
        applied.set(PREFERRED, true)
        if (toolProperty(project, "node", "distBaseUrl") { "getOrNull"() } != LOCATION) {
            throw GradleException("Declare the Node mirror as a repository in the settings file, not in node.distBaseUrl.")
        }
        val projectRepositoriesWin = shared.get(MODE) == RepositoriesMode.PREFER_PROJECT.name
        val location = project.provider { LOCATION.takeIf { projectRepositoriesWin && project.repositories.isNotEmpty() } }
        toolProperty(project, "node", "distBaseUrl") {
            "set"(location)
            "disallowChanges"()
        }
    }
}
