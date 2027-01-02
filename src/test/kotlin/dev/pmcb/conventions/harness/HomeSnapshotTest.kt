package dev.pmcb.conventions.harness

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.attribute.FileTime
import java.time.Duration
import java.time.Instant
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.setLastModifiedTime
import kotlin.io.path.writeText

class HomeSnapshotTest {
    @TempDir
    lateinit var tempDir: Path

    private val store: Path by lazy { tempDir.resolve("store") }
    private val input: Path by lazy { tempDir.resolve("input.txt").apply { writeText("first") } }
    private val warmed = mutableListOf<String>()

    @Test
    fun warmsOnceForTheSameInputs() {
        assertEquals("first", modules("a"))
        assertEquals("first", modules("b"))
        assertEquals(listOf("first"), warmed)
    }

    @Test
    fun warmsNewInputsFromTheNewestSnapshot() {
        modules("a")
        input.writeText("second")
        assertEquals("firstsecond", modules("b"))
        input.writeText("first")
        assertEquals("first", modules("c"))
        assertEquals(listOf("first", "second"), warmed)
    }

    @Test
    fun picksTheNewestOfSeveralSnapshots() {
        listOf("first" to 2L, "second" to 1L).forEach { (text, days) ->
            input.writeText(text)
            HomeSnapshot(store, listOf(input)) { write(it, "$text.txt", text) }.prepare(tempDir.resolve(text))
            snapshots().maxBy { it.getLastModifiedTime() }.setLastModifiedTime(FileTime.from(Instant.now() - Duration.ofDays(days)))
        }
        input.writeText("third")
        val home = tempDir.resolve("third")
        HomeSnapshot(store, listOf(input)) { }.prepare(home)
        assertTrue(home.resolve("second.txt").exists())
    }

    @Test
    fun warmsWhileItHoldsTheLock() {
        assertThrows(OverlappingFileLockException::class.java) {
            HomeSnapshot(store, listOf(input)) { modules("a") }.prepare(tempDir.resolve("outer"))
        }
        assertTrue(snapshots().isEmpty())
    }

    @Test
    fun removesWhatAnInterruptedRunLeftBehind() {
        write(store, "interrupted.partial/modules.txt", "x")
        modules("a")
        assertEquals(1, snapshots().size)
        assertFalse(store.resolve("interrupted.partial").exists())
    }

    @Test
    fun removesSnapshotsThatNoRunUsedForAWeek() {
        modules("a")
        val unused = snapshots().single()
        unused.setLastModifiedTime(FileTime.from(Instant.now() - Duration.ofDays(8)))
        input.writeText("second")
        modules("b")
        assertFalse(unused.exists())
        assertEquals(1, snapshots().size)
    }

    @Test
    fun keepsAnOldSnapshotThatARunUsesAgain() {
        modules("a")
        snapshots().single().setLastModifiedTime(FileTime.from(Instant.now() - Duration.ofDays(8)))
        assertEquals("first", modules("b"))
        assertEquals(listOf("first"), warmed)
    }

    @Test
    fun keepsNoSnapshotOfAFailedWarmUp() {
        assertThrows(IllegalStateException::class.java) { HomeSnapshot(store, listOf(input)) { error("offline") }.prepare(tempDir.resolve("failed")) }
        assertTrue(snapshots().isEmpty())
        assertEquals("first", modules("a"))
    }

    @Test
    fun leavesLocksAndDaemonsBehind() {
        HomeSnapshot(store, listOf(input)) { home ->
            listOf("test-kit-daemon/registry.bin", "modules-2.lock", "modules-2.bin").forEach { write(home, it, "x") }
        }.prepare(tempDir.resolve("warm"))
        assertEquals(listOf("modules-2.bin"), snapshots().single().listDirectoryEntries().map { it.name })
    }

    private fun modules(name: String): String {
        val home = tempDir.resolve(name)
        val snapshot = HomeSnapshot(store, listOf(input)) { warm ->
            warmed += input.readText()
            write(warm, "modules.txt", input.readText())
        }
        snapshot.prepare(tempDir.resolve("warm-$name"))
        snapshot.copyTo(home)
        return home.resolve("modules.txt").readText()
    }

    private fun write(home: Path, name: String, text: String) =
        home.resolve(name).apply { parent.createDirectories() }.writeText(text, options = arrayOf(CREATE, APPEND))

    private fun snapshots(): List<Path> = store.listDirectoryEntries().filter { it.isDirectory() }
}
