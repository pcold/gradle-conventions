package dev.pmcb.conventions

import org.junit.jupiter.api.Test
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class TestingDockerTest : TestingContainersFixture() {
    @Test
    fun appliesDockerSettingsToTestsAndJavaExec() {
        writeContainerModule("testcontainersPostgresEnabled = true")
        val socket = home.resolve("Library/Containers/com.docker.docker/Data/docker.raw.sock")
        socket.parent.createDirectories()
        socket.writeText("")
        assertContainerSettings("", launchOnce(), "unix://$socket 1.44 true 1.44")

        val remote = mapOf("DOCKER_HOST" to "tcp://docker.example:2375")
        assertContainerSettings("", launchOnce(environment = remote), "tcp://docker.example:2375 null null null")
    }
}
