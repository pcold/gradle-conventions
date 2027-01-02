package dev.pmcb.conventions

import org.gradle.api.Project

class UiNoCommentsPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("uiNoComments", UiNoCommentsExtension::class.java)
        extension.directory.convention(project.layout.projectDirectory.dir("ui"))
        extension.nodeExecutable.convention("node")
        extension.generated.set(listOf("**/generated/**", "dist/**", "coverage/**"))
        project.pluginManager.apply("base")
        project.tasks.withType(UiNoCommentsTask::class.java).configureEach {
            directory.set(extension.directory)
            nodeExecutable.set(extension.nodeExecutable)
            generated.set(extension.generated)
            baseline.set(project.layout.projectDirectory.file("ui-no-comments-baseline.json"))
        }
        val baseline = project.tasks.register("uiNoCommentsBaseline", UiNoCommentsTask::class.java) {
            description = "Records the comments that exist in the front end."
            updateBaseline.set(true)
        }
        val analysis = project.tasks.register("uiNoComments", UiNoCommentsTask::class.java) {
            group = "verification"
            description = "Fails on front-end comments that are neither allowed nor in the baseline."
            updateBaseline.set(false)
            mustRunAfter(baseline)
        }
        project.tasks.named("check") { dependsOn(analysis) }
    }
}
