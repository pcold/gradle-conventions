package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import java.io.File

object VersionPin {
    fun requireMatchingTag(project: Project) {
        if (project.gradle.includedBuilds.isEmpty()) {
            return
        }
        val tag = exactTag(pluginCheckout(project))
        val requested = requestedVersions(project)
        if (requested.isEmpty()) {
            throw GradleException(
                "Declare the gradle-conventions plugin version and check out that git tag.",
            )
        }
        requested.forEach { version ->
            if (version != tag) {
                throw GradleException(
                    "gradle-conventions checkout is at tag $tag but the build requests $version.",
                )
            }
        }
    }

    private fun pluginCheckout(project: Project): File {
        val checkout = project.gradle.includedBuilds
            .map { it.projectDir }
            .firstOrNull { dir ->
                File(dir, "settings.gradle.kts").isFile && File(dir, "src/main/kotlin/conventions").isDirectory
            }
        return checkout ?: throw GradleException("Cannot locate the gradle-conventions checkout.")
    }

    private fun exactTag(checkout: File): String {
        val process = ProcessBuilder(
            "git",
            "-C",
            checkout.absolutePath,
            "describe",
            "--exact-match",
            "--tags",
            "HEAD",
        )
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        if (process.waitFor() != 0 || output.isEmpty()) {
            throw GradleException(
                "Check out a gradle-conventions git tag that matches the plugin version.",
            )
        }
        return output
    }

    private fun requestedVersions(project: Project): List<String> {
        val buildFile = project.buildFile
        if (!buildFile.isFile) {
            return emptyList()
        }
        return Regex("""id\("conventions\.[^"]+"\)\s+version\s+"([^"]+)"""")
            .findAll(buildFile.readText())
            .map { it.groupValues[1] }
            .toList()
    }
}
