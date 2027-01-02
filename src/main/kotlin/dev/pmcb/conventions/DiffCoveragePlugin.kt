package dev.pmcb.conventions

import org.gradle.api.Project
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider

class DiffCoveragePlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val extension = project.extensions.create("diffCoverage", DiffCoverageExtension::class.java)
        extension.baseRef.convention("origin/main")
        extension.minDiffCoverage.convention(80)
        extension.checkEnabled.convention(false)
        extension.kotlinReports.convention(koverReports(project))
        val modules = project.rootProject.allprojects.associate { it.path to it.layout.projectDirectory }
        val nested = project.allprojects.map { it.path }
        val kotlinDirectories = project.provider {
            (nested + extension.kotlinReports.keySet().get()).distinct().mapNotNull(modules::get)
                .flatMap { listOf(it.dir("src/main/kotlin"), it.dir("src/main/java")) }
        }
        val frontendDirectories = project.provider {
            extension.lcovReports.keySet().get().map { project.layout.projectDirectory.dir(it).dir("src") }
        }
        extension.kotlinSources.srcDir(kotlinDirectories).include("**/*.kt")
        extension.frontendSources.srcDir(frontendDirectories)
            .include("**/*.ts", "**/*.tsx", "**/*.js", "**/*.jsx")
            .exclude("**/*.test.*", "**/*.spec.*")
        project.pluginManager.apply("base")
        val diffCoverage = project.tasks.register("diffCoverage", DiffCoverageTask::class.java) {
            group = "verification"
            description = "Checks the test coverage of the lines changed since the base ref."
            baseRef.set(extension.baseRef)
            floor.set(
                project.providers.environmentVariable("DIFF_COVERAGE_FLOOR").filter { it.isNotBlank() }
                    .orElse(extension.minDiffCoverage.map { it.toString() }),
            )
            kotlinReports.set(extension.kotlinReports)
            lcovReports.set(extension.lcovReports)
            reportFiles.from(extension.kotlinReports.map { it.values }, extension.lcovReports.map { it.values })
            moduleDirectories.set(modules)
            kotlinSources.from(extension.kotlinSources)
            frontendSources.from(extension.frontendSources)
            projectDirectory.set(project.layout.projectDirectory)
        }
        project.tasks.named("check").configure {
            dependsOn(extension.checkEnabled.map { if (it) listOf(diffCoverage) else emptyList() })
        }
    }

    private fun koverReports(project: Project): Provider<Map<String, RegularFile>> {
        val reports = project.objects.mapProperty(String::class.java, RegularFile::class.java)
        project.allprojects {
            val module = this
            pluginManager.withPlugin("org.jetbrains.kotlinx.kover") {
                val report = module.provider { module.tasks.named("koverXmlReport") }
                    .flatMap { task -> task.map { it.outputs.files.singleFile } }
                reports.put(module.path, module.layout.file(report))
            }
        }
        return reports
    }
}
