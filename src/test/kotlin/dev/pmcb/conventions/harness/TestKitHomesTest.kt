package dev.pmcb.conventions.harness

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText

class TestKitHomesTest {
    @TempDir
    lateinit var runs: Path

    @Test
    fun removesOnlyTheHomesOfRunsThatEnded() {
        val ended = ProcessBuilder("git", "--version").start().also { it.waitFor() }.pid()
        val live = ProcessHandle.current().parent().get().pid()
        val own = ProcessHandle.current().pid()
        listOf("run-$ended", "run-$live", "run-$own", "0").forEach {
            runs.resolve("$it/caches").createDirectories().resolve("old.txt").writeText("old")
        }
        runs.resolve("stray.txt").writeText("stray")
        val current = TestKitHomes.runDirectory(runs)
        assertEquals(runs.resolve("run-$own"), current)
        assertEquals(emptyList<Path>(), current.listDirectoryEntries())
        assertEquals(setOf("run-$live", "run-$own"), runs.listDirectoryEntries().map { it.name }.toSet())
    }
}
