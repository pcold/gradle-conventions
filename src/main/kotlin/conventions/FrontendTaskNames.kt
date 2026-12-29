package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import java.util.concurrent.ConcurrentHashMap

abstract class FrontendTaskNames : BuildService<BuildServiceParameters.None> {
    private val owners = ConcurrentHashMap<String, String>()

    private fun claim(prefix: String, projectPath: String) {
        val owner = owners.putIfAbsent(prefix, projectPath) ?: return
        throw GradleException(
            "Projects $owner and $projectPath register front-end tasks with the same names. " +
                "Set a different $PREFIX_PROPERTY in the gradle.properties of one of them.",
        )
    }

    companion object {
        private const val PREFIX_PROPERTY = "conventions.frontend.taskPrefix"

        fun claimPrefix(project: Project): String {
            val prefix = project.findProperty(PREFIX_PROPERTY)?.toString().orEmpty()
            project.gradle.sharedServices
                .registerIfAbsent("frontendTaskNames", FrontendTaskNames::class.java)
                .get()
                .claim(prefix, project.path)
            return prefix
        }
    }
}
