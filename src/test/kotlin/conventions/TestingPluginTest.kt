package conventions

import conventions.harness.ConsumerBuild
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.DataInputStream
import java.nio.file.Path
import java.util.jar.JarFile
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText

class TestingPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("consumer") }
    private val home: Path by lazy { tempDir.resolve("home").createDirectories() }

    @Test
    fun randomizesReplaysAndFiltersSpecs() {
        writeModule()
        val seeded = mapOf("KOTEST_ORDER_SEED" to "42")
        val first = build("test", "-PtestForks=1", environment = seeded)
        assertEquals(specs.toSet(), order(first).map { it.substringBefore(' ') }.toSet(), first.output)
        assertEquals(specs.size * TESTS, order(first).size, first.output)
        assertEquals(specs.size, first.output.lines().count { it.trim() == "KOTEST_ORDER_SEED=42" }, first.output)
        assertNotEquals(order(first).filter { it.startsWith("SampleA") }.sorted(), order(first).filter { it.startsWith("SampleA") })

        val replayed = build("test", "-PtestForks=1", "--rerun", environment = seeded)
        assertEquals(order(first), order(replayed))
        val unchanged = build("test", "-PtestForks=1", environment = seeded)
        assertEquals(TaskOutcome.UP_TO_DATE, unchanged.task(":test")!!.outcome)
        assertTrue(unchanged.output.contains("Configuration cache entry reused."), unchanged.output)

        val other = build("test", "-PtestForks=1", environment = mapOf("KOTEST_ORDER_SEED" to "7"))
        assertEquals(TaskOutcome.SUCCESS, other.task(":test")!!.outcome)
        assertEquals(order(first).toSet(), order(other).toSet())
        assertNotEquals(order(first), order(other))

        val unseeded = List(2) { build("test", "-PtestForks=1", "--rerun") }
        assertNotEquals(order(unseeded[0]), order(unseeded[1]))
        val replay = build("test", "-PtestForks=1", environment = mapOf("KOTEST_ORDER_SEED" to seeds(unseeded[1]).single()))
        assertEquals(order(unseeded[1]), order(replay))

        val forked = build("test", "--rerun")
        assertEquals(2, orderPerFork(forked).size, forked.output)
        val forkedReplay = build("test", "--rerun", environment = mapOf("KOTEST_ORDER_SEED" to seeds(forked).single()))
        assertEquals(orderPerFork(forked), orderPerFork(forkedReplay))

        val oneSpec = build("test", "-Dkotest.filter.specs=*SampleA")
        assertEquals(setOf("SampleA"), order(oneSpec).map { it.substringBefore(' ') }.toSet())
        val oneTest = build("test", "-Dkotest.filter.tests=case 3")
        assertEquals(specs.map { "$it 3" }.toSet(), order(oneTest).toSet())
    }

    @Test
    fun keepsOrderThatSpecsDeclare() {
        writeModule()
        write("src/test/kotlin/OrderedSpecs.kt", orderedSpecs)
        val runs = listOf("42", "7").map { build("test", "-PtestForks=1", environment = mapOf("KOTEST_ORDER_SEED" to it)) }
        fun tests(result: BuildResult, name: String) = order(result).filter { it.startsWith("$name ") }
        runs.forEach { result ->
            listOf("Property", "Function").forEach { name ->
                assertEquals((1..TESTS).map { "$name $it" }, tests(result, name), result.output)
            }
        }
        assertEquals(TESTS, tests(runs[0], "Annotation").size, runs[0].output)
        assertEquals(tests(runs[0], "Annotation"), tests(runs[1], "Annotation"))
    }

    @Test
    fun runsSpecsFromPinnedCheckout() {
        val checkouts = ProducerCheckout(tempDir)
        val checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", tempDir.resolve("gradle-conventions"))
        writeModule(pluginSource = "includeBuild(\"$checkout\")")
        val result = ConsumerBuild(projectDir).succeeds("test")
        assertEquals(specs.size * TESTS, order(result).size, result.output)
        assertEquals(1, seeds(result).size, result.output)
    }

    @Test
    fun tracksInputsAndForwardsSettings() {
        writeModule(
            """
            testConventions {
                defaultTestForks = 4
                testMaxHeapSize = "384m"
                testInputs.from("contract.txt")
                forwardedSystemProperties.add("sample.property")
                forwardedEnvironmentVariables.add("SAMPLE_VARIABLE")
                kotestExtensions.add("sample.AfterEverything")
            }
            """,
        )
        write("contract.txt", "one\n")
        write("src/test/kotlin/AfterEverything.kt", afterEverything)
        val sample = mapOf("SAMPLE_VARIABLE" to "first")
        val first = build("test", "describe", "-Dsample.property=forwarded", environment = sample)
        assertTrue(first.output.contains("settings 4 384m FULL"), first.output)
        assertTrue(first.output.contains("finished forwarded first"), first.output)

        val cached = build("test", "-Dsample.property=forwarded", environment = sample)
        assertEquals(TaskOutcome.UP_TO_DATE, cached.task(":test")!!.outcome)
        write("contract.txt", "two\n")
        val changed = build("test", "-Dsample.property=forwarded", environment = sample)
        assertEquals(TaskOutcome.SUCCESS, changed.task(":test")!!.outcome)
        val variable = build("test", "-Dsample.property=forwarded", environment = mapOf("SAMPLE_VARIABLE" to "second"))
        assertTrue(variable.output.contains("finished forwarded second"), variable.output)
        assertTrue(build("describe", "-PtestForks=3").output.contains("settings 3 384m FULL"))
    }

    @Test
    fun rejectsInvalidSettings() {
        writeModule()
        assertFails("testForks must be a positive whole number, but it is 'many'.", "test", "-PtestForks=many")
        val seed = mapOf("KOTEST_ORDER_SEED" to "tomorrow")
        assertFails("KOTEST_ORDER_SEED must be a whole number, but it is 'tomorrow'.", "test", environment = seed)

        write("src/test/kotlin/OtherConfig.kt", "package sample\nclass OtherConfig : io.kotest.core.config.AbstractProjectConfig()\n")
        assertFails("The shared Kotest configuration is enabled, so remove [sample.OtherConfig]", "test")
        writeModule("testConventions { sharedKotestConfigEnabled = false }")
        assertFalse(build("test").output.contains("KOTEST_ORDER_SEED"))

        writeModule("dependencies { testImplementation(project(\":support\")) }")
        projectDir.resolve("src/test/kotlin/OtherConfig.kt").deleteExisting()
        projectDir.resolve("settings.gradle.kts").appendText("include(\"support\")\n")
        val support = "plugins { id(\"conventions.kotlin-jvm\") }\nkotlinJvm { javaVersion = 21 }\n"
        write("support/build.gradle.kts", support + "dependencies { api(conventions.kotest.runner.junit5) }\n")
        val base = "abstract class BaseConfig : io.kotest.core.config.AbstractProjectConfig()"
        write("support/src/main/kotlin/SupportConfig.kt", "package support\n$base\nclass SupportConfig : BaseConfig()\n")
        assertFails("The shared Kotest configuration is enabled, so remove [support.SupportConfig]", "test")
        write("support/src/main/resources/kotest.properties", "kotest.framework.config.fqn=support.SupportConfig\n")
        assertFails("support.jar!/kotest.properties or set sharedKotestConfigEnabled to false.", "test")

        writeModule()
        write("src/test/resources/kotest.properties", "#kotest.framework.config.fqn=sample.OtherConfig\n")
        build("test")
        write("src/test/resources/kotest.properties", "kotest.framework.config.fqn=sample.OtherConfig\n")
        assertFails("Remove kotest.framework.config.fqn from ", "test")

        writeModule("testConventions {\n testcontainersEnabled = true\n testcontainersImagePrefix = \"registry.example\"\n}")
        assertFails("testcontainersImagePrefix must end with a slash, but it is 'registry.example'.", "test")
    }

    @Test
    fun appliesContainerSettingsToTestsAndJavaExec() {
        writeContainerModule("testcontainersPostgresEnabled = true")
        val actions = mapOf("GITHUB_ACTIONS" to "true")
        val blank = actions + ("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX" to "")
        assertContainerSettings("mirror.gcr.io/", build("test", "--rerun", "launch", environment = blank))
        assertContainerSettings("mirror.gcr.io/", build("test", "--rerun", "launch", environment = actions))
        assertContainerSettings("", build("test", "--rerun", "launch"))
        val inherited = actions + ("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX" to "inherited.example/")
        assertContainerSettings("inherited.example/", build("test", "--rerun", "launch", environment = inherited))

        val socket = home.resolve("Library/Containers/com.docker.docker/Data/docker.raw.sock")
        socket.parent.createDirectories()
        socket.writeText("")
        assertContainerSettings("", build("test", "--rerun", "launch"), "unix://$socket 1.44 true 1.44")

        val remote = mapOf("DOCKER_HOST" to "tcp://docker.example:2375")
        assertContainerSettings("", build("test", "--rerun", "launch", environment = remote), "tcp://docker.example:2375 null null null")

        val prefix = "testcontainersImagePrefix = \"registry.example/hub/\""
        writeContainerModule("testcontainersPostgresEnabled = true\n$prefix\ntestcontainersMirrorMode = TestcontainersMirrorMode.ALWAYS")
        assertContainerSettings("registry.example/hub/", build("test", "--rerun", "launch"), "unix://$socket 1.44 true 1.44")
        writeContainerModule("testcontainersPostgresEnabled = true\ntestcontainersMirrorMode = TestcontainersMirrorMode.NEVER")
        assertContainerSettings("", build("test", "--rerun", "launch", environment = actions), "unix://$socket 1.44 true 1.44")
    }

    @Test
    fun addsContainerDependenciesOnlyOnRequest() {
        writeModule()
        val plain = build("modules", environment = mapOf("GITHUB_ACTIONS" to "true")).output
        assertTrue(plain.contains("module io.kotest:kotest-runner-junit5-jvm:"), plain)
        assertFalse(plain.contains("testcontainers") || plain.contains("com.github.docker-java"), plain)

        writeModule("testConventions { testcontainersEnabled = true }")
        val containers = build("modules").output
        assertTrue(containers.contains("module io.kotest.extensions:kotest-extensions-testcontainers:"), containers)
        assertFalse(containers.contains("kafka") || containers.contains("testcontainers-postgresql"), containers)
        assertFalse(Regex("module org\\.testcontainers:\\S+:1\\.").containsMatchIn(containers), containers)

        writeModule("testConventions { testcontainersPostgresEnabled = true }")
        val postgres = build("modules").output
        assertTrue(postgres.contains("module org.testcontainers:testcontainers-postgresql:2."), postgres)
        assertFalse(Regex("module org\\.testcontainers:\\S+:1\\.").containsMatchIn(postgres), postgres)
    }

    @Test
    fun sharedConfigRunsOnOldTestJvms() {
        JarFile(SharedCatalog.kotestConfig).use { jar ->
            val classes = jar.entries().toList().filter { it.name.endsWith(".class") }
            assertTrue(classes.isNotEmpty())
            classes.forEach { entry ->
                val version = DataInputStream(jar.getInputStream(entry)).use {
                    it.readInt()
                    it.readUnsignedShort()
                    it.readUnsignedShort()
                }
                assertEquals(JAVA_8_CLASS_FILE, version, entry.name)
            }
        }
    }

    private fun assertContainerSettings(prefix: String, result: BuildResult, docker: String = "null null null null") {
        val variable = prefix.ifEmpty { null }
        assertTrue(result.output.contains("image ${prefix}postgres:18"), result.output)
        assertTrue(result.output.contains("test $variable $docker"), result.output)
        assertTrue(result.output.contains("launch $variable $docker"), result.output)
    }

    private fun writeContainerModule(settings: String) {
        writeModule("testConventions {\n$settings\n}")
        projectDir.resolve("build.gradle.kts").let { it.writeText("import conventions.TestcontainersMirrorMode\n" + it.toFile().readText()) }
        write("src/main/kotlin/Launch.kt", launch)
        write(
            "src/test/kotlin/ImageSpec.kt",
            """
            package sample
            import io.kotest.core.spec.style.FunSpec
            import org.testcontainers.utility.DockerImageName
            import org.testcontainers.utility.ImageNameSubstitutor
            class ImageSpec : FunSpec({
                test("resolves the image") {
                    val image = ImageNameSubstitutor.instance().apply(DockerImageName.parse("postgres:18"))
                    println("image " + image.asCanonicalNameString())
                    report("test")
                }
            })
            """,
        )
    }

    private fun writeModule(settings: String = "", pluginSource: String = "") {
        write("gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx1g\nkotlin.internal.collectFUSMetrics=false\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                $pluginSource
                repositories { gradlePluginPortal() }
            }
            plugins { id("conventions.settings") }
            """,
        )
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                id("conventions.kotlin-jvm")
                id("conventions.testing")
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

    private fun order(result: BuildResult): List<String> = ran(result).map { it.substringBeforeLast(' ') }

    private fun orderPerFork(result: BuildResult): Set<List<String>> =
        ran(result).groupBy({ it.substringAfterLast(' ') }, { it.substringBeforeLast(' ') }).values.toSet()

    private fun ran(result: BuildResult): List<String> =
        result.output.lines().map { it.trim() }.filter { it.startsWith("ran ") }.map { it.removePrefix("ran ") }

    private fun seeds(result: BuildResult): Set<String> =
        Regex("KOTEST_ORDER_SEED=(-?\\d+)").findAll(result.output).map { it.groupValues[1] }.toSet()

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    private fun build(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        consumer(environment, arguments.toSet()).succeeds(*arguments, "-Duser.home=$home")

    private fun assertFails(message: String, vararg arguments: String, environment: Map<String, String> = emptyMap()) {
        consumer(environment).fails(message, *arguments, "-Duser.home=$home")
    }

    private fun consumer(environment: Map<String, String>, arguments: Set<String> = emptySet()) = ConsumerBuild(
        projectDir,
        injectPlugins = true,
        environment = environment,
        alwaysRuns = printingTasks.filterKeys { it in arguments } +
            if ("--rerun" in arguments) mapOf("test" to "The arguments include --rerun.") else emptyMap(),
        unsetVariables = controlled,
    )

    private companion object {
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
