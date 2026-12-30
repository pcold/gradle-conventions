package conventions.harness

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.isSymbolicLink
import kotlin.io.path.moveTo
import kotlin.io.path.name
import kotlin.io.path.notExists
import kotlin.io.path.relativeTo

object TestKitHomes {
    private const val PARALLELISM = "junit.jupiter.execution.parallel.config.fixed.parallelism"
    private val root = Path.of("build/testkit").toAbsolutePath()
    private val next = AtomicInteger()
    private val warmed by lazy { runCatching(::warmFirstAndCopy) }
    private val current = ThreadLocal.withInitial {
        val home = warmed.getOrThrow().resolve("${next.getAndIncrement()}").createDirectories()
        home.also { it.resolve("gradle.properties").deleteIfExists() }
    }

    fun current(): Path = current.get()

    private fun warmFirstAndCopy(): Path {
        val first = root.resolve("0").createDirectories()
        val project = Files.createTempDirectory("warm")
        try {
            Consumer(project.resolve("consumer"), commonTools(), testKitDir = { first }).build.succeeds("check")
        } finally {
            project.toFile().deleteRecursively()
        }
        (1 until Integer.getInteger(PARALLELISM)).map { root.resolve("$it") }.filter { it.notExists() }.forEach { copy(first, it) }
        return root
    }

    private fun commonTools(): PluginUnderTest {
        val plugins = MatrixEntry.all().associateBy { it.id }
        val lint = plugins.getValue("conventions.kotlin-lint")
        val applied = listOf("conventions.coverage", "conventions.no-comments", "conventions.build-id").map(plugins::getValue)
        return lint.copy(
            alwaysRuns = applied.fold(lint.alwaysRuns) { all, plugin -> all + plugin.alwaysRuns },
            configuration = applied.fold(listOf(lint.configuration)) { all, plugin -> all + "apply(plugin = \"${plugin.id}\")" + plugin.configuration }
                .filter { it.isNotEmpty() }
                .joinToString("\n"),
            moduleFiles = applied.fold(lint.moduleFiles) { all, plugin -> all + plugin.moduleFiles },
            requiredPlugins = plugins.values.fold(emptyMap()) { all, plugin -> all + plugin.requiredPlugins },
            toleratedDeprecations = applied.fold(lint.toleratedDeprecations) { all, plugin -> all + plugin.toleratedDeprecations },
        )
    }

    private fun copy(from: Path, to: Path) {
        val partial = to.resolveSibling("${to.name}.partial")
        partial.toFile().deleteRecursively()
        from.toFile().walk().onEnter { it.name != "daemon" && it.name != ".tmp" && !it.toPath().isSymbolicLink() }
            .map { it.toPath() }
            .filter { it.extension != "lock" && (it.isSymbolicLink() || it.isRegularFile()) }
            .forEach { it.copyTo(partial.resolve(it.relativeTo(from)).createParentDirectories(), COPY_ATTRIBUTES, NOFOLLOW_LINKS) }
        partial.moveTo(to)
    }
}
