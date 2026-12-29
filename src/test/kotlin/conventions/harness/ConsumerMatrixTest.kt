package conventions.harness

import conventions.DiffSizePluginTest
import conventions.ProducerCheckout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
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

    private val plugins = listOf(
        PluginUnderTest("conventions.placeholder"),
        PluginUnderTest(
            "conventions.no-comments",
            violation = Violation("// hidden", "NoComments: comment is not allowed."),
        ),
        PluginUnderTest(
            "conventions.diff-size",
            violation = Violation(List(401) { "val n$it = $it" }.joinToString("\n"), "over the cap of 400"),
            alwaysRuns = DiffSizePluginTest.ALWAYS_RUNS,
            writes = setOf(".githooks/pre-push", ".git/config"),
        ),
    )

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

    private fun verify(plugin: PluginUnderTest, scenario: Scenario) {
        val consumer = Consumer(pluginCheckout, tempDir.resolve("${plugin.id}-$scenario"), plugin, scenario)
        val before = consumer.trackedFiles()
        consumer.build.succeeds("check")
        assertEquals(emptySet<String>(), changedFiles(before, consumer.trackedFiles()) - allowedWrites(plugin, scenario, before))
        plugin.violation?.let {
            consumer.append(it.line)
            consumer.build.fails(it.message, "check", "--continue")
        }
    }

    private fun changedFiles(before: Set<String>, after: Set<String>): Set<String> =
        names((before - after) + (after - before))

    private fun allowedWrites(plugin: PluginUnderTest, scenario: Scenario, before: Set<String>): Set<String> =
        if (scenario.hooksDir == null) plugin.writes else plugin.writes - names(before)

    private fun names(states: Set<String>): Set<String> = states.map { it.substringBefore('|') }.toSet()
}
