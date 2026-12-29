package conventions

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.DataInputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

class KotlinJvmPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("consumer") }

    @Test
    fun compilesApplicationAndExplicitApiLibrary() {
        val checkouts = ProducerCheckout(tempDir)
        val checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", tempDir.resolve("gradle-conventions"))
        writeApplicationAndLibrary("includeBuild(\"$checkout\")")
        val runner = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withArguments("check", "describe", "--configuration-cache")
        val result = runner.build()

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

        val reused = runner.build()
        assertTrue(reused.output.contains("Configuration cache entry reused."), reused.output)
        assertEquals(TaskOutcome.SUCCESS, reused.task(":checkDaemonHeap")!!.outcome)
    }

    @Test
    fun checksHeapOnceForModulesWithSeparatePluginClasspaths() {
        write("gradle.properties", "org.gradle.jvmargs=-Xmx640m\n")
        write("settings.gradle.kts", "$pluginRepositories\ninclude(\"first\", \"second\", \"third\")\n")
        write("first/build.gradle.kts", kotlinModule("kotlinJvm { daemonHeapFloor = \"640m\" }"))
        val otherClasspath = "buildscript { dependencies { classpath(files(\"other\")) } }\n"
        write("second/build.gradle.kts", otherClasspath + kotlinModule("kotlinJvm { daemonHeapFloor = \"700m\" }"))
        write("third/build.gradle.kts", kotlinModule("kotlinJvm { daemonHeapCheckEnabled = false }"))
        val output = buildAndFail("check", "--continue", "--configuration-cache").output
        assertTrue(output.contains("sets -Xmx to 640 MiB, below the floor of 700 MiB."), output)
        assertEquals(1, Regex("Task \\S*:checkDaemonHeap").findAll(output.substringBefore("FAILURE:")).count(), output)
    }

    @Test
    fun libraryRejectsImplicitVisibilityAndContextParameters() {
        writeApplicationAndLibrary()
        write("library/src/main/kotlin/Library.kt", "package sample\nclass Library\n")
        val implicit = buildAndFail(":library:compileKotlin").output
        assertTrue(implicit.contains("isibility must be specified in explicit API mode"), implicit)

        write("library/build.gradle.kts", "plugins { id(\"conventions.kotlin-jvm\") }\n")
        write("library/src/main/kotlin/Library.kt", "package sample\ncontext(value: String)\nfun greeting(): String = value\n")
        val context = buildAndFail(":library:compileKotlin").output
        assertTrue(context.contains("The feature \"context parameters\""), context)
    }

    @Test
    fun addsMavenCentralOnlyWithoutSettingsRepositories() {
        write("build.gradle.kts", kotlinModule("println(\"repositories \" + repositories.names)"))
        write("settings.gradle.kts", pluginRepositories)
        assertTrue(build("help").output.contains("repositories [MavenRepo]"))

        write("settings.gradle.kts", "$pluginRepositories\ndependencyResolutionManagement { repositories { mavenCentral() } }\n")
        assertTrue(build("help").output.contains("repositories []"))

        val strict = "dependencyResolutionManagement { repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS }\n"
        write("settings.gradle.kts", "$pluginRepositories\n$strict")
        assertTrue(build("help").output.contains("repositories []"))
    }

    @Test
    fun requiresKotlinPluginsAndSupportedVersions() {
        write("settings.gradle.kts", pluginRepositories)
        write("build.gradle.kts", "plugins { id(\"conventions.kotlin-jvm\") }\n")
        val missing = buildAndFail("help").output
        assertTrue(missing.contains("Add the org.jetbrains.kotlin.jvm plugin with a version to the plugins block"), missing)

        write("build.gradle.kts", kotlinModule("kotlinJvm { serialization() }"))
        val serialization = buildAndFail("help").output
        assertTrue(serialization.contains("Add the org.jetbrains.kotlin.plugin.serialization plugin with a version"), serialization)

        write("build.gradle.kts", kotlinModule("kotlinJvm { languageVersion = \"9.9\" }"))
        write("src/main/kotlin/Sample.kt", "class Sample\n")
        val language = buildAndFail("compileKotlin").output
        assertTrue(language.contains("The applied Kotlin plugin does not support KotlinVersion KOTLIN_9_9."), language)
    }

    @Test
    fun failsForMissingOrUndersizedCheckedInHeap() {
        writeHeapFixture("")
        val missing = buildAndFail("check", "--configuration-cache").output
        assertTrue(missing.contains("The root gradle.properties does not set -Xmx in org.gradle.jvmargs; the floor is 2048 MiB."), missing)

        writeHeapFixture("org.gradle.jvmargs=-Xmx2g -Dsample=x-Xmx3g -Xmx640m\ndaemonHeapFloor=1g\n")
        val undersized = buildAndFail("check", "--configuration-cache").output
        assertTrue(undersized.contains("The root gradle.properties sets -Xmx to 640 MiB, below the floor of 1024 MiB."), undersized)
        assertTrue(undersized.contains("The running Gradle daemon has a maximum heap of 640 MiB, below the floor of 1024 MiB."), undersized)

        writeHeapFixture("org.gradle.jvmargs=-Xmx2g -Xmx640m\n", "kotlinJvm { daemonHeapFloor = \"700m\" }")
        val extensionFloor = buildAndFail("check").output
        assertTrue(extensionFloor.contains("sets -Xmx to 640 MiB, below the floor of 700 MiB."), extensionFloor)

        writeHeapFixture("org.gradle.jvmargs=-Xmx64m -Xmx640m\ndaemonHeapFloor=640m\n", "kotlinJvm { daemonHeapFloor = \"6g\" }")
        assertEquals(TaskOutcome.SUCCESS, build("check").task(":checkDaemonHeap")!!.outcome)

        writeHeapFixture("org.gradle.jvmargs=-Xmx640m\ndaemonHeapFloor=2048\n")
        val invalid = buildAndFail("check").output
        assertTrue(invalid.contains("daemonHeapFloor must be a size such as 2g or 2048m, but it is '2048'."), invalid)
    }

    @Test
    fun optsOutOfHeapCheck() {
        writeHeapFixture("", "kotlinJvm { daemonHeapCheckEnabled = false }")
        assertEquals(null, build("check").task(":checkDaemonHeap"))
        writeHeapFixture("daemonHeapCheckEnabled=false\n")
        assertEquals(null, build("check").task(":checkDaemonHeap"))
    }

    @Test
    fun honorsUserHomeOverrides() {
        val userHome = Path.of("build/kotlin-jvm-user-home").toAbsolutePath().createDirectories()
        writeHeapFixture("org.gradle.jvmargs=-Xmx1g\ndaemonHeapFloor=1g\n")
        userHome.resolve("gradle.properties").writeText("org.gradle.jvmargs=-Xmx640m\n")
        val lowered = runner("check").withTestKitDir(userHome.toFile()).buildAndFail().output
        assertTrue(lowered.contains("The running Gradle daemon has a maximum heap of 640 MiB, below the floor of 1024 MiB."), lowered)
        assertFalse(lowered.contains("The root gradle.properties"), lowered)

        userHome.resolve("gradle.properties").writeText("org.gradle.jvmargs=-Xmx640m\ndaemonHeapFloor=640m\n")
        val accepted = runner("check").withTestKitDir(userHome.toFile()).build()
        assertEquals(TaskOutcome.SUCCESS, accepted.task(":checkDaemonHeap")!!.outcome)
    }

    private fun writeApplicationAndLibrary(pluginSource: String = "") {
        write("gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx1g\ndaemonHeapFloor=1g\n")
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                $pluginSource
                repositories { gradlePluginPortal() }
            }
            plugins {
                id("conventions.settings")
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
                id("conventions.kotlin-jvm")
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
                id("conventions.kotlin-jvm")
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
                id("conventions.kotlin-jvm")
                `java-library`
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
        write("library/src/main/kotlin/Library.kt", "package sample\npublic class Library\n")
    }

    private fun writeHeapFixture(properties: String, configuration: String = "") {
        write("settings.gradle.kts", pluginRepositories)
        write("gradle.properties", properties)
        write("build.gradle.kts", kotlinModule(configuration))
    }

    private fun kotlinModule(configuration: String): String {
        val catalog = Path.of("gradle/conventions.versions.toml").readText()
        val version = Regex("""(?m)^kotlin = "([^"]+)"$""").find(catalog)!!.groupValues[1]
        return "plugins {\n    kotlin(\"jvm\") version \"$version\"\n    id(\"conventions.kotlin-jvm\")\n}\n$configuration\n"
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

    private fun build(vararg arguments: String): BuildResult = runner(*arguments).build()

    private fun buildAndFail(vararg arguments: String): BuildResult = runner(*arguments).buildAndFail()

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir.toFile())
        .withPluginClasspath()
        .withArguments(*arguments)

    private companion object {
        val pluginRepositories = """
            pluginManagement { repositories { gradlePluginPortal() } }
            plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }
        """.trimIndent()
        val describe = """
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
