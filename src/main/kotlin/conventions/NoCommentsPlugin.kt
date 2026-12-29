package conventions

import org.gradle.api.Project
import org.gradle.api.tasks.JavaExec
import java.io.File

class NoCommentsPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        project.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
            enable(project)
        }
    }

    private fun enable(project: Project) {
        val configFile = project.layout.buildDirectory.file("conventions/no-comments.yml")
        val generate = project.tasks.register("generateNoCommentsConfig") {
            outputs.file(configFile)
            doLast {
                val out = configFile.get().asFile
                out.parentFile.mkdirs()
                NoCommentsPlugin::class.java.classLoader
                    .getResourceAsStream("conventions/no-comments.yml")!!
                    .use { input -> out.outputStream().use { input.copyTo(it) } }
            }
        }
        val cli = project.configurations.register("noCommentsDetekt") {
            isCanBeConsumed = false
            isCanBeResolved = true
        }
        project.dependencies.add("noCommentsDetekt", "dev.detekt:detekt-cli:2.0.0-alpha.7")
        val baseline = project.layout.projectDirectory.file("no-comments-baseline.xml")
        val src = project.file("src")
        val archive = ruleArchive()
        val analysis = project.tasks.register("noComments", JavaExec::class.java) {
            configure(this, project, generate, cli, configFile, src, archive)
            argumentProviders.add {
                arguments(src, configFile.get().asFile, baseline.asFile, archive, createBaseline = false)
            }
            inputs.files(baseline)
            outputs.upToDateWhen { true }
            mustRunAfter("noCommentsBaseline")
        }
        project.tasks.register("noCommentsBaseline", JavaExec::class.java) {
            configure(this, project, generate, cli, configFile, src, archive)
            outputs.file(baseline)
            argumentProviders.add {
                arguments(src, configFile.get().asFile, baseline.asFile, archive, createBaseline = true)
            }
        }
        project.tasks.named("check") { dependsOn(analysis) }
    }

    private fun configure(
        task: JavaExec,
        project: Project,
        generate: org.gradle.api.tasks.TaskProvider<*>,
        cli: Any,
        configFile: org.gradle.api.provider.Provider<org.gradle.api.file.RegularFile>,
        src: File,
        archive: File,
    ) {
        task.dependsOn(generate)
        task.classpath(cli, archive)
        task.mainClass.set("dev.detekt.cli.Main")
        task.inputs.files(project.fileTree(src) { include("**/*.kt", "**/*.kts") }, configFile)
        task.onlyIf { src.exists() }
    }

    private fun arguments(
        src: File,
        config: File,
        baseline: File,
        archive: File,
        createBaseline: Boolean,
    ): List<String> {
        val args = mutableListOf(
            "--input", src.absolutePath,
            "--config", config.absolutePath,
            "--disable-default-rulesets",
            "--plugins", archive.absolutePath,
        )
        if (createBaseline || baseline.exists()) {
            args += listOf("--baseline", baseline.absolutePath)
        }
        if (createBaseline) args += "--create-baseline"
        return args
    }

    private fun ruleArchive(): File =
        File(NoCommentsPlugin::class.java.protectionDomain.codeSource.location.toURI())
}
