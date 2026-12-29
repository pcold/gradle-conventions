package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.resolve.RepositoriesMode
import org.gradle.api.internal.GradleInternal

internal object NodeRepository {
    private const val NAME = "conventionsNode"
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
    }

    fun preferShared(project: Project) {
        val shared = (project.gradle as GradleInternal).settings.dependencyResolutionManagement
        if (shared.repositories.findByName(NAME) == null) return
        val location = toolProperty<String>(project, "node", "distBaseUrl")
        if (location.orNull != LOCATION) {
            throw GradleException("Declare the Node mirror as a repository in the settings file, not in node.distBaseUrl.")
        }
        location.set(
            project.provider {
                val ownRepositories = shared.repositoriesMode.get() == RepositoriesMode.PREFER_PROJECT && project.repositories.isNotEmpty()
                LOCATION.takeIf { ownRepositories }
            },
        )
        location.disallowChanges()
    }
}
