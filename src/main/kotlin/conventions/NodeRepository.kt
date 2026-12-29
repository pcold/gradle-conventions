package conventions

import org.gradle.api.Project
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.resolve.RepositoriesMode
import org.gradle.api.internal.GradleInternal

internal object NodeRepository {
    private const val NAME = "conventionsNode"

    fun declare(settings: Settings) {
        val shared = settings.dependencyResolutionManagement
        if (shared.repositories.isEmpty() && shared.repositoriesMode.get() == RepositoriesMode.PREFER_PROJECT) return
        shared.repositories.ivy {
            name = NAME
            setUrl("https://nodejs.org/dist/")
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
    }

    fun preferShared(project: Project) {
        val shared = (project.gradle as GradleInternal).settings.dependencyResolutionManagement
        if (shared.repositories.findByName(NAME) != null) {
            toolProperty<String>(project, "node", "distBaseUrl").set(null as String?)
        }
    }
}
