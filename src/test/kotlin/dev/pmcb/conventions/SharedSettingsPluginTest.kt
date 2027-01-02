package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.WarmTestKit
import dev.pmcb.conventions.harness.catalogVersion
import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class SharedSettingsPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("consumer") }

    @Test
    fun importsCatalogBesideLocalCatalogAndConstrainsEveryProject() {
        writeSettings("include(\"app\", \"nested:library\")", "includeBuild(\"${PinnedCheckout.path}\")")
        write("gradle.properties", "conventions.version=0.1.0\n")
        write("gradle/libs.versions.toml", "[libraries]\nlocal = \"org.slf4j:slf4j-api:2.0.17\"\n")
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.ktlint) apply false
                alias(conventions.plugins.kover) apply false
            }
            """.trimIndent(),
        )
        val module = """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                alias(conventions.plugins.ktlint)
                alias(conventions.plugins.kover)
            }
            dependencies {
                implementation(conventions.kotlinx.coroutines.debug)
                implementation(libs.local)
            }
            tasks.dependencies {
                val version = "ktlint " + ktlint.version.get()
                doLast { println(version) }
            }
        """.trimIndent()
        write("app/build.gradle.kts", module)
        write("nested/library/build.gradle.kts", module)

        val arguments = arrayOf(
            "buildEnvironment",
            ":app:buildEnvironment",
            ":app:dependencies",
            ":nested:library:dependencies",
        )
        val result = ConsumerBuild(
            projectDir,
            toleratedDeprecations = mapOf(
                "The Configuration.setVisible(boolean) method has been deprecated. " +
                    "This is scheduled to be removed in Gradle 11." to "SCA-349",
            ),
        ).succeeds(*arguments)
        val environment = outputOf(result, ":buildEnvironment")
        assertEquals(2, "ktlint ${catalogVersion("ktlint-cli")}".toRegex(RegexOption.LITERAL).findAll(result.output).count())
        assertTrue(environment.contains("org.freemarker:freemarker:2.3.32 -> ${catalogVersion("freemarker")}"), environment)
        listOf(":app:dependencies", ":nested:library:dependencies").map { outputOf(result, it) }.forEach { report ->
            assertTrue(report.contains("kotlinx-coroutines-debug:${catalogVersion("kotlinx-coroutines")}"), report)
            assertTrue(report.contains("org.slf4j:slf4j-api:2.0.17"), report)
            assertTrue(report.contains(Regex("""logback-classic:1\.3\.\d+ -> ${Regex.escape(catalogVersion("logback"))}""")), report)
        }
    }

    @Test
    fun constrainsJacksonOnBuildscriptClasspath() {
        writeSettings()
        write("build.gradle.kts", "plugins { alias(conventions.plugins.node.gradle) }\n")
        val output = build("buildEnvironment").output
        assertTrue(output.contains(Regex("""jackson-databind:\S+ -> ${Regex.escape(catalogVersion("jackson"))}""")), output)
    }

    @Test
    fun constrainsGuavaOnBuildscriptClasspath() {
        writeSettings()
        write("build.gradle.kts", buildscriptDependency("com.google.guava:guava:31.1-jre"))
        val output = build("buildEnvironment").output
        assertTrue(output.contains("com.google.guava:guava:31.1-jre -> ${catalogVersion("guava")}"), output)
    }

    @Test
    fun rejectsBuildscriptVersionsBelowFloor() {
        writeSettings()
        listOf(
            "org.freemarker:freemarker" to "2.3.32",
            "com.google.guava:guava" to "31.1-jre",
            "com.fasterxml.jackson.core:jackson-databind" to "2.14.2",
        ).forEach { (module, version) ->
            val force = "configurations.classpath { resolutionStrategy.force(\"$module:$version\") }"
            write("build.gradle.kts", buildscriptDependency("$module:$version", force))
            buildAndFail("$module:$version is below the security floor", "help")
        }
        write("build.gradle.kts", buildscriptDependency("org.freemarker:freemarker:2.3.32!!"))
        buildAndFail("org.freemarker:freemarker:{strictly 2.3.32}", "help")
    }

    @Test
    fun acceptsForcedJacksonAtFloorBelowSelectedBom() {
        writeSettings()
        val module = "com.fasterxml.jackson.core:jackson-databind"
        val floor = catalogVersion("jackson")
        val extra = """
            dependencies { classpath(platform("com.fasterxml.jackson:jackson-bom:2.23.0")) }
            configurations.classpath { resolutionStrategy.force("$module:$floor") }
        """.trimIndent()
        write("build.gradle.kts", buildscriptDependency("$module:2.23.0", extra))
        val output = build("buildEnvironment").output
        assertTrue(output.contains("$module:2.23.0 -> $floor"), output)
        assertTrue(output.contains("com.fasterxml.jackson:jackson-bom:2.23.0"), output)
    }

    @Test
    fun raisesJacksonReleasedWithoutBomMetadata() {
        writeSettings()
        val module = "com.fasterxml.jackson.core:jackson-databind"
        write("build.gradle.kts", buildscriptDependency("$module:2.11.4"))
        val output = build("buildEnvironment").output
        assertTrue(output.contains("$module:2.11.4 -> ${catalogVersion("jackson")}"), output)
    }

    @Test
    fun rejectsJacksonModulesForcedBelowFloor() {
        writeSettings()
        listOf("jackson-databind:2.11.4", "jackson-annotations:2.21").forEach { forced ->
            val module = "com.fasterxml.jackson.core:$forced"
            val force = "configurations.classpath { resolutionStrategy.force(\"$module\") }"
            write("build.gradle.kts", buildscriptDependency(module, force))
            buildAndFail("$module is below the security floor", "help")
        }
    }

    @Test
    fun rejectsKtlintLogbackBelowFloorInSubproject() {
        writeSettings("include(\"nested:library\")")
        listOf("logback-classic", "logback-core").forEach { module ->
            val forced = "ch.qos.logback:$module:1.3.14"
            write(
                "nested/library/build.gradle.kts",
                """
                plugins {
                    alias(conventions.plugins.kotlin.jvm)
                    alias(conventions.plugins.ktlint)
                }
                configurations.named("ktlint") { resolutionStrategy.force("$forced") }
                tasks.register("resolveKtlint") {
                    val classpath = files(configurations.named("ktlint"))
                    inputs.files(classpath)
                    doLast { classpath.files }
                }
                """.trimIndent(),
            )
            val message = "$forced is below the security floor ${catalogVersion("logback")}."
            consumer().failsWithAndWithoutCache(message, ":nested:library:resolveKtlint")
        }
    }

    @Test
    fun importsCatalogUnderConfiguredName() {
        writeSettings()
        write("gradle.properties", "conventions.catalog=shared\n")
        write("build.gradle.kts", "println(\"module \" + shared.jooq.kotlin.coroutines.get())\n")
        val output = consumer().configurationOutput("help")
        assertTrue(output.contains("module org.jooq:jooq-kotlin-coroutines:"), output)
    }

    @Test
    fun failsWhenCatalogVersionDiffersFromPluginVersion() {
        val otherCatalog =
            "dependencyResolutionManagement.versionCatalogs.create(\"other\") { version(\"gradle-conventions\", \"0.0.1\") }\n"
        val message = "Version catalog other is from gradle-conventions 0.0.1 but the applied plugins are from 0.1.0."

        writeSettings(otherCatalog)
        write("build.gradle.kts", "")
        buildAndFail(message, "help")

        write("settings.gradle.kts", otherCatalog)
        write("build.gradle.kts", "plugins { id(\"dev.pmcb.conventions.placeholder\") }\n")
        buildAndFail(message, "help")
    }

    @Test
    fun appliesNodeVersionFromCatalog() {
        writeSettings()
        write("build.gradle.kts", frontend(""))
        val output = consumer().configurationOutput("help")
        assertTrue(output.contains("node ${catalogVersion("node-runtime")} download true"), output)
    }

    @Test
    fun acceptsNodeVersionAtFloor() {
        writeSettings()
        val floor = catalogVersion("node-v22-floor")
        write("build.gradle.kts", frontend("frontend { nodeVersion = \"$floor\" }"))
        val output = consumer().configurationOutput("help")
        assertTrue(output.contains("node $floor"), output)
    }

    @Test
    fun rejectsNodeVersionsWithoutSecurityFloor() {
        writeSettings()
        listOf("22.9.0", "23.11.1").forEach { version ->
            write("build.gradle.kts", frontend("frontend { nodeVersion = \"$version\" }"))
            buildAndFail("Node $version does not meet a security floor.", "help")
        }
    }

    @Test
    fun requiresNodePluginForFrontend() {
        writeSettings()
        write("build.gradle.kts", "plugins { id(\"dev.pmcb.conventions.frontend\") }\n")
        buildAndFail("Apply the com.github.node-gradle.node plugin next to dev.pmcb.conventions.frontend", "help")
    }

    @Test
    fun rejectsNodeFromPath() {
        writeSettings()
        write("build.gradle.kts", frontend("node { download = false }"))
        buildAndFail("cannot be changed any further", "help")
    }

    @Test
    fun rejectsNodeVersionSetAroundTheConvention() {
        writeSettings()
        write("build.gradle.kts", frontend("node { version = \"22.9.0\" }"))
        buildAndFail("cannot be changed any further", "help")
    }

    @Test
    fun requiresSettingsPluginForToolVersions() {
        write("settings.gradle.kts", "")
        write("build.gradle.kts", "plugins { id(\"dev.pmcb.conventions.frontend\") }\n")
        buildAndFail("Apply the dev.pmcb.conventions.settings plugin in the settings file.", "help")
    }

    @Test
    fun failsOnJdkBelowFloor() {
        writeSettings()
        write("gradle.properties", "org.gradle.java.home=${System.getProperty("jdk17.home")}\n")
        buildAndFail("Gradle must run on JDK 21 or later (found JDK 17).", "help")
    }

    private fun outputOf(result: BuildResult, task: String): String =
        result.output.split("\n> Task ").filter { it.lineSequence().first() == task }.joinToString("\n")

    private fun frontend(configuration: String): String =
        """
        plugins {
            alias(conventions.plugins.node.gradle)
            id("dev.pmcb.conventions.frontend")
        }
        $configuration
        println("node " + node.version.get() + " download " + node.download.get())
        """.trimIndent() + "\n"

    private fun buildscriptDependency(notation: String, extra: String = ""): String =
        """
        buildscript {
            repositories { mavenCentral() }
            dependencies { classpath("$notation") }
            $extra
        }
        """.trimIndent() + "\n"

    private fun writeSettings(extra: String = "", pluginSource: String = "") = write(
        "settings.gradle.kts",
        """
        pluginManagement {
            $pluginSource
            repositories { gradlePluginPortal() }
        }
        plugins { id("dev.pmcb.conventions.settings") }
        dependencyResolutionManagement { repositories { mavenCentral() } }
        $extra
        """.trimIndent() + "\n",
    )

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private fun build(vararg arguments: String): BuildResult = consumer().succeeds(*arguments)

    private fun buildAndFail(message: String, vararg arguments: String): BuildResult =
        consumer().fails(message, *arguments)

    private fun consumer() = ConsumerBuild(projectDir, injectPlugins = true)
}
