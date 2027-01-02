package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.appendText
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class NamespaceTest {
    @TempDir
    lateinit var tempDir: Path

    private val producer by lazy { ProducerCheckout(tempDir).tagged("0.1.0") }

    @Test
    fun failsCheckForEveryMainPackageOutsideTheNamespace() {
        write("src/main/kotlin/Unnamed.kt", "class Unnamed\n")
        write("src/main/kotlin/dev/pmcb/conventions/Moved.kt", "@file:Suppress(\"unused\")\n\npackage `conventions`.`object`\n\nclass Moved\n")
        write("src/main/java/conventions/legacy/Legacy.java", "package conventions.legacy;\n\nclass Legacy {}\n")
        write("src/result/kotlin/Sibling.kt", "package dev.pmcbx.result\n\nclass Sibling\n")
        write("src/ktor/kotlin/Ktor.kt", "package conventions.ktor\n\nclass Ktor\n")
        write("src/kotestConfig/kotlin/Kotest.kt", "package conventions.kotest\n\nclass Kotest\n")
        write("src/jooqGenerator/kotlin/Generator.kt", "package conventions.jooq\n\nclass Generator\n")
        write("jooq-transactor/src/main/kotlin/Transactor.kt", "package conventions.transactor\n\ninternal class Transactor\n")
        write("src/test/kotlin/Fixture.kt", "package conventions.fixture\n\nclass Fixture\n")
        val output = gradle().failsOnce("The package '' is outside dev.pmcb.", "check", "-x", "test").output
        val expected = setOf(
            "",
            "conventions.jooq",
            "conventions.kotest",
            "conventions.ktor",
            "conventions.legacy",
            "conventions.object",
            "conventions.transactor",
            "dev.pmcbx.result",
        )
        assertEquals(expected, reported("package", output), output)
    }

    @Test
    fun failsForEveryPluginIdOutsideTheNamespace() {
        write("src/main/plugins/conventions.placeholder.properties", PLACEHOLDER)
        write("src/main/plugins/dev.pmcbx.placeholder.properties", PLACEHOLDER)
        registerPlugin("id = \"conventions.direct\"")
        val output = gradle().failsOnce("The plugin id 'conventions.direct' is outside dev.pmcb.", "checkNamespace").output
        assertEquals(setOf("conventions.direct", "conventions.placeholder", "dev.pmcbx.placeholder"), reported("plugin id", output), output)
    }

    @Test
    fun failsForPluginWhoseIdDefaultsToItsRegistrationName() {
        registerPlugin("")
        gradle().failsOnce("The plugin id 'direct' is outside dev.pmcb.", "checkNamespace")
    }

    @Test
    fun passesForTheRootPackageAndAnyIdBelowTheNamespace() {
        write("src/main/kotlin/Root.kt", "package dev.pmcb\n\nclass Root\n")
        write("src/main/plugins/dev.pmcb.sample.properties", PLACEHOLDER)
        val alwaysCompiles = mapOf("checkKotlinCompilerVersion" to "The Kotlin plugin never marks it up to date.")
        val result = gradle(alwaysCompiles).succeeds("checkNamespace")
        assertEquals(TaskOutcome.SUCCESS, result.task(":checkNamespace")!!.outcome)
    }

    private fun registerPlugin(id: String) {
        producer.resolve("build.gradle.kts").appendText(
            "\ngradlePlugin.plugins.register(\"direct\") {\n    $id\n    implementationClass = \"dev.pmcb.conventions.PlaceholderPlugin\"\n}\n",
        )
    }

    private fun reported(kind: String, output: String): Set<String> =
        Regex("The $kind '(.*)' is outside dev\\.pmcb\\.").findAll(output).map { it.groupValues[1] }.toSet()

    private fun write(path: String, text: String) = producer.resolve(path).createParentDirectories().writeText(text)

    private fun gradle(alwaysRuns: Map<String, String> = emptyMap()) = ConsumerBuild(producer, alwaysRuns = alwaysRuns, buildCache = true)

    private companion object {
        const val PLACEHOLDER = "implementationClass=dev.pmcb.conventions.PlaceholderPlugin\n"
    }
}
