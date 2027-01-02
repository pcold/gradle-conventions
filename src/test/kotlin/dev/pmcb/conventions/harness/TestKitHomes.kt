package dev.pmcb.conventions.harness

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText

object TestKitHomes {
    private val root by lazy { runDirectory(Path.of("build/testkit").toAbsolutePath()) }
    private val next = AtomicInteger()
    private val resolveAll = """
        tasks.register("resolveAll") {
            val resolvable = configurations.filter { it.isCanBeResolved }.map { it.incoming.files }
            doLast { resolvable.forEach { it.files } }
        }
    """.trimIndent() + "\n"
    private val snapshot by lazy {
        runCatching {
            HomeSnapshot(Path.of(System.getProperty("testkit.snapshots")), warmUpInputs(), ::warm)
                .also { it.prepare(root.resolve("warm")) }
        }
    }
    private val current = ThreadLocal.withInitial {
        val ready = snapshot.getOrThrow()
        root.resolve("${next.getAndIncrement()}").createDirectories().also(ready::copyTo)
    }

    fun current(): Path = current.get()

    fun runDirectory(runs: Path): Path {
        val own = ProcessHandle.current().pid()
        val found = runs.createDirectories().listDirectoryEntries()
        val others = ProcessHandle.allProcesses().map { "run-${it.pid()}" }.toList() - "run-$own"
        found.filter { it.name !in others }.forEach { it.toFile().deleteRecursively() }
        return runs.resolve("run-$own").createDirectories()
    }

    private fun warmUpInputs(): List<Path> =
        listOf("build.gradle.kts", "settings.gradle.kts", "gradle", "src/main", "jooq-transactor").map(PinnedCheckout.producer::resolve) +
            RunnerUses.compiledClassDirs().flatMap { listOf(it.resolve("dev/pmcb/conventions/harness"), it.resolve("dev/pmcb/conventions/matrix")) }
                .filter { it.isDirectory() }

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
        val lint = plugins.getValue("dev.pmcb.conventions.kotlin-lint")
        val applied = listOf(
            "dev.pmcb.conventions.coverage",
            "dev.pmcb.conventions.no-comments",
            "dev.pmcb.conventions.build-id",
            "dev.pmcb.conventions.frontend",
        ).map(plugins::getValue)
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
