package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import java.io.File

object VersionPin {
    fun requireMatchingTag(project: Project) {
        val checkout = pluginCheckout(project) ?: return
        requireClean(project, checkout)
        val tags = tagsAtHead(project, checkout)
        val requested = requestedVersion(project)
        if (requested !in tags) {
            val found = tags.ifEmpty { setOf("no tag") }.joinToString()
            throw GradleException(
                "gradle-conventions checkout is at tag $found but the build requests $requested.",
            )
        }
    }

    private fun pluginCheckout(project: Project): File? {
        if (project.gradle.includedBuilds.isEmpty()) {
            return null
        }
        return project.gradle.includedBuilds
            .firstOrNull { it.name == "gradle-conventions" }
            ?.projectDir
            ?: throw GradleException("Cannot locate the gradle-conventions checkout.")
    }

    private fun requestedVersion(project: Project): String {
        val requested = project.providers.gradleProperty("conventions.version").getOrNull()
        if (requested.isNullOrBlank()) {
            throw GradleException(
                "Declare the gradle-conventions plugin version and check out that git tag.",
            )
        }
        return requested
    }

    private fun requireClean(project: Project, checkout: File) {
        val status = git(project, checkout, "status", "--porcelain")
        if (status.isNotEmpty()) {
            throw GradleException(
                "gradle-conventions checkout has uncommitted changes.",
            )
        }
    }

    private fun tagsAtHead(project: Project, checkout: File): Set<String> {
        return git(project, checkout, "tag", "--points-at", "HEAD")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun git(project: Project, checkout: File, vararg args: String): String {
        val exec = project.providers.exec {
            commandLine(listOf("git", "-C", checkout.absolutePath) + args)
            isIgnoreExitValue = true
        }
        val output = exec.standardOutput.asText.get().trim()
        val error = exec.standardError.asText.get().trim()
        val combined = listOf(output, error).filter { it.isNotEmpty() }.joinToString("\n")
        if (exec.result.get().exitValue != 0) {
            throw GradleException(
                "Check out a gradle-conventions git tag that matches the plugin version. $combined".trim(),
            )
        }
        return output
    }
}
