package conventions

import conventions.harness.ConsumerBuild
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.jar.JarFile
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.writeText

class ApplicationPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("consumer") }
    private val libs: Path by lazy { projectDir.resolve("app/build/libs") }

    @Test
    fun checkBuildsRunnableJarWithMergedServices() {
        writeProject(settings = "archiveFileName = \"deployed.jar\"")
        val result = build("check")
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:shadowJar")!!.outcome)
        assertEquals(services, serviceLines(libs.resolve("deployed.jar")))
        assertEquals("main services=[Alpha, Beta, Main]", runJar(libs.resolve("deployed.jar")).lines().first())
        assertReused(build("check"))
    }

    @Test
    fun appliesArchiveSettingsToEveryShadowJar() {
        writeProject(settings = "archiveBaseName = \"service\"", extra = "version = \"1.2\"\n$workerJar")
        val result = build("shadowJar", "workerJar", "describe")
        assertEquals(services, serviceLines(libs.resolve("service-1.2-all.jar")))
        assertEquals(services, serviceLines(libs.resolve("worker.jar")))
        assertTrue(result.output.contains("zip64 {shadowJar=true, workerJar=true}"), result.output)

        writeProject(settings = "zip64 = false\nmergeServiceFiles = false\ncheckFatJarEnabled = false", extra = "version = \"\"\n$workerJar")
        assertNull(build("check").task(":app:shadowJar"))
        assertTrue(build("describe").output.contains("zip64 {shadowJar=false, workerJar=false}"))
        build("shadowJar")
        assertEquals(1, serviceLines(libs.resolve("app-all.jar")).size)
    }

    @Test
    fun acceptsSettingsAfterTasksAreRealized() {
        writeProject(before = eagerAccess, settings = "zip64 = false")
        assertTrue(build("check", "describe").output.contains("zip64 {shadowJar=false}"))
        assertEquals(services, serviceLines(libs.resolve("app-all.jar")))
        writeProject(before = eagerAccess, settings = "mergeServiceFiles = false")
        build("check")
        assertEquals(1, serviceLines(libs.resolve("app-all.jar")).size)
    }

    @Test
    fun sharesOneArchiveWithKtorPlugin() {
        val ktor = "alias(conventions.plugins.kotlin.jvm)\nalias(conventions.plugins.ktor)"
        val convention = "id(\"conventions.application\")"
        listOf("$ktor\n$convention", "$convention\n$ktor").forEach { plugins ->
            libs.toFile().deleteRecursively()
            writeProject(plugins, "archiveFileName = \"deployed.jar\"\nfatJarTask = \"buildFatJar\"\nzip64 = true", before = eagerAccess)
            val result = build("check", "describe")
            assertEquals(TaskOutcome.SUCCESS, result.task(":app:buildFatJar")!!.outcome)
            assertTrue(result.output.contains("zip64 {shadowJar=true}"), result.output)
            assertEquals(setOf("app.jar", "deployed.jar"), libs.listDirectoryEntries().map { it.name }.toSet())
            assertEquals(services, serviceLines(libs.resolve("deployed.jar")))

            writeProject(plugins, extra = "ktor { fatJar { archiveFileName = \"other.jar\" } }")
            assertFails("property 'archiveFileName' cannot be changed any further.", "check")
            writeProject(plugins, "mergeServiceFiles = false")
            assertFails("plugin always merges service files, so mergeServiceFiles must stay enabled.", "check")
        }
    }

    @Test
    fun loadsDevelopmentPropertiesIntoEveryLauncher() {
        writeProject(extra = worker)
        val inherited = mapOf("SAMPLE_FILLED" to "inherited", "SAMPLE_EMPTY" to "inherited")
        assertEnvironment("inherited", "inherited", build("run", "worker", environment = inherited))

        write("dev.properties", "SAMPLE_FILLED=first\nSAMPLE_EMPTY=")
        val loaded = build("run", "worker", environment = inherited)
        assertReused(loaded)
        assertEnvironment("first", "inherited", loaded)
        write("dev.properties", "SAMPLE_FILLED=second\nSAMPLE_EMPTY=")
        val changed = build("run", "worker", environment = inherited)
        assertReused(changed)
        assertEnvironment("second", "inherited", changed)

        write("config/local.properties", "SAMPLE_FILLED=configured\nSAMPLE_EMPTY=")
        val settings = "developmentPropertiesFile = \"config/local.properties\"\n$PASS_THROUGH"
        writeProject(settings = settings, extra = worker)
        assertEnvironment("configured", "", build("run", "worker", environment = inherited))
    }

    @Test
    fun rerunsLaunchersWithOutputsWhenEmptyPropertyBehaviorChanges() {
        write("dev.properties", "SAMPLE_FILLED=first\nSAMPLE_EMPTY=")
        val inherited = mapOf("SAMPLE_EMPTY" to "inherited")
        writeProject(extra = seed)
        val ignored = build("seed", environment = inherited)
        assertTrue(ignored.output.contains("seed filled=first empty=[inherited]"), ignored.output)
        writeProject(settings = PASS_THROUGH, extra = seed)
        val passed = build("seed", environment = inherited)
        assertTrue(passed.output.contains("seed filled=first empty=[]"), passed.output)
    }

    @Test
    fun readsDevelopmentPropertiesAsUtf8() {
        val file = projectDir.resolve("dev.properties").toFile()
        listOf("", "\uFEFF").forEach { mark ->
            write("dev.properties", "${mark}SAMPLE_FILLED=größe\nSAMPLE_EMPTY=")
            assertEquals(mapOf("SAMPLE_FILLED" to "größe"), readProperties(file, EmptyPropertyBehavior.IGNORE))
        }
    }

    @Test
    fun rejectsDevelopmentPropertiesThatGitDoesNotIgnore() {
        writeProject()
        write("dev.properties", "SAMPLE_FILLED=secret")
        val checkouts = ProducerCheckout(tempDir)
        checkouts.git(projectDir, "init")
        assertFails("dev.properties is not ignored by Git.", "run")
        write(".gitignore", "dev.properties")
        assertTrue(build("run").output.contains("filled=secret"))
        checkouts.git(projectDir, "add", "--force", "dev.properties")
        assertFails("dev.properties is not ignored by Git.", "run")
    }

    @Test
    fun rejectsDevelopmentPropertiesThatGitCannotCheck() {
        writeProject()
        write("dev.properties", "SAMPLE_FILLED=secret")
        write(".gitignore", "dev.properties")
        write(".git", "gitdir: missing")
        assertFails("dev.properties is ignored: fatal: ", "run")
    }

    @Test
    fun rejectsInvalidSettings() {
        writeProject(settings = "archiveFileName = \"deployed.jar\"\narchiveBaseName = \"service\"")
        assertFails("Set archiveFileName or archiveBaseName in applicationConventions, not both.", "check")
        writeProject(settings = "fatJarTask = \"jar\"")
        assertFails("fatJarTask must be shadowJar or buildFatJar, but it is 'jar'.", "check")
        writeProject(mainClass = "")
        assertFails("Set mainClass in applicationConventions of project ':app'.", "check")
        writeProject(extra = "application { mainClass = \"sample.Other\" }")
        assertFails("property 'mainClass' cannot be changed any further.", "check")
        writeProject(plugins = "id(\"conventions.application\")")
        assertFails("Add the com.gradleup.shadow plugin with a version to the plugins block of project ':app'.", "check")
    }

    private fun assertEnvironment(filled: String, empty: String, result: BuildResult) {
        listOf("main", "worker").forEach {
            assertTrue(result.output.contains("$it filled=$filled empty=[$empty]"), result.output)
        }
    }

    private fun assertReused(result: BuildResult) =
        assertTrue(result.output.contains("Configuration cache entry reused."), result.output)

    private fun serviceLines(jar: Path): List<String> = JarFile(jar.toFile()).use { file ->
        val entries = file.entries().toList().filter { it.name == "META-INF/services/sample.Greeter" }
        assertEquals(1, entries.size)
        file.getInputStream(entries.single()).bufferedReader().readLines().filter { it.isNotBlank() }.sorted()
    }

    private fun runJar(jar: Path): String {
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val process = ProcessBuilder(java, "-jar", jar.toString()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), output)
        return output
    }

    private fun writeProject(
        plugins: String = "alias(conventions.plugins.shadow)\nid(\"conventions.application\")",
        settings: String = "",
        extra: String = "",
        before: String = "",
        mainClass: String = "mainClass = \"sample.Main\"",
    ) {
        write("gradle.properties", "conventions.version=0.1.0\nkotlin.internal.collectFUSMetrics=false")
        write(
            "settings.gradle.kts",
            """
            pluginManagement { repositories { gradlePluginPortal() } }
            plugins { id("conventions.settings") }
            dependencyResolutionManagement { repositories { mavenCentral() } }
            include("app", "api", "alpha", "beta")
            """,
        )
        write("api/build.gradle.kts", "plugins { `java-library` }")
        write("api/src/main/java/sample/Greeter.java", "package sample;\npublic interface Greeter {}")
        listOf("Alpha", "Beta").forEach { name ->
            val module = name.lowercase()
            write("$module/build.gradle.kts", "plugins { `java-library` }\ndependencies { api(project(\":api\")) }")
            write("$module/src/main/java/sample/$name.java", "package sample;\npublic class $name implements Greeter {}")
            write("$module/src/main/resources/META-INF/services/sample.Greeter", "sample.$name")
        }
        write("app/src/main/resources/META-INF/services/sample.Greeter", "sample.Main")
        write("app/src/main/java/sample/Main.java", mainSource)
        write(
            "app/build.gradle.kts",
            listOf(
                "import conventions.EmptyPropertyBehavior\nplugins {\n$plugins\n}",
                before,
                "applicationConventions {\n$mainClass\n$settings\n}",
                "dependencies {\nimplementation(project(\":alpha\"))\nimplementation(project(\":beta\"))\n}",
                describe,
                extra,
            ).joinToString("\n"),
        )
    }

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    private fun build(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        consumer(environment, printingTasks.filterKeys { it in arguments }).succeeds(*arguments)

    private fun assertFails(message: String, vararg arguments: String) {
        consumer().fails(message, *arguments)
    }

    private fun consumer(environment: Map<String, String> = emptyMap(), alwaysRuns: Map<String, String> = emptyMap()) = ConsumerBuild(
        projectDir,
        injectPlugins = true,
        environment = environment,
        alwaysRuns = alwaysRuns,
        unsetVariables = setOf("SAMPLE_FILLED", "SAMPLE_EMPTY"),
    )

    private companion object {
        val printingTasks = listOf("describe", "run", "worker").associateWith { "It prints values and has no outputs." }
        val eagerAccess = "tasks.withType<Jar> { archiveFileName.get() }"
        val services = listOf("sample.Alpha", "sample.Beta", "sample.Main")
        val mainSource = """
            package sample;
            import java.io.PrintStream;
            import java.nio.charset.StandardCharsets;
            import java.util.ServiceLoader;
            import java.util.TreeSet;
            public class Main implements Greeter {
                public static void main(String[] args) {
                    String name = args.length == 0 ? "main" : args[0];
                    TreeSet<String> services = new TreeSet<>();
                    ServiceLoader.load(Greeter.class).forEach(it -> services.add(it.getClass().getSimpleName()));
                    PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
                    out.println(name + " services=" + services);
                    out.println(name + " filled=" + System.getenv("SAMPLE_FILLED") + " empty=[" + System.getenv("SAMPLE_EMPTY") + "]");
                }
            }
        """
        val describe = """
            tasks.register("describe") {
                val zip64 = provider {
                    tasks.withType<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>().associate { it.name to it.isZip64 }.toSortedMap()
                }
                doLast { println("zip64 " + zip64.get()) }
            }
        """.trimIndent()
        val worker = launcher("worker")
        val seed = launcher("seed", "outputs.file(layout.buildDirectory.file(\"seed.txt\"))")
        const val PASS_THROUGH = "emptyPropertyBehavior = EmptyPropertyBehavior.PASS_THROUGH"

        fun launcher(name: String, configuration: String = "") = """
            tasks.register<JavaExec>("$name") {
                classpath = sourceSets.main.get().runtimeClasspath
                mainClass = "sample.Main"
                args("$name")
                applicationConventions.loadDevelopmentEnvironment(this)
                $configuration
            }
        """.trimIndent()

        val workerJar = """
            tasks.register<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("workerJar") {
                archiveFileName = "worker.jar"
                from(sourceSets.main.get().output)
                configurations = listOf(project.configurations.runtimeClasspath.get())
            }
        """.trimIndent()
    }
}
