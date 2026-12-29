package conventions

import org.gradle.api.Action
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.kotlin.dsl.withGroovyBuilder

interface CoverageExtension {
    val minLineCoverage: Property<Int>
    val excludedPackages: SetProperty<String>
    val excludedClasses: SetProperty<String>
    val excludedAnnotations: SetProperty<String>
    val htmlReportEnabled: Property<Boolean>
}

class CoveragePlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        listOf("org.jetbrains.kotlin.jvm", "org.jetbrains.kotlinx.kover").forEach { applyRequired(project, it) }
        val settings = project.extensions.create("coverage", CoverageExtension::class.java)
        settings.minLineCoverage.convention(85)
        settings.htmlReportEnabled.convention(false)
        val reports = project.extensions.getByName("kover").property<Any>("reports")
        excludeClasses(reports, settings, GeneratedPackages.of(project))
        project.afterEvaluate { requireMinimum(this, reports.property<Any>("total").property("verify"), settings) }
        project.tasks.named("check") {
            dependsOn("koverXmlReport", "koverVerify")
            dependsOn(settings.htmlReportEnabled.map { if (it) listOf("koverHtmlReport") else emptyList() })
        }
    }

    private fun excludeClasses(reports: Any, settings: CoverageExtension, generatedPackages: SetProperty<String>) {
        val excludes = reports.property<Any>("filters").property<Any>("excludes")
        listOf(settings.excludedPackages, generatedPackages).forEach { packages ->
            excludes.withGroovyBuilder { "packages"(packages) }
        }
        excludes.property<SetProperty<String>>("classes").addAll(settings.excludedClasses)
        excludes.property<SetProperty<String>>("annotatedBy").addAll(settings.excludedAnnotations)
    }

    private fun requireMinimum(project: Project, verification: Any, settings: CoverageExtension) {
        settings.minLineCoverage.finalizeValue()
        val minimum = settings.minLineCoverage.get()
        if (minimum !in 0..100) {
            throw GradleException("minLineCoverage in ${project.displayName} must be between 0 and 100, but it is $minimum.")
        }
        verification.property<Property<Boolean>>("warningInsteadOfFailure").apply {
            set(false)
            disallowChanges()
        }
        verification.withGroovyBuilder {
            "rule"("Minimum line coverage", Action<Any> { withGroovyBuilder { "minBound"(minimum) } })
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> Any.property(name: String): T = withGroovyBuilder { getProperty(name) } as T
}
