package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.jar.JarFile
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
abstract class ApplicationFixture {
    @TempDir
    lateinit var tempDir: Path

    protected val projectDir: Path by lazy { tempDir.resolve("consumer") }

    protected val libs: Path by lazy { projectDir.resolve("app/build/libs") }

    protected fun serviceLines(jar: Path): List<String> = JarFile(jar.toFile()).use { file ->
        val entries = file.entries().toList().filter { it.name == "META-INF/services/sample.Greeter" }
        assertEquals(1, entries.size)
        file.getInputStream(entries.single()).bufferedReader().readLines().filter { it.isNotBlank() }.sorted()
    }

    protected fun runJar(jar: Path): String {
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val process = ProcessBuilder(java, "-jar", jar.toString()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), output)
        return output
    }

    protected fun writeProject(
        plugins: String = "alias(conventions.plugins.shadow)\nid(\"dev.pmcb.conventions.application\")",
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
            plugins { id("dev.pmcb.conventions.settings") }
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
                "import dev.pmcb.conventions.EmptyPropertyBehavior\nplugins {\n$plugins\n}",
                before,
                "applicationConventions {\n$mainClass\n$settings\n}",
                "dependencies {\nimplementation(project(\":alpha\"))\nimplementation(project(\":beta\"))\n}",
                describe,
                extra,
            ).joinToString("\n"),
        )
    }

    protected fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    protected fun build(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        consumer(environment, printingTasks.filterKeys { it in arguments }).succeeds(*arguments)

    protected fun buildFromCache(vararg arguments: String, environment: Map<String, String> = emptyMap()): BuildResult =
        consumer(environment).reusesCache(*arguments)

    protected fun assertFails(message: String, vararg arguments: String) {
        consumer().fails(message, *arguments)
    }

    protected fun consumer(environment: Map<String, String> = emptyMap(), alwaysRuns: Map<String, String> = emptyMap()) = ConsumerBuild(
        projectDir,
        injectPlugins = true,
        environment = environment,
        alwaysRuns = alwaysRuns,
        unsetVariables = setOf("SAMPLE_FILLED", "SAMPLE_EMPTY"),
    )

    protected companion object {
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
