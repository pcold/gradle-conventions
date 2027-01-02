package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.io.DataInputStream
import java.util.jar.JarFile

@ExtendWith(WarmTestKit::class)
class TestingPluginTest : TestingFixture() {
    @Test
    fun runsSpecsFromPinnedCheckout() {
        writeModule(pluginSource = "includeBuild(\"${PinnedCheckout.path}\")")
        val result = ConsumerBuild(projectDir).succeeds("test")
        assertEquals(specs.size * TESTS, order(result).size, result.output)
        assertEquals(1, seeds(result).size, result.output)
    }

    @Test
    fun tracksInputsAndForwardsSettings() {
        writeModule(
            """
            testConventions {
                defaultTestForks = 4
                testMaxHeapSize = "384m"
                testInputs.from("contract.txt")
                forwardedSystemProperties.add("sample.property")
                forwardedEnvironmentVariables.add("SAMPLE_VARIABLE")
                kotestExtensions.add("sample.AfterEverything")
            }
            """,
        )
        write("contract.txt", "one\n")
        write("src/test/kotlin/AfterEverything.kt", afterEverything)
        val sample = mapOf("SAMPLE_VARIABLE" to "first")
        val first = build("test", "describe", "-Dsample.property=forwarded", environment = sample)
        assertTrue(first.output.contains("settings 4 384m FULL"), first.output)
        assertTrue(first.output.contains("finished forwarded first"), first.output)

        val cached = build("test", "-Dsample.property=forwarded", environment = sample)
        assertEquals(TaskOutcome.UP_TO_DATE, cached.task(":test")!!.outcome)
        write("contract.txt", "two\n")
        val changed = build("test", "-Dsample.property=forwarded", environment = sample)
        assertEquals(TaskOutcome.SUCCESS, changed.task(":test")!!.outcome)
        val variable = build("test", "-Dsample.property=forwarded", environment = mapOf("SAMPLE_VARIABLE" to "second"))
        assertTrue(variable.output.contains("finished forwarded second"), variable.output)
        assertTrue(build("describe", "-PtestForks=3").output.contains("settings 3 384m FULL"))
    }

    @Test
    fun rejectsInvalidSettings() {
        writeModule()
        assertFails("testForks must be a positive whole number, but it is 'many'.", "test", "-PtestForks=many")
        val seed = mapOf("KOTEST_ORDER_SEED" to "tomorrow")
        assertFails("KOTEST_ORDER_SEED must be a whole number, but it is 'tomorrow'.", "test", environment = seed)

        writeModule("testConventions {\n testcontainersEnabled = true\n testcontainersImagePrefix = \"registry.example\"\n}")
        assertFails("testcontainersImagePrefix must end with a slash, but it is 'registry.example'.", "test")
    }

    @Test
    fun shippedLibrariesRunOnOldJvms() {
        listOf(SharedCatalog.kotestConfig, SharedCatalog.result, SharedCatalog.ktor).forEach { library ->
            JarFile(library).use { jar ->
                val classes = jar.entries().toList().filter { it.name.endsWith(".class") }
                assertTrue(classes.isNotEmpty(), library)
                classes.forEach { entry ->
                    val version = DataInputStream(jar.getInputStream(entry)).use {
                        it.readInt()
                        it.readUnsignedShort()
                        it.readUnsignedShort()
                    }
                    assertEquals(JAVA_8_CLASS_FILE, version, entry.name)
                }
            }
        }
    }
}
