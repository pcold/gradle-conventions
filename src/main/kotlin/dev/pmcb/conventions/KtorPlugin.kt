package dev.pmcb.conventions

import org.gradle.api.Project

class KtorPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        applyRequired(project, "org.jetbrains.kotlin.jvm")
        val server = SharedCatalog.of(project).findLibrary("ktor-server-core").get()
        listOf(server, project.files(SharedCatalog.result, SharedCatalog.ktor)).forEach { project.dependencies.add("api", it) }
    }
}
