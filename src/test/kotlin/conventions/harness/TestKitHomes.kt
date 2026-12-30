package conventions.harness

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText

object TestKitHomes {
    private val root by lazy {
        val runs = Path.of("build/testkit").toAbsolutePath().createDirectories()
        runs.listDirectoryEntries().filter(::claim).forEach { it.toFile().deleteRecursively() }
        Files.createTempDirectory(runs, "run").also { check(claim(it)) }
    }
    private val claims = mutableListOf<FileLock>()
    private val next = AtomicInteger()
    private val resolveAll = """
        tasks.register("resolveAll") {
            val resolvable = configurations.filter { it.isCanBeResolved }.map { it.incoming.files }
            doLast { resolvable.forEach { it.files } }
        }
    """.trimIndent() + "\n"
    private val inputs = listOf("build.gradle.kts", "settings.gradle.kts", "gradle", "src/main") +
        listOf("harness", "matrix").map { "src/test/kotlin/conventions/$it" }
    private val snapshot by lazy {
        runCatching {
            HomeSnapshot(Path.of(System.getProperty("testkit.snapshots")), inputs.map(Path::of), ::warm)
                .also { it.prepare(root.resolve("warm")) }
        }
    }
    private val current = ThreadLocal.withInitial {
        val ready = snapshot.getOrThrow()
        root.resolve("${next.getAndIncrement()}").createDirectories().also(ready::copyTo)
    }

    fun current(): Path = current.get()

    private fun claim(run: Path): Boolean =
        FileChannel.open(run.resolve("run.lock"), CREATE, WRITE).tryLock()?.let(claims::add) ?: false

    private fun warm(home: Path) {
        val directory = Files.createTempDirectory("warm")
        try {
            Consumer(directory.resolve("consumer"), commonTools(), testKitDir = { home }, offline = false).build.succeeds("check")
            resolveDependencyScripts(directory.resolve("scripts").createDirectories(), home)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    private fun resolveDependencyScripts(project: Path, home: Path) {
        Consumer.writeSettings(project)
        MatrixEntry.all().flatMap { it.dependencyScripts }.forEachIndexed { index, script ->
            project.resolve("settings.gradle.kts").appendText("include(\"script$index\")\n")
            project.resolve("script$index").createDirectories().resolve("build.gradle.kts").writeText("$script\n$resolveAll")
        }
        ConsumerBuild(project, testKitDir = { home }, offline = false).succeedsOnce("resolveAll")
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
}
