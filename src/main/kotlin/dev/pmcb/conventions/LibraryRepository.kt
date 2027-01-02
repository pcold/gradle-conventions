package dev.pmcb.conventions

import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.resolve.RepositoriesMode

internal object LibraryRepository {
    private const val NAME = "conventionsLibraries"

    fun declare(settings: Settings) {
        val shared = settings.dependencyResolutionManagement
        val projectsWin = shared.repositoriesMode.get() == RepositoriesMode.PREFER_PROJECT
        if (!projectsWin || shared.repositories.isNotEmpty()) addTo(shared.repositories)
        if (projectsWin) settings.gradle.lifecycle.beforeProject { addNextToOthers(repositories) }
    }

    private fun addNextToOthers(repositories: RepositoryHandler) = repositories.all {
        if (name != NAME && repositories.findByName(NAME) == null) addTo(repositories)
    }

    private fun addTo(repositories: RepositoryHandler) = repositories.exclusiveContent {
        forRepository {
            repositories.maven {
                name = NAME
                setUrl(SharedCatalog.jooqTransactorRepository)
            }
        }
        filter { includeModule("dev.pmcb", "jooq-transactor") }
    }
}
