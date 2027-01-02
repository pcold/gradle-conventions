package dev.pmcb.conventions.harness

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension

@ExtendWith(WarmTestKit::class)
interface MatrixEntry {
    val plugin: PluginUnderTest

    @TestFactory
    fun worksInEveryScenario(@TempDir tempDir: Path): List<DynamicTest> = plugin.scenarios.map { scenario ->
        DynamicTest.dynamicTest("${plugin.id} $scenario") { verifyInScenario(plugin, scenario, tempDir) }
    }

    companion object {
        private const val PACKAGE = "dev.pmcb.conventions.matrix"

        fun all(): List<PluginUnderTest> = RunnerUses.compiledClassDirs()
            .map { it.resolve(PACKAGE.replace('.', '/')) }
            .filter { it.isDirectory() }
            .flatMap { it.listDirectoryEntries("*.class") }
            .map { Class.forName("$PACKAGE.${it.nameWithoutExtension}") }
            .filter { MatrixEntry::class.java.isAssignableFrom(it) }
            .map { (it.getDeclaredConstructor().newInstance() as MatrixEntry).plugin }
            .sortedBy { it.id }
    }
}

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
