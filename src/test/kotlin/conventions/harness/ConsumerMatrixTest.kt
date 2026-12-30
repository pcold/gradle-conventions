package conventions.harness

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension

@ExtendWith(WarmTestKit::class)
class ConsumerMatrixTest {
    @TempDir
    lateinit var tempDir: Path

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

    @Test
    fun everyScenarioHasATestClass() {
        val tested = ScenarioTest::class.java.permittedSubclasses.map { it.getDeclaredConstructor().newInstance() as ScenarioTest }
        assertEquals(Scenario.entries.toSet(), tested.map { it.scenario }.toSet())
    }

    @Test
    fun configurationWritesAboveTheGradleRootAreRejected() {
        val placeholder = PluginUnderTest("conventions.placeholder")
        val scenario = Scenario.SUBPROJECT_BELOW_GIT_ROOT
        val consumer = Consumer(tempDir.resolve("writes-above-root"), placeholder, scenario)
        consumer.appendToBuildScript("rootDir.resolve(\"../../.git/config\").appendText(\"\\n\")")
        val error = assertThrows(AssertionError::class.java) { consumer.build.succeeds("check") }
        assertTrue(error.message!!.contains("Configuration changed files: [.git/config]"), error.message)
    }

    @Test
    fun diffSizeEntryFailsWhenCheckNoLongerInstallsHooks() {
        val diffSize = plugins.single { it.id == "conventions.diff-size" }
        val unwired = diffSize.copy(configuration = "tasks.check { setDependsOn(listOf(\"diffSize\")) }")
        val error = assertThrows(AssertionError::class.java) { verifyInScenario(unwired, Scenario.SINGLE_PROJECT, tempDir) }
        assertTrue(error.message!!.contains("Tasks declared as always running were not in the build: [installGitHooks]"), error.message)
    }
}
