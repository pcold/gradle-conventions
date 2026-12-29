package conventions

import org.gradle.api.Project

class DiffCoveragePlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("diffCoverage", DiffCoverageExtension::class.java)
        extension.baseRef.convention("origin/main")
        extension.minDiffCoverage.convention(80)
        extension.checkEnabled.convention(false)
        extension.frontendDirectory.convention(project.layout.projectDirectory.dir("ui"))
        extension.kotlinSources.srcDirs("src/main/kotlin", "src/main/java").include("**/*.kt")
        extension.frontendSources.srcDir(extension.frontendDirectory.dir("src"))
            .include("**/*.ts", "**/*.tsx", "**/*.js", "**/*.jsx")
            .exclude("**/*.test.*", "**/*.spec.*")
        project.pluginManager.withPlugin("org.jetbrains.kotlinx.kover") {
            val report = project.provider { project.tasks.named("koverXmlReport") }
                .flatMap { task -> task.map { it.outputs.files.singleFile } }
            extension.kotlinReport.convention(project.layout.file(report))
        }
        project.pluginManager.apply("base")
        val diffCoverage = project.tasks.register("diffCoverage", DiffCoverageTask::class.java) {
            group = "verification"
            description = "Checks the test coverage of the lines changed since the base ref."
            baseRef.set(extension.baseRef)
            floor.set(
                project.providers.environmentVariable("DIFF_COVERAGE_FLOOR").filter { it.isNotBlank() }
                    .orElse(extension.minDiffCoverage.map { it.toString() }),
            )
            kotlinReport.set(extension.kotlinReport)
            lcovReport.set(extension.lcovReport)
            kotlinSources.from(extension.kotlinSources)
            frontendSources.from(extension.frontendSources)
            frontendDirectory.set(extension.frontendDirectory)
            projectDirectory.set(project.layout.projectDirectory)
        }
        project.tasks.named("check").configure {
            dependsOn(extension.checkEnabled.map { if (it) listOf(diffCoverage) else emptyList() })
        }
    }
}
