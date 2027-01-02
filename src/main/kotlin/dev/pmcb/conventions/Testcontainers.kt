package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.process.JavaForkOptions
import java.io.File

enum class TestcontainersMirrorMode { GITHUB_ACTIONS, ALWAYS, NEVER }

interface TestcontainersSettings {
    val testcontainersEnabled: Property<Boolean>
    val testcontainersImagePrefix: Property<String>
    val testcontainersMirrorMode: Property<TestcontainersMirrorMode>
}

object Testcontainers {
    private const val PREFIX_VARIABLE = "TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX"
    private const val RAW_SOCKET = "Library/Containers/com.docker.docker/Data/docker.raw.sock"
    private const val DOCKER_API_VERSION = "1.44"

    fun setDefaults(settings: TestcontainersSettings) {
        settings.testcontainersEnabled.convention(false).finalizeValueOnRead()
        settings.testcontainersImagePrefix.convention("mirror.gcr.io/").finalizeValueOnRead()
        settings.testcontainersMirrorMode.convention(TestcontainersMirrorMode.GITHUB_ACTIONS).finalizeValueOnRead()
    }

    fun configure(project: Project, options: JavaForkOptions, settings: TestcontainersSettings) {
        if (!settings.testcontainersEnabled.get()) return
        configureMirror(project, options, settings)
        val socket = File(project.providers.systemProperty("user.home").get(), RAW_SOCKET)
        if (socket.exists() && isUnset(project, "DOCKER_HOST")) {
            options.environment("DOCKER_HOST", "unix://$socket")
            options.environment("DOCKER_API_VERSION", DOCKER_API_VERSION)
            options.environment("TESTCONTAINERS_RYUK_DISABLED", "true")
            options.systemProperty("api.version", DOCKER_API_VERSION)
        }
    }

    private fun configureMirror(project: Project, options: JavaForkOptions, settings: TestcontainersSettings) {
        val prefix = settings.testcontainersImagePrefix.get()
        if (!prefix.endsWith("/")) {
            throw GradleException("testcontainersImagePrefix must end with a slash, but it is '$prefix'.")
        }
        val active = when (settings.testcontainersMirrorMode.get()) {
            TestcontainersMirrorMode.ALWAYS -> true
            TestcontainersMirrorMode.NEVER -> false
            TestcontainersMirrorMode.GITHUB_ACTIONS ->
                project.providers.environmentVariable("GITHUB_ACTIONS").orNull == "true"
        }
        if (active && isUnset(project, PREFIX_VARIABLE)) {
            options.environment(PREFIX_VARIABLE, prefix)
        }
    }

    private fun isUnset(project: Project, variable: String): Boolean =
        project.providers.environmentVariable(variable).orNull.isNullOrEmpty()
}
