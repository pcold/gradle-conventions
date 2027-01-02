package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.TestKitHomes
import dev.pmcb.conventions.harness.WarmTestKit
import dev.pmcb.conventions.harness.catalogVersion
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.io.DataInputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class KotlinJvmPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("consumer") }

    @Test
    fun compilesApplicationAndExplicitApiLibrary() {
        writeApplicationAndLibrary()
        val alwaysRuns = ALWAYS_RUNS + ("describe" to "It prints compiler settings and has no outputs.")
        val result = pinned(alwaysRuns).succeeds("check", "describe", ":library:testFixturesClasses")

        val app = "25 JVM_25 KOTLIN_2_3 KOTLIN_2_3 [-Xjsr305=strict, -Xconsistent-data-class-copy-visibility, -Xcontext-parameters]"
        assertTrue(result.output.contains(":app sample 1.2.3 $app"), result.output)
        val optIns = "-opt-in, kotlin.ExperimentalStdlibApi, -opt-in, kotlin.ExperimentalUnsignedTypes"
        val library = "21 JVM_21 KOTLIN_2_4 KOTLIN_2_3 [-Xjsr305=strict, $optIns, -Xexplicit-api=strict]"
        assertTrue(result.output.contains(":library sample 1.2.3 $library"), result.output)
        assertEquals(69, classFileVersion("app/build/classes/kotlin/main/sample/Application.class"))
        assertEquals(65, classFileVersion("library/build/classes/kotlin/main/sample/Library.class"))
        assertTrue(projectDir.resolve("app/build/classes/kotlin/main/sample/Application\$\$serializer.class").toFile().isFile)
        assertEquals(1, Regex("Task \\S*:checkDaemonHeap").findAll(result.output).count(), result.output)
        assertEquals(TaskOutcome.SUCCESS, result.task(":checkDaemonHeap")!!.outcome)
    }

    @Test
    fun checksHeapOnceForModulesWithSeparatePluginClasspaths() {
        write("gradle.properties", "org.gradle.jvmargs=-Xmx640m\n")
        write("settings.gradle.kts", "$pluginRepositories\ninclude(\"first\", \"second\", \"third\")\n")
        write("first/build.gradle.kts", kotlinModule("kotlinJvm { daemonHeapFloor = \"640m\" }"))
        val otherClasspath = "buildscript { dependencies { classpath(files(\"other\")) } }\n"
        write("second/build.gradle.kts", otherClasspath + kotlinModule("kotlinJvm { daemonHeapFloor = \"700m\" }"))
        write("third/build.gradle.kts", kotlinModule("kotlinJvm { daemonHeapCheckEnabled = false }"))
        val output = buildAndFail("sets -Xmx to 640 MiB, below the floor of 700 MiB.", "check", "--continue").output
        assertEquals(1, Regex("Task \\S*:checkDaemonHeap").findAll(output.substringBefore("FAILURE:")).count(), output)
    }

    @Test
    fun libraryRejectsImplicitVisibilityAndContextParameters() {
        writeApplicationAndLibrary()
        write("library/src/main/kotlin/Library.kt", "package sample\nclass Library\n")
        pinned().failsOnce("isibility must be specified in explicit API mode", ":library:compileKotlin")

        write("library/build.gradle.kts", "plugins { id(\"dev.pmcb.conventions.kotlin-jvm\") }\n")
        write("library/src/main/kotlin/Library.kt", "package sample\ncontext(value: String)\nfun greeting(): String = value\n")
        pinned().failsOnce("The feature \"context parameters\"", ":library:compileKotlin")
    }

    @Test
    fun addsMavenCentralOnlyWithoutSettingsRepositories() {
        write("build.gradle.kts", kotlinModule("println(\"repositories \" + repositories.names)"))
        fun repositories() = consumer(alwaysRuns = emptyMap()).configurationOutput("help")
        write("settings.gradle.kts", pluginRepositories)
        assertTrue(repositories().contains("repositories [MavenRepo]"))

        write("settings.gradle.kts", "$pluginRepositories\ndependencyResolutionManagement { repositories { mavenCentral() } }\n")
        assertTrue(repositories().contains("repositories []"))

        val strict = "dependencyResolutionManagement { repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS }\n"
        write("settings.gradle.kts", "$pluginRepositories\n$strict")
        assertTrue(repositories().contains("repositories []"))
    }

    @Test
    fun requiresKotlinPluginsAndSupportedVersions() {
        write("settings.gradle.kts", pluginRepositories)
        write("build.gradle.kts", "plugins { id(\"dev.pmcb.conventions.kotlin-jvm\") }\n")
        buildAndFail("Add the org.jetbrains.kotlin.jvm plugin with a version to the plugins block", "help")

        write("build.gradle.kts", kotlinModule("kotlinJvm { serialization() }"))
        buildAndFail("Add the org.jetbrains.kotlin.plugin.serialization plugin with a version", "help")

        write("build.gradle.kts", kotlinModule("kotlinJvm { languageVersion = \"9.9\" }"))
        write("src/main/kotlin/Sample.kt", "class Sample\n")
        buildAndFail("The applied Kotlin plugin does not support KotlinVersion KOTLIN_9_9.", "compileKotlin")
    }

    @Test
    fun failsForMissingOrUndersizedCheckedInHeap() {
        writeHeapFixture("")
        buildAndFail("The root gradle.properties does not set -Xmx in org.gradle.jvmargs; the floor is 2048 MiB.", "check")

        writeHeapFixture("org.gradle.jvmargs=-Xmx2g -Dsample=x-Xmx3g -Xmx640m\ndaemonHeapFloor=1g\n")
        val undersized = buildAndFail("The root gradle.properties sets -Xmx to 640 MiB, below the floor of 1024 MiB.", "check").output
        assertTrue(undersized.contains("The running Gradle daemon has a maximum heap of 640 MiB, below the floor of 1024 MiB."), undersized)

        writeHeapFixture("org.gradle.jvmargs=-Xmx2g -Xmx640m\n", "kotlinJvm { daemonHeapFloor = \"700m\" }")
        buildAndFail("sets -Xmx to 640 MiB, below the floor of 700 MiB.", "check")

        writeHeapFixture("org.gradle.jvmargs=-Xmx64m -Xmx640m\ndaemonHeapFloor=640m\n", "kotlinJvm { daemonHeapFloor = \"6g\" }")
        assertEquals(TaskOutcome.SUCCESS, build("check").task(":checkDaemonHeap")!!.outcome)

        writeHeapFixture("org.gradle.jvmargs=-Xmx640m\ndaemonHeapFloor=2048\n")
        buildAndFail("daemonHeapFloor must be a size such as 2g or 2048m, but it is '2048'.", "check")
    }

    @Test
    fun optsOutOfHeapCheck() {
        writeHeapFixture("", "kotlinJvm { daemonHeapCheckEnabled = false }")
        assertEquals(null, consumer(alwaysRuns = emptyMap()).succeeds("check").task(":checkDaemonHeap"))
        writeHeapFixture("daemonHeapCheckEnabled=false\n")
        assertEquals(null, consumer(alwaysRuns = emptyMap()).succeeds("check").task(":checkDaemonHeap"))
    }

    @Test
    fun honorsUserHomeOverrides() {
        writeHeapFixture("org.gradle.jvmargs=-Xmx1g\ndaemonHeapFloor=1g\n")
        val userProperties = TestKitHomes.current().resolve("gradle.properties")
        try {
            userProperties.writeText("org.gradle.jvmargs=${ConsumerBuild.DAEMON_ARGUMENTS}\n")
            val lowered = consumer(daemonArguments = null)
                .fails("The running Gradle daemon has a maximum heap of 640 MiB, below the floor of 1024 MiB.", "check").output
            assertFalse(lowered.contains("The root gradle.properties"), lowered)

            userProperties.writeText("org.gradle.jvmargs=${ConsumerBuild.DAEMON_ARGUMENTS}\ndaemonHeapFloor=640m\n")
            val accepted = consumer(daemonArguments = null).succeeds("check")
            assertEquals(TaskOutcome.SUCCESS, accepted.task(":checkDaemonHeap")!!.outcome)
        } finally {
            userProperties.deleteExisting()
        }
    }

    private fun writeApplicationAndLibrary() {
        write("gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx640m\ndaemonHeapFloor=640m\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                includeBuild("${PinnedCheckout.path}")
                repositories { gradlePluginPortal() }
            }
            plugins {
                id("dev.pmcb.conventions.settings")
                id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
            }
            include("app", "library")
            """.trimIndent() + "\n",
        )
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                alias(conventions.plugins.kotlin.serialization) apply false
                id("dev.pmcb.conventions.kotlin-jvm")
            }
            kotlinJvm { contextParameters = true }
            subprojects {
                group = "sample"
                version = "1.2.3"
            }
            """.trimIndent(),
        )
        write(
            "app/build.gradle.kts",
            """
            plugins {
                id("dev.pmcb.conventions.kotlin-jvm")
                application
            }
            kotlinJvm {
                contextParameters = true
                serialization()
            }
            dependencies { implementation(conventions.kotlinx.serialization.json) }
            $describe
            """.trimIndent(),
        )
        write(
            "library/build.gradle.kts",
            """
            plugins {
                id("dev.pmcb.conventions.kotlin-jvm")
                `java-library`
                `java-test-fixtures`
            }
            kotlinJvm {
                javaVersion = 21
                languageVersion = "2.4"
                apiVersion = "2.3"
                contextParameters = true
                compilerFlags.addAll("-opt-in", "kotlin.ExperimentalStdlibApi", "-opt-in", "kotlin.ExperimentalUnsignedTypes")
                disabledCompilerFlags.add("-Xconsistent-data-class-copy-visibility")
                explicitApi()
            }
            $describe
            """.trimIndent(),
        )
        write(
            "app/src/main/kotlin/Application.kt",
            """
            package sample
            import kotlinx.serialization.Serializable
            @Serializable
            data class Application(val name: String)
            context(application: Application)
            fun greeting(): String = application.name
            """.trimIndent() + "\n",
        )
        write(
            "library/src/main/kotlin/Library.kt",
            """
            package sample
            import dev.pmcb.conventions.result.Result
            public class Library {
                public fun name(): Result<String, Nothing> = Result.Ok("library")
            }
            """.trimIndent() + "\n",
        )
        write(
            "library/src/testFixtures/kotlin/Fixture.kt",
            """
            package sample
            import dev.pmcb.conventions.result.Result
            import dev.pmcb.conventions.result.map
            public fun nameLength(): Result<Int, Nothing> = Library().name().map { it.length }
            """.trimIndent() + "\n",
        )
    }

    private fun writeHeapFixture(properties: String, configuration: String = "") {
        write("settings.gradle.kts", pluginRepositories)
        write("gradle.properties", properties)
        write("build.gradle.kts", kotlinModule(configuration))
    }

    private fun kotlinModule(configuration: String): String {
        val version = catalogVersion("kotlin")
        return "plugins {\n    kotlin(\"jvm\") version \"$version\"\n    id(\"dev.pmcb.conventions.kotlin-jvm\")\n}\n$configuration\n"
    }

    private fun classFileVersion(path: String): Int =
        DataInputStream(Files.newInputStream(projectDir.resolve(path))).use {
            it.readInt()
            it.readUnsignedShort()
            it.readUnsignedShort()
        }

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private fun build(vararg arguments: String): BuildResult =
        consumer(if ("check" in arguments) ALWAYS_RUNS else emptyMap()).succeeds(*arguments)

    private fun buildAndFail(message: String, vararg arguments: String): BuildResult =
        consumer().failsOnce(message, *arguments)

    private fun consumer(
        alwaysRuns: Map<String, String> = ALWAYS_RUNS,
        daemonArguments: String? = ConsumerBuild.DAEMON_ARGUMENTS,
    ) = ConsumerBuild(projectDir, injectPlugins = true, alwaysRuns = alwaysRuns, daemonArguments = daemonArguments)

    private fun pinned(alwaysRuns: Map<String, String> = emptyMap()) = ConsumerBuild(projectDir, alwaysRuns = alwaysRuns)

    companion object {
        val ALWAYS_RUNS = mapOf(
            "checkDaemonHeap" to "It reads the heap of the running Gradle daemon, which Gradle does not track.",
            "check" to "It depends on checkDaemonHeap.",
        )
        private val pluginRepositories = """
            pluginManagement { repositories { gradlePluginPortal() } }
            plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }
        """.trimIndent()
        private val describe = """
            val compilerSettings = tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin").map {
                val options = it.compilerOptions
                listOf(
                    java.toolchain.languageVersion.get(), options.jvmTarget.get().name, options.languageVersion.get().name,
                    options.apiVersion.get().name, options.freeCompilerArgs.get(),
                ).joinToString(" ")
            }
            val label = "${'$'}path ${'$'}group ${'$'}version "
            tasks.register("describe") {
                val line = compilerSettings.map { label + it }
                doLast { println(line.get()) }
            }
        """.trimIndent()
    }
}
