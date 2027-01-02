package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty

internal object NpmDirectories {
    private const val FRONT_END = "the front end"

    fun claim(project: Project, frontend: FrontendExtension) = claim(project, frontend.directory, FRONT_END)

    fun claim(project: Project, npmProject: NpmProject) =
        claim(project, npmProject.directory, "npmChecks project ${npmProject.name} of ${project.displayName}")

    private fun claim(project: Project, property: DirectoryProperty, owner: String) {
        val directory = property.get().asFile.canonicalFile
        val claims = project.gradle.extensions.extraProperties
        val claim = "conventions.npmDirectory:$directory"
        synchronized(claims) {
            val other = if (claims.has(claim)) claims.get(claim) else owner
            if (other != owner) {
                throw GradleException(
                    "Both $other and $owner install the dependencies in $directory. Keep one of them and run all scripts from it.",
                )
            }
            claims.set(claim, owner)
        }
    }
}
