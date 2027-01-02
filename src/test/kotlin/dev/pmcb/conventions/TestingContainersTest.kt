package dev.pmcb.conventions

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TestingContainersTest : TestingContainersFixture() {
    @Test
    fun appliesMirrorToTestsAndJavaExec() {
        writeContainerModule("testcontainersPostgresEnabled = true")
        val actions = mapOf("GITHUB_ACTIONS" to "true")
        val blank = actions + ("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX" to "")
        assertContainerSettings("mirror.gcr.io/", build("test", "--rerun", "launch", "-PtestForks=1", environment = blank))
        assertContainerSettings("mirror.gcr.io/", launchOnce(environment = actions))
        assertContainerSettings("", launchOnce())
        val inherited = actions + ("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX" to "inherited.example/")
        assertContainerSettings("inherited.example/", launchOnce(environment = inherited))
    }

    @Test
    fun appliesImagePrefixAndMirrorMode() {
        val prefix = "testcontainersImagePrefix = \"registry.example/hub/\""
        writeContainerModule("testcontainersPostgresEnabled = true\n$prefix\ntestcontainersMirrorMode = TestcontainersMirrorMode.ALWAYS")
        assertContainerSettings("registry.example/hub/", launchOnce())
        writeContainerModule("testcontainersPostgresEnabled = true\ntestcontainersMirrorMode = TestcontainersMirrorMode.NEVER")
        assertContainerSettings("", launchOnce(environment = mapOf("GITHUB_ACTIONS" to "true")))
    }

    @Test
    fun addsContainerDependenciesOnlyOnRequest() {
        writeModule()
        val plain = build("modules", environment = mapOf("GITHUB_ACTIONS" to "true")).output
        assertTrue(plain.contains("module io.kotest:kotest-runner-junit5-jvm:"), plain)
        assertFalse(plain.contains("testcontainers") || plain.contains("com.github.docker-java"), plain)

        writeModule("testConventions { testcontainersEnabled = true }")
        val containers = build("modules").output
        assertTrue(containers.contains("module io.kotest.extensions:kotest-extensions-testcontainers:"), containers)
        assertFalse(containers.contains("kafka") || containers.contains("testcontainers-postgresql"), containers)
        assertFalse(Regex("module org\\.testcontainers:\\S+:1\\.").containsMatchIn(containers), containers)

        writeModule("testConventions { testcontainersPostgresEnabled = true }")
        val postgres = build("modules").output
        assertTrue(postgres.contains("module org.testcontainers:testcontainers-postgresql:2."), postgres)
        assertFalse(Regex("module org\\.testcontainers:\\S+:1\\.").containsMatchIn(postgres), postgres)
    }
}
