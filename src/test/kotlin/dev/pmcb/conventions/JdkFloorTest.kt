package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

class JdkFloorTest {
    @Test
    fun rejectsJdkBelowFloor() {
        val error = assertThrows(GradleException::class.java) {
            JdkFloor.requireAtLeast(20)
        }
        assertEquals("Gradle must run on JDK 21 or later (found JDK 20).", error.message)
    }

    @Test
    fun acceptsJdkAtFloor() {
        JdkFloor.requireAtLeast(21)
    }

    @Test
    fun acceptsJdkAboveFloor() {
        JdkFloor.requireAtLeast(22)
    }

    @Test
    fun everyRegisteredPluginUsesTheSharedApplyCheck() {
        val descriptors = Path.of("build/pluginDescriptors")
        assertTrue(Files.isDirectory(descriptors))
        val implementationClasses = Files.list(descriptors).use { paths ->
            paths.filter { it.fileName.toString().endsWith(".properties") }
                .map { path ->
                    val properties = Properties()
                    Files.newInputStream(path).use { properties.load(it) }
                    properties.getProperty("implementation-class")
                }
                .toList()
        }
        assertTrue(implementationClasses.isNotEmpty())
        implementationClasses.forEach { className ->
            val type = Class.forName(className)
            assertTrue(Plugin::class.java.isAssignableFrom(type))
            assertTrue(type == SharedSettingsPlugin::class.java || ConventionPlugin::class.java.isAssignableFrom(type))
        }
    }
}
