package conventions

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.language.jvm.tasks.ProcessResources

class BuildIdPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("buildId", BuildIdExtension::class.java)
        extension.resourcePath.convention("build-id.txt")
        extension.idLength.convention(16)
        project.pluginManager.withPlugin("java") {
            configure(project, extension)
        }
    }

    private fun configure(project: Project, extension: BuildIdExtension) {
        val generated = project.layout.buildDirectory.dir("generated/build-id")
        val generateBuildId = project.tasks.register("generateBuildId", GenerateBuildId::class.java)
        generateBuildId.configure {
            group = "build"
            classes.from(
                project.extensions.getByType(SourceSetContainer::class.java)
                    .named("main")
                    .map { sourceSet -> sourceSet.output.classesDirs },
            )
            runtimeDependencies.from(externalRuntimeDependencies(project))
            additionalInputs.from(extension.additionalInputs)
            idLength.set(extension.idLength)
            outputFile.set(
                extension.resourcePath.flatMap { path ->
                    generated.map { directory -> directory.file(path) }
                },
            )
        }
        project.tasks.named("processResources", ProcessResources::class.java).configure {
            dependsOn(generateBuildId)
            from(generated)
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
