package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project

internal object FrontendTaskNames {
    private const val PREFIX_PROPERTY = "conventions.frontend.taskPrefix"

    fun claimPrefix(project: Project): String {
        val prefix = project.findProperty(PREFIX_PROPERTY)?.toString().orEmpty()
        val claims = project.gradle.extensions.extraProperties
        val claim = "$PREFIX_PROPERTY:$prefix"
        synchronized(claims) {
            if (claims.has(claim)) {
                throw GradleException(
                    "Projects ${claims.get(claim)} and ${project.path} register front-end tasks with the same names. " +
                        "Set a different $PREFIX_PROPERTY in the gradle.properties of one of them.",
                )
            }
            claims.set(claim, project.path)
        }
        return prefix
    }
}
