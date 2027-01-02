package dev.pmcb.conventions

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

class ApplicationPluginTest : ApplicationFixture() {
    @Test
    fun checkBuildsRunnableJarWithMergedServices() {
        writeProject(settings = "archiveFileName = \"deployed.jar\"")
        val result = build("check")
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:shadowJar")!!.outcome)
        assertEquals(services, serviceLines(libs.resolve("deployed.jar")))
        assertEquals("main services=[Alpha, Beta, Main]", runJar(libs.resolve("deployed.jar")).lines().first())
        buildFromCache("check")
    }

    @Test
    fun appliesArchiveSettingsToEveryShadowJar() {
        writeProject(settings = "archiveBaseName = \"service\"", extra = "version = \"1.2\"\n$workerJar")
        val result = build("shadowJar", "workerJar", "describe")
        assertEquals(services, serviceLines(libs.resolve("service-1.2-all.jar")))
        assertEquals(services, serviceLines(libs.resolve("worker.jar")))
        assertTrue(result.output.contains("zip64 {shadowJar=true, workerJar=true}"), result.output)

        writeProject(settings = "zip64 = false\nmergeServiceFiles = false\ncheckFatJarEnabled = false", extra = "version = \"\"\n$workerJar")
        assertNull(build("check").task(":app:shadowJar"))
        assertTrue(build("describe").output.contains("zip64 {shadowJar=false, workerJar=false}"))
        build("shadowJar")
        assertEquals(1, serviceLines(libs.resolve("app-all.jar")).size)
    }

    @Test
    fun acceptsSettingsAfterTasksAreRealized() {
        writeProject(before = eagerAccess, settings = "zip64 = false")
        assertTrue(build("check", "describe").output.contains("zip64 {shadowJar=false}"))
        assertEquals(services, serviceLines(libs.resolve("app-all.jar")))
        writeProject(before = eagerAccess, settings = "mergeServiceFiles = false")
        build("check")
        assertEquals(1, serviceLines(libs.resolve("app-all.jar")).size)
    }

    @Test
    fun sharesOneArchiveWithKtorPlugin() {
        val ktor = "alias(conventions.plugins.kotlin.jvm)\nalias(conventions.plugins.ktor)"
        val convention = "id(\"dev.pmcb.conventions.application\")"
        listOf("$ktor\n$convention", "$convention\n$ktor").forEach { plugins ->
            libs.toFile().deleteRecursively()
            writeProject(plugins, "archiveFileName = \"deployed.jar\"\nfatJarTask = \"buildFatJar\"\nzip64 = true", before = eagerAccess)
            val result = build("check", "describe")
            assertEquals(TaskOutcome.SUCCESS, result.task(":app:buildFatJar")!!.outcome)
            assertTrue(result.output.contains("zip64 {shadowJar=true}"), result.output)
            assertEquals(setOf("app.jar", "deployed.jar"), libs.listDirectoryEntries().map { it.name }.toSet())
            assertEquals(services, serviceLines(libs.resolve("deployed.jar")))

            writeProject(plugins, extra = "ktor { fatJar { archiveFileName = \"other.jar\" } }")
            assertFails("property 'archiveFileName' cannot be changed any further.", "check")
            writeProject(plugins, "mergeServiceFiles = false")
            assertFails("plugin always merges service files, so mergeServiceFiles must stay enabled.", "check")
        }
    }

    @Test
    fun rejectsInvalidSettings() {
        writeProject(settings = "archiveFileName = \"deployed.jar\"\narchiveBaseName = \"service\"")
        assertFails("Set archiveFileName or archiveBaseName in applicationConventions, not both.", "check")
        writeProject(settings = "fatJarTask = \"jar\"")
        assertFails("fatJarTask must be shadowJar or buildFatJar, but it is 'jar'.", "check")
        writeProject(mainClass = "")
        assertFails("Set mainClass in applicationConventions of project ':app'.", "check")
        writeProject(extra = "application { mainClass = \"sample.Other\" }")
        assertFails("property 'mainClass' cannot be changed any further.", "check")
        writeProject(plugins = "id(\"dev.pmcb.conventions.application\")")
        assertFails("Add the com.gradleup.shadow plugin with a version to the plugins block of project ':app'.", "check")
    }
}
