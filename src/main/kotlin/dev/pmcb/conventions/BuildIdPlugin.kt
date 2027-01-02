package dev.pmcb.conventions

import org.gradle.api.Project
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.tasks.Jar
import org.gradle.language.jvm.tasks.ProcessResources

class BuildIdPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("buildId", BuildIdExtension::class.java)
        extension.resourcePath.convention("build-id.txt")
        extension.idLength.convention(16)
        project.pluginManager.withPlugin("java") {
            configure(project, extension)
        }
    }

    private fun configure(project: Project, extension: BuildIdExtension) {
        val generated = project.layout.buildDirectory.dir("generated/build-id")
        val main = project.extensions.getByType(SourceSetContainer::class.java).named("main")
        val processResources = project.tasks.named("processResources", ProcessResources::class.java)
        val generateBuildId = project.tasks.register("generateBuildId", GenerateBuildId::class.java)
        generateBuildId.configure {
            group = "build"
            classes.from(main.map { sourceSet -> sourceSet.output.classesDirs })
            resources.from(processResources)
            resources.from(
                main.map { sourceSet ->
                    sourceSet.output.minus(sourceSet.output.classesDirs)
                        .minus(project.files(processResources.map { task -> task.destinationDir }))
                },
            )
            runtimeDependencies.from(externalRuntimeDependencies(project))
            additionalInputs.from(extension.additionalInputs)
            idLength.set(extension.idLength)
            resourcePath.set(extension.resourcePath)
            outputDirectory.set(generated)
        }
        project.tasks.named("jar", Jar::class.java).configure {
            from(generateBuildId.flatMap { task -> task.outputDirectory })
        }
    }

    private fun externalRuntimeDependencies(project: Project): FileCollection {
        val self = project.buildTreePath
        return project.files(
            project.provider {
                project.configurations.getByName("runtimeClasspath").incoming.artifactView {
                    componentFilter { identifier ->
                        identifier !is ProjectComponentIdentifier || identifier.buildTreePath != self
                    }
                }.files
            },
        )
    }
}
