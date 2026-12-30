package conventions.harness

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

@ExtendWith(WarmTestKit::class)
sealed class ScenarioTest(val scenario: Scenario) {
    @TempDir
    lateinit var tempDir: Path

    @TestFactory
    fun everyPluginWorks(): List<DynamicTest> = MatrixEntry.all().filter { scenario in it.scenarios }.map { plugin ->
        DynamicTest.dynamicTest("${plugin.id} $scenario") { verifyInScenario(plugin, scenario, tempDir) }
    }
}

class SingleProjectTest : ScenarioTest(Scenario.SINGLE_PROJECT)

class OwnDetektBaselineAndHooksPathTest : ScenarioTest(Scenario.OWN_DETEKT_BASELINE_AND_HOOKS_PATH)

class SubprojectBelowGitRootTest : ScenarioTest(Scenario.SUBPROJECT_BELOW_GIT_ROOT)

fun verifyInScenario(plugin: PluginUnderTest, scenario: Scenario, tempDir: Path) {
    val consumer = Consumer(tempDir.resolve("${plugin.id}-$scenario"), plugin, scenario)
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
