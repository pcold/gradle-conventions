package dev.pmcb.conventions.harness

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RunnerUsesTest {
    @TempDir
    lateinit var classes: Path

    private val harnessClass = "dev/pmcb/conventions/harness/ConsumerBuild.class"

    @Test
    fun onlyTheHarnessUsesGradleRunner() {
        val compiled = RunnerUses.compiledClassDirs()
        assertTrue(harnessClass in RunnerUses.all(compiled))
        assertEquals(emptyList<String>(), RunnerUses.outsideHarness(compiled))
    }

    @Test
    fun rawGradleRunnerUseIsReported() {
        val bytes = ConsumerBuild::class.java.getResourceAsStream("ConsumerBuild.class")!!.use { it.readBytes() }
        Files.write(classes.resolve("RawRunnerTest.class"), bytes)
        assertEquals(listOf("RawRunnerTest.class"), RunnerUses.outsideHarness(listOf(classes)))
    }
}
