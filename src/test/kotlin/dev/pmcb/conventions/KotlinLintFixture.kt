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
abstract class KotlinLintFixture {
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
            }

            plugins {
                id("dev.pmcb.conventions.settings")
                id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
            }

            dependencyResolutionManagement { repositories { mavenCentral() } }

            listOf("a", "b").filter { file(it).exists() }.forEach { include(it) }
            """.trimIndent() + "\n",
        )
        writeModule()
        write("src/main/kotlin/sample/Sample.kt", kotlinClass("Sample", "internal val value: Int = 1"))
    }

    protected fun findings(result: BuildResult): Set<Pair<String, String>> {
        val rules = "CaughtExceptionLogging|ForbiddenSuppress/Waiver|MoneyAsBinaryFloat|ThrowingCast|TypeEncodedName|VarInProduction"
        return Regex("""(\w+)\.kt:\d+:\d+ .*\[($rules)]""")
            .findAll(result.output).map { it.groupValues[1] to it.groupValues[2] }.toSet()
    }

    protected fun writeModules() {
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm) apply false
                alias(conventions.plugins.detekt) apply false
                alias(conventions.plugins.ktlint) apply false
            }
            """.trimIndent() + "\n",
        )
        listOf("a", "b").forEach {
            writeModule("", it)
            write("$it/src/main/kotlin/sample/Sample.kt", kotlinClass("Sample", "val value: Int = 1"))
        }
    }

    protected fun writeModule(
        configuration: String = "",
        directory: String = "",
        plugins: String = "",
        kotlinConvention: String = "id(\"dev.pmcb.conventions.kotlin-jvm\")",
    ) {
        val external = listOf("kotlin.jvm", "detekt", "ktlint").filter { directory.isEmpty() }.map { "alias(conventions.plugins.$it)" }
        val lines = external + listOf(kotlinConvention, "id(\"dev.pmcb.conventions.kotlin-lint\")", plugins).filter { it.isNotEmpty() }
        val block = lines.joinToString("\n", "plugins {\n", "\n}\n") { "    $it" }
        val body = configuration.trimIndent().trim()
        write("$directory/build.gradle.kts".removePrefix("/"), if (body.isEmpty()) block else "$block\n$body\n")
    }

    protected fun kotlinClass(name: String, member: String): String = "package sample\n\nclass $name {\n    $member\n}\n"

    protected fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    protected fun build(vararg arguments: String, alwaysRuns: Map<String, String> = alwaysRuns(arguments)): BuildResult =
        consumer(alwaysRuns).succeeds(*arguments)

    protected fun alwaysRuns(arguments: Array<out String>): Map<String, String> {
        if ("--dry-run" in arguments) return emptyMap()
        val lints = "check" in arguments || "test" in arguments || arguments.any { "ktlint" in it }
        return (if (lints) editorConfigCheck else emptyMap()) +
            if ("check" in arguments) KotlinJvmPluginTest.ALWAYS_RUNS else emptyMap()
    }

    protected fun buildAndFail(message: String, vararg arguments: String): BuildResult = consumer().failsOnce(message, *arguments)

    protected fun consumer(alwaysRuns: Map<String, String> = emptyMap()) =
        ConsumerBuild(projectDir, alwaysRuns = alwaysRuns)

    protected companion object {
        val editorConfigCheck = mapOf("checkEditorConfig" to "It reads .editorconfig files that Gradle does not track.")

        val violations = mapOf(
            "ApplyOnDataClass" to "fun sample(row: Row): Row = row.apply { println(id) }",
            "ChainDepth" to "fun sample(row: Row?): Int? = row?.next?.next?.next?.id",
            "ElseIfChain" to "fun sample(id: Int): Int = if (id == 1) 2 else if (id == 2) 3 else 4",
            "FullyQualifiedReference" to "fun sample(): java.util.UUID = java.util.UUID.randomUUID()",
            "ListIndexing" to "fun sample(ids: List<Int>): Int = ids[0]",
            "NonLocalReturn" to "fun sample(ids: List<Int>): List<Int> = ids.map { if (it > 1) return emptyList() else it }",
            "PositionalBoolean" to "fun sample(on: Boolean): Boolean = on && sample(false)",
            "ThrowingCast" to "fun sample(id: Any): Int = id as Int",
            "TypeEncodedName" to "fun sample(idList: List<Int>): Int = idList.size",
        )
    }
}
