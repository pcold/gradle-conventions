package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
abstract class TestingFixture {
    @TempDir
    lateinit var tempDir: Path

    protected val projectDir: Path by lazy { tempDir.resolve("consumer") }

    protected val home: Path by lazy { tempDir.resolve("home").createDirectories() }

    protected fun writeModule(settings: String = "", pluginSource: String = "") {
        write("gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx1g\nkotlin.internal.collectFUSMetrics=false\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                $pluginSource
                repositories { gradlePluginPortal() }
            }
            plugins { id("dev.pmcb.conventions.settings") }
            """,
        )
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                id("dev.pmcb.conventions.kotlin-jvm")
                id("dev.pmcb.conventions.testing")
            }
            kotlinJvm { javaVersion = 21 }
            tasks.test { testLogging.showStandardStreams = true }
            tasks.register<JavaExec>("launch") {
                classpath = sourceSets.main.get().runtimeClasspath
                mainClass = "sample.LaunchKt"
            }
            tasks.register("describe") {
                val line = tasks.test.map { "settings ${'$'}{it.maxParallelForks} ${'$'}{it.maxHeapSize} ${'$'}{it.testLogging.exceptionFormat}" }
                doLast { println(line.get()) }
            }
            tasks.register("modules") {
                val root = configurations.testRuntimeClasspath.flatMap { it.incoming.artifacts.resolvedArtifacts }
                val ids = root.map { artifacts -> artifacts.map { it.id.componentIdentifier.displayName } }
                doLast { ids.get().forEach { println("module " + it) } }
            }
            """.trimIndent() + "\n" + settings.trimIndent() + "\n",
        )
        specs.forEach { name ->
            write(
                "src/test/kotlin/$name.kt",
                """
                package sample
                import io.kotest.core.spec.style.FunSpec
                class $name : FunSpec({
                    (1..$TESTS).forEach { test("case ${'$'}it") { println("ran $name ${'$'}it " + System.getProperty("org.gradle.test.worker")) } }
                })
                """,
            )
        }
    }

    protected fun order(result: BuildResult): List<String> = ran(result).map { it.substringBeforeLast(' ') }

    protected fun orderPerFork(result: BuildResult): Set<List<String>> =
        ran(result).groupBy({ it.substringAfterLast(' ') }, { it.substringBeforeLast(' ') }).values.toSet()

    protected fun ran(result: BuildResult): List<String> =
        result.output.lines().map { it.trim() }.filter { it.startsWith("ran ") }.map { it.removePrefix("ran ") }

    protected fun seeds(result: BuildResult): Set<String> =
        Regex("KOTEST_ORDER_SEED=(-?\\d+)").findAll(result.output).map { it.groupValues[1] }.toSet()

    protected fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    protected fun build(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        consumer(environment, arguments.toSet()).succeeds(*arguments, "-Duser.home=$home")

    protected fun buildOnce(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        consumer(environment).succeedsOnce(*arguments, "-Duser.home=$home")

    protected fun assertFails(message: String, vararg arguments: String, environment: Map<String, String> = emptyMap()) {
        consumer(environment).fails(message, *arguments, "-Duser.home=$home")
    }

    protected fun consumer(environment: Map<String, String>, arguments: Set<String> = emptySet()) = ConsumerBuild(
        projectDir,
        injectPlugins = true,
        environment = environment,
        alwaysRuns = printingTasks.filterKeys { it in arguments } +
            if ("--rerun" in arguments) mapOf("test" to "The arguments include --rerun.") else emptyMap(),
        unsetVariables = controlled,
    )

    protected companion object {
        const val TESTS = 8
        const val JAVA_8_CLASS_FILE = 52
        val printingTasks = listOf("describe", "launch", "modules").associateWith { "It prints values and has no outputs." }
        val specs = listOf("SampleA", "SampleB", "SampleC", "SampleD")
        val controlled = setOf(
            "GITHUB_ACTIONS", "KOTEST_ORDER_SEED", "TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX",
            "DOCKER_HOST", "DOCKER_API_VERSION", "TESTCONTAINERS_RYUK_DISABLED",
        )
        val orderedSpecs = """
            package sample
            import io.kotest.core.spec.style.AnnotationSpec
            import io.kotest.core.spec.style.FunSpec
            import io.kotest.core.test.TestCaseOrder
            private fun ran(name: String, number: Int) = println("ran ${'$'}name ${'$'}number worker")
            class PropertyOrder : FunSpec({
                testOrder = TestCaseOrder.Sequential
                (1..$TESTS).forEach { test("case ${'$'}it") { ran("Property", it) } }
            })
            class FunctionOrder : FunSpec({
                (1..$TESTS).forEach { test("case ${'$'}it") { ran("Function", it) } }
            }) {
                override fun testCaseOrder() = TestCaseOrder.Sequential
            }
            class AnnotationOrder : AnnotationSpec() {
                @Test fun zulu() = ran("Annotation", 1)
                @Test fun alpha() = ran("Annotation", 2)
                @Test fun yankee() = ran("Annotation", 3)
                @Test fun bravo() = ran("Annotation", 4)
                @Test fun xray() = ran("Annotation", 5)
                @Test fun charlie() = ran("Annotation", 6)
                @Test fun whiskey() = ran("Annotation", 7)
                @Test fun delta() = ran("Annotation", 8)
            }
        """
        val afterEverything = """
            package sample
            import io.kotest.core.listeners.AfterProjectListener
            class AfterEverything : AfterProjectListener {
                override suspend fun afterProject() {
                    println("finished " + System.getProperty("sample.property") + " " + System.getenv("SAMPLE_VARIABLE"))
                }
            }
        """
        val launch = """
            package sample
            fun report(source: String) {
                val docker = listOf("DOCKER_HOST", "DOCKER_API_VERSION", "TESTCONTAINERS_RYUK_DISABLED").map(System::getenv)
                val values = listOf(System.getenv("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX")) + docker + System.getProperty("api.version")
                println(source + " " + values.joinToString(" "))
            }
            fun main() = report("launch")
        """
    }
}
