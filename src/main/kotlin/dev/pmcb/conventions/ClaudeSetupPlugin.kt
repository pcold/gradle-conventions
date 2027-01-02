package dev.pmcb.conventions

import org.gradle.api.Project

class ClaudeSetupPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("claudeSetup", ClaudeSetupExtension::class.java)
        extension.requiredPlugins.set(listOf("pstack@${CheckClaudeSetupTask.MARKETPLACE}"))
        project.pluginManager.apply("base")
        val checkClaudeSetup = project.tasks.register("checkClaudeSetup", CheckClaudeSetupTask::class.java) {
            group = "verification"
            requiredPlugins.set(extension.requiredPlugins)
            settingsFile.set(project.layout.settingsDirectory.file(".claude/settings.json"))
        }
        project.tasks.named("check").configure { dependsOn(checkClaudeSetup) }
    }
}
