package dev.pmcb.conventions

import org.gradle.api.Project

class DiffSizePlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("diffSize", DiffSizeExtension::class.java)
        extension.baseRef.convention("origin/main")
        extension.cap.convention(400)
        extension.planSize.convention(250)
        extension.testGlobs.convention(listOf("**/src/test/**", "**/src/*Test/**", "**/src/testFixtures/**"))
        extension.hooksDirectory.convention(".githooks")
        project.pluginManager.apply("base")
        val diffSize = project.tasks.register("diffSize", DiffSizeTask::class.java) {
            baseRef.set(extension.baseRef)
            cap.set(extension.cap)
            planSize.set(extension.planSize)
            testGlobs.set(extension.testGlobs)
            hooksDirectory.set(extension.hooksDirectory)
            projectDirectory.set(project.layout.projectDirectory)
            exceptionFile.set(extension.exceptionFile)
            exceptionEnvironment.set(extension.exceptionEnvironment.orElse(""))
            exceptionEnvironmentValue.set(
                extension.exceptionEnvironment.flatMap { name ->
                    if (name.isBlank()) project.providers.provider { "" } else project.providers.environmentVariable(name)
                }.orElse(""),
            )
        }
        val installGitHooks = project.tasks.register("installGitHooks", InstallGitHooksTask::class.java) {
            rootDirectory.set(project.rootProject.layout.projectDirectory)
            projectPath.set(project.path.removePrefix(":").replace(':', '/'))
            hooksDirectory.set(extension.hooksDirectory)
        }
        project.tasks.named("check").configure { dependsOn(diffSize, installGitHooks) }
    }
}
