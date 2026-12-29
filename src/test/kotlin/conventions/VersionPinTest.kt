package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

class VersionPinTest {
    @TempDir
    lateinit var tempDir: Path

    private val checkouts by lazy { ProducerCheckout(tempDir) }

    @Test
    fun appliesWhenRootDeclaresVersionAndSubprojectAppliesPlugin() {
        val checkout = taggedCheckout()
        val consumer = tempDir.resolve("consumer").createDirectories()
        consumer.resolve("gradle.properties").writeText("conventions.version=0.1.0\n")
        consumer.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement {
                includeBuild("${checkout.toAbsolutePath()}")
            }
            include("app")
            """.trimIndent() + "\n",
        )
        consumer.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.placeholder") version "0.1.0" apply false
            }
            """.trimIndent() + "\n",
        )
        consumer.resolve("app").createDirectories().resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.placeholder")
            }
            """.trimIndent() + "\n",
        )
        val result = GradleRunner.create()
            .withProjectDir(consumer.toFile())
            .withArguments(":app:help")
            .build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":app:help")!!.outcome)
    }

    @Test
    fun appliesWhenAnotherIncludedBuildLooksLikeConventions() {
        val checkout = taggedCheckout()
        val other = tempDir.resolve("build-logic").createDirectories()
        other.resolve("settings.gradle.kts").writeText("rootProject.name = \"build-logic\"\n")
        other.resolve("build.gradle.kts").writeText("plugins { `kotlin-dsl` }\n")
        other.resolve("src/main/kotlin/conventions").createDirectories()
            .resolve("Dummy.kt")
            .writeText("package conventions\n")
        checkouts.commitAndTag(other, "9.9.9")

        val consumer = consumerFor(checkout, "0.1.0")
        consumer.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement {
                includeBuild("${other.toAbsolutePath()}")
                includeBuild("${checkout.toAbsolutePath()}")
            }
            """.trimIndent() + "\n",
        )
        val result = runner(consumer).build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":help")!!.outcome)
    }

    @Test
    fun appliesWhenHeadHasEveryRequestedTag() {
        val producer = producerCheckout()
        checkouts.git(producer, "tag", "0.2.0")
        val checkout = clone(producer, "0.1.0")
        val consumer = consumerFor(checkout, "0.2.0")
        val result = runner(consumer).build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":help")!!.outcome)
    }

    @Test
    fun failsWhenCheckoutHasUncommittedSourceChanges() {
        val checkout = taggedCheckout()
        checkout.resolve("src/main/kotlin/conventions/PlaceholderPlugin.kt").writeText(
            checkout.resolve("src/main/kotlin/conventions/PlaceholderPlugin.kt").toFile().readText() + "\n",
        )
        val consumer = consumerFor(checkout, "0.1.0")
        val result = runner(consumer).buildAndFail()
        assertTrue(result.output.contains("gradle-conventions checkout has uncommitted changes."))
    }

    @Test
    fun failsWhenOnlySettingsPluginIsAppliedFromAnotherTag() {
        val consumer = consumerFor(taggedCheckout(), "0.2.0")
        val settings = consumer.resolve("settings.gradle.kts")
        settings.writeText(settings.readText() + "plugins { id(\"conventions.settings\") }\n")
        consumer.resolve("build.gradle.kts").writeText("")
        val result = runner(consumer).buildAndFail()
        assertTrue(result.output.contains("gradle-conventions checkout is at tag 0.1.0 but the build requests 0.2.0."))
    }

    private fun consumerFor(checkout: Path, version: String): Path {
        val consumer = tempDir.resolve("consumer").createDirectories()
        consumer.resolve("gradle.properties").writeText("conventions.version=$version\n")
        consumer.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement {
                includeBuild("${checkout.toAbsolutePath()}")
            }
            """.trimIndent() + "\n",
        )
        consumer.resolve("build.gradle.kts").writeText(
            """
            plugins {
                id("conventions.placeholder") version "$version"
            }
            """.trimIndent() + "\n",
        )
        return consumer
    }

    private fun taggedCheckout(): Path = clone(producerCheckout(), "0.1.0")

    private fun producerCheckout(): Path = checkouts.tagged("0.1.0")

    private fun clone(producer: Path, tag: String): Path =
        checkouts.clone(producer, tag, tempDir.resolve("gradle-conventions"))

    private fun runner(consumer: Path) = GradleRunner.create()
        .withProjectDir(consumer.toFile())
        .withArguments("help")
}
