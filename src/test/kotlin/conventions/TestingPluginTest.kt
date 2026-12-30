package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.PinnedCheckout
import conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.io.DataInputStream
import java.util.jar.JarFile
import kotlin.io.path.appendText
import kotlin.io.path.deleteExisting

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

        write("src/test/kotlin/OtherConfig.kt", "package sample\nclass OtherConfig : io.kotest.core.config.AbstractProjectConfig()\n")
        assertFails("The shared Kotest configuration is enabled, so remove [sample.OtherConfig]", "test")
        writeModule("testConventions { sharedKotestConfigEnabled = false }")
        assertFalse(build("test").output.contains("KOTEST_ORDER_SEED"))

        writeModule("dependencies { testImplementation(project(\":support\")) }")
        projectDir.resolve("src/test/kotlin/OtherConfig.kt").deleteExisting()
        projectDir.resolve("settings.gradle.kts").appendText("include(\"support\")\n")
        val support = "plugins { id(\"conventions.kotlin-jvm\") }\nkotlinJvm { javaVersion = 21 }\n"
        write("support/build.gradle.kts", support + "dependencies { api(conventions.kotest.runner.junit5) }\n")
        val base = "abstract class BaseConfig : io.kotest.core.config.AbstractProjectConfig()"
        write("support/src/main/kotlin/SupportConfig.kt", "package support\n$base\nclass SupportConfig : BaseConfig()\n")
        assertFails("The shared Kotest configuration is enabled, so remove [support.SupportConfig]", "test")
        write("support/src/main/resources/kotest.properties", "kotest.framework.config.fqn=support.SupportConfig\n")
        assertFails("support.jar!/kotest.properties or set sharedKotestConfigEnabled to false.", "test")

        writeModule()
        write("src/test/resources/kotest.properties", "#kotest.framework.config.fqn=sample.OtherConfig\n")
        build("test")
        write("src/test/resources/kotest.properties", "kotest.framework.config.fqn=sample.OtherConfig\n")
        assertFails("Remove kotest.framework.config.fqn from ", "test")

        writeModule("testConventions {\n testcontainersEnabled = true\n testcontainersImagePrefix = \"registry.example\"\n}")
        assertFails("testcontainersImagePrefix must end with a slash, but it is 'registry.example'.", "test")
    }

    @Test
    fun sharedConfigRunsOnOldTestJvms() {
        JarFile(SharedCatalog.kotestConfig).use { jar ->
            val classes = jar.entries().toList().filter { it.name.endsWith(".class") }
            assertTrue(classes.isNotEmpty())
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
