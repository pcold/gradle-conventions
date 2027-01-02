package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import java.util.Properties

object SharedCatalog {
    private const val RELEASE_ALIAS = "gradle-conventions"

    private val release = Properties().apply {
        SharedCatalog::class.java.getResourceAsStream("/conventions/release.properties")!!.use(::load)
    }

    val file: String = release.getProperty("catalog")
    val kotestConfig: String = release.getProperty("kotestConfig")
    val jooqGenerator: String = release.getProperty("jooqGenerator")
    val jooqTransactorRepository: String = release.getProperty("jooqTransactorRepository")
    val result: String = release.getProperty("result")
    val ktor: String = release.getProperty("ktor")
    val pluginVersion: String = release.getProperty("version")

    fun requireMatchingVersion(project: Project) {
        releasedCatalogs(project).forEach { catalog ->
            val catalogVersion = version(catalog, RELEASE_ALIAS)
            if (catalogVersion != pluginVersion) {
                throw GradleException(
                    "Version catalog ${catalog.name} is from gradle-conventions $catalogVersion " +
                        "but the applied plugins are from $pluginVersion.",
                )
            }
        }
    }

    fun of(project: Project): VersionCatalog {
        requireMatchingVersion(project)
        return releasedCatalogs(project).firstOrNull()
            ?: throw GradleException("Apply the dev.pmcb.conventions.settings plugin in the settings file.")
    }

    fun version(catalog: VersionCatalog, alias: String): String =
        catalog.findVersion(alias).get().requiredVersion

    private fun releasedCatalogs(project: Project): List<VersionCatalog> =
        project.extensions.findByType(VersionCatalogsExtension::class.java)
            ?.filter { it.findVersion(RELEASE_ALIAS).isPresent }
            .orEmpty()
}
