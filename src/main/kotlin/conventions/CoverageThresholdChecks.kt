package conventions

import org.gradle.api.Named
import org.gradle.api.Project
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Provider

interface CoverageConfig : Named {
    val configFile: RegularFileProperty
    val previousConfigFile: RegularFileProperty
}

internal class CoverageThresholdChecks(private val project: Project, private val frontend: FrontendExtension) {
    private val defaultFile = frontend.directory.file("vite.config.ts")

    fun register() {
        frontend.coverageConfigFile.convention(defaultFile)
        frontend.coverageBaseRef.convention("origin/main")
        project.pluginManager.apply("base")
        check("checkCoverageThresholds", frontend.coverageConfigFile, frontend.previousCoverageConfigFile)
        frontend.coverageConfigs.all {
            check("check${name.replaceFirstChar(Char::uppercase)}CoverageThresholds", configFile, previousConfigFile)
        }
    }

    private fun check(name: String, file: Provider<RegularFile>, previous: Provider<RegularFile>) {
        val frontends = project.provider {
            project.rootProject.allprojects.mapNotNull { it.extensions.findByName("frontend") as? FrontendExtension }
        }
        val task = project.tasks.register(name, CheckCoverageThresholdsTask::class.java) {
            group = "verification"
            description = "Fails when a front-end coverage threshold is lowered or removed."
            configFile.set(file)
            previousConfigFile.set(previous)
            defaultConfigFile.set(defaultFile)
            configuredFiles.from(frontends.map { all -> all.flatMap { it.coverageConfigs.map { config -> config.configFile } + it.coverageConfigFile } })
            previousFiles.from(
                frontends.map { all ->
                    all.flatMap { it.coverageConfigs.map { config -> config.previousConfigFile } + it.previousCoverageConfigFile }
                        .mapNotNull { it.orNull }
                },
            )
            removedFiles.from(frontends.map { all -> all.map { it.removedCoverageConfigFiles } })
            moduleDirectories.from(project.projectDir, frontend.directory)
            nestedModules.from(project.provider { project.subprojects.map { it.projectDir } })
            baseRef.set(frontend.coverageBaseRef)
        }
        project.tasks.named("check").configure { dependsOn(task) }
    }
}
