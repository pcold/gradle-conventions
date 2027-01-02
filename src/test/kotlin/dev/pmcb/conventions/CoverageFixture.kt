package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
abstract class CoverageFixture {
    @TempDir
    lateinit var projectDir: Path

    @BeforeEach
    fun writeBuild() {
        write("gradle.properties", "conventions.version=0.1.0\ndaemonHeapFloor=640m\norg.gradle.jvmargs=-Xmx640m\n")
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
            include("a", "b")
            """,
        )
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.kover) apply false
            }
            """,
        )
        listOf("a", "b").forEach { writeModule(it) }
    }

    protected fun writeModule(name: String, settings: String = "") {
        write(
            "$name/build.gradle.kts",
            """
            import dev.pmcb.conventions.GeneratedPackages
            plugins {
                id("dev.pmcb.conventions.kotlin-jvm")
                id("dev.pmcb.conventions.testing")
                id("dev.pmcb.conventions.coverage")
            }
            kotlinJvm { javaVersion = 21 }
            """.trimIndent() + "\n" + settings.trimIndent(),
        )
        val functions = (1..TESTED + 1).joinToString("\n") { "    fun value$it(): Int = $it" }
        write("$name/src/main/kotlin/Sample.kt", "package sample\nclass Sample {\n$functions\n}\n")
        val calls = (1..TESTED).joinToString("\n") { "        Sample().value$it()" }
        write(
            "$name/src/test/kotlin/SampleTest.kt",
            "package sample\nclass SampleTest : io.kotest.core.spec.style.FunSpec({\n    test(\"values\") {\n$calls\n    }\n})\n",
        )
    }

    protected fun untested(packageName: String, name: String, annotation: String = ""): String =
        "package $packageName\n${annotation}class $name {\n    fun one(): Int = 1\n    fun two(): Int = 2\n}\n"

    protected fun xmlReport(module: String): Path = projectDir.resolve("$module/build/reports/kover/report.xml")

    protected fun htmlReport(module: String): Path = projectDir.resolve("$module/build/reports/kover/html/index.html")

    protected fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    protected fun build(vararg arguments: String): BuildResult =
        if (arguments.any { it.endsWith("check") }) {
            consumer(KotlinJvmPluginTest.ALWAYS_RUNS + ALWAYS_RUNS).succeeds(*arguments)
        } else {
            consumer(toleratedDeprecations = CONFIGURATION_DEPRECATION).succeeds(*arguments)
        }

    protected fun assertFails(message: String, vararg arguments: String): BuildResult = consumer().failsOnce(message, *arguments)

    protected fun consumer(
        alwaysRuns: Map<String, String> = emptyMap(),
        toleratedDeprecations: Map<String, String> = KOVER_DEPRECATIONS,
    ) = ConsumerBuild(projectDir, alwaysRuns = alwaysRuns, toleratedDeprecations = toleratedDeprecations)

    companion object {
        val ALWAYS_RUNS = mapOf(
            "koverVerify" to "Kover never marks it up to date.",
            "check" to "It depends on koverVerify.",
        )
        val CONFIGURATION_DEPRECATION = mapOf(
            "The Configuration.setVisible(boolean) method has been deprecated. " +
                "This is scheduled to be removed in Gradle 11." to "SCA-349",
        )
        val KOVER_DEPRECATIONS = CONFIGURATION_DEPRECATION +
            ("The Task.getAnt() method has been deprecated. This is scheduled to be removed in Gradle 10." to "SCA-349")
        private const val TESTED = 9
        const val MANY = 40
    }
}
