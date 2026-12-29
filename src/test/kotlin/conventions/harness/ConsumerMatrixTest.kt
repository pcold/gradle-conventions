package conventions.harness

import conventions.ProducerCheckout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension

class ConsumerMatrixTest {
    @TempDir
    lateinit var tempDir: Path

    private val pluginCheckout by lazy { ProducerCheckout(tempDir).pinned(tempDir) }

    private val plugins = MatrixEntry.all()

    @Test
    fun everyRegisteredPluginIsInTheMatrix() {
        val registered = Files.list(Path.of("build/pluginDescriptors")).use { paths ->
            paths.map { it.nameWithoutExtension }.toList()
        }
        assertEquals(registered.toSet(), plugins.map { it.id }.toSet())
    }

    @Test
    fun optOutNeedsAReason() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginUnderTest("sample", optOuts = mapOf(Scenario.SINGLE_PROJECT to " "))
        }
        val plugin = PluginUnderTest("sample", optOuts = mapOf(Scenario.SINGLE_PROJECT to "reason"))
        assertEquals(Scenario.entries - Scenario.SINGLE_PROJECT, plugin.scenarios)
    }

    @TestFactory
    fun everyPluginWorksInEveryScenario(): List<DynamicTest> = plugins.flatMap { plugin ->
        plugin.scenarios.map { scenario ->
            DynamicTest.dynamicTest("${plugin.id} $scenario") { verify(plugin, scenario) }
        }
    }

    @Test
    fun configurationWritesAboveTheGradleRootAreRejected() {
        val placeholder = PluginUnderTest("conventions.placeholder")
        val scenario = Scenario.GRADLE_ROOT_BELOW_GIT_ROOT
        val consumer = Consumer(pluginCheckout, tempDir.resolve("writes-above-root"), placeholder, scenario)
        consumer.appendToBuildScript("rootDir.resolve(\"../../.git/config\").appendText(\"\\n\")")
        val error = assertThrows(AssertionError::class.java) { consumer.build.succeeds("check") }
        assertTrue(error.message!!.contains("Configuration changed files: [.git/config]"), error.message)
    }

    @Test
    fun diffSizeEntryFailsWhenCheckNoLongerInstallsHooks() {
        val diffSize = plugins.single { it.id == "conventions.diff-size" }
        val unwired = diffSize.copy(configuration = "tasks.check { setDependsOn(listOf(\"diffSize\")) }")
        val error = assertThrows(AssertionError::class.java) { verify(unwired, Scenario.SINGLE_PROJECT) }
        assertTrue(error.message!!.contains("Tasks declared as always running were not in the build: [installGitHooks]"), error.message)
    }

    private fun verify(plugin: PluginUnderTest, scenario: Scenario) {
        val consumer = Consumer(pluginCheckout, tempDir.resolve("${plugin.id}-$scenario"), plugin, scenario)
        val before = consumer.trackedFiles()
        consumer.build.succeeds(*plugin.tasks.toTypedArray())
        val changed = ConsumerBuild.changedFiles(before, consumer.trackedFiles())
        assertEquals(emptySet<String>(), changed - allowedWrites(plugin, scenario, before))
        plugin.violation?.let {
            consumer.append(it.line, it.file)
            consumer.build.fails(it.message, *plugin.tasks.toTypedArray(), "--continue")
        }
    }

    private fun allowedWrites(plugin: PluginUnderTest, scenario: Scenario, before: Set<String>): Set<String> =
        if (scenario.hooksDir == null) plugin.writes else plugin.writes - ConsumerBuild.fileNames(before)
}
