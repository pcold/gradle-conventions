package conventions

import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

class NoCommentsPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            enable(project)
        }
    }

    private fun enable(project: Project) {
        project.pluginManager.apply("dev.detekt")
        project.dependencies.add("detektPlugins", project.files(ruleArchive()))
        val extension = project.extensions.getByType(DetektExtension::class.java)
        extension.toolVersion.set(detektVersion)
        extension.disableDefaultRuleSets.set(true)
        extension.buildUponDefaultConfig.set(false)
        extension.config.setFrom(writeConfig(project))
        val baseline = project.layout.projectDirectory.file("detekt-baseline.xml")
        if (baseline.asFile.exists()) {
            extension.baseline.set(baseline)
        }
        project.tasks.named("check") { dependsOn("detekt") }
    }

    private fun ruleArchive(): Any {
        val location = NoCommentsPlugin::class.java.protectionDomain.codeSource?.location
        return location ?: error("NoComments rule archive is missing.")
    }

    private fun writeConfig(project: Project): java.io.File {
        val out = project.layout.buildDirectory.file("conventions/no-comments.yml").get().asFile
        out.parentFile.mkdirs()
        NoCommentsPlugin::class.java.classLoader
            .getResourceAsStream("conventions/no-comments.yml")!!
            .use { input -> out.outputStream().use { input.copyTo(it) } }
        return out
    }

    companion object {
        const val detektVersion = "2.0.0-alpha.7"
    }
}
