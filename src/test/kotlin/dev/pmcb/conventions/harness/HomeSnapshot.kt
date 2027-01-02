package dev.pmcb.conventions.harness

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.extension
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.isSymbolicLink
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.notExists
import kotlin.io.path.readBytes
import kotlin.io.path.relativeTo
import kotlin.io.path.setLastModifiedTime

class HomeSnapshot(private val store: Path, private val inputs: List<Path>, private val warm: (Path) -> Unit) {
    private val snapshot = store.resolve(key())

    fun prepare(warmHome: Path) {
        FileChannel.open(store.createDirectories().resolve("snapshots.lock"), CREATE, WRITE).use { channel ->
            channel.lock().use {
                if (snapshot.notExists()) create(warmHome.createDirectories())
                snapshot.setLastModifiedTime(FileTime.from(Instant.now()))
                val expiry = FileTime.from(Instant.now() - RETENTION)
                snapshots().filter { it.getLastModifiedTime() < expiry }.forEach { it.moveTo(partial(it)) }
                store.listDirectoryEntries("*$PARTIAL").forEach { it.toFile().deleteRecursively() }
            }
        }
    }

    fun copyTo(home: Path) = copy(snapshot, home)

    private fun create(home: Path) {
        snapshots().maxByOrNull { it.getLastModifiedTime() }?.let { copy(it, home) }
        warm(home)
        val partial = partial(snapshot)
        partial.toFile().deleteRecursively()
        copy(home, partial)
        partial.moveTo(snapshot)
    }

    private fun partial(snapshot: Path): Path = snapshot.resolveSibling("${snapshot.name}$PARTIAL")

    private fun snapshots(): List<Path> =
        store.listDirectoryEntries().filter { it.isDirectory() && !it.name.endsWith(PARTIAL) }

    private fun key(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputs.forEach { input ->
            val files = Files.walk(input).use { paths -> paths.filter { it.isRegularFile() }.sorted().toList() }
            files.forEach {
                digest.update("${input.name}/${it.relativeTo(input).invariantSeparatorsPathString}\u0000".toByteArray())
                digest.update(MessageDigest.getInstance("SHA-256").digest(it.readBytes()))
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun copy(from: Path, to: Path) = from.toFile().walk()
        .onEnter { it.name != "test-kit-daemon" && it.name != ".tmp" && !it.toPath().isSymbolicLink() }
        .map { it.toPath() }
        .filter { it.extension != "lock" && (it.isSymbolicLink() || it.isRegularFile()) }
        .forEach { it.copyTo(to.resolve(it.relativeTo(from)).createParentDirectories(), COPY_ATTRIBUTES, NOFOLLOW_LINKS) }

    private companion object {
        const val PARTIAL = ".partial"
        val RETENTION: Duration = Duration.ofDays(7)
    }
}
