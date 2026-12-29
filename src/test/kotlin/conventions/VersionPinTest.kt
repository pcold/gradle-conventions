package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class VersionPinTest {
    @TempDir
    lateinit var tempDir: Path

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
        git(other, "init")
        git(other, "config", "user.name", "dev")
        git(other, "config", "user.email", "dev@example.com")
        git(other, "add", "-A")
        git(other, "commit", "-m", "logic")
        git(other, "tag", "9.9.9")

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
        git(producer, "tag", "0.2.0")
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

    private fun producerCheckout(): Path {
        val producer = tempDir.resolve("producer")
        if (Files.isDirectory(producer.resolve(".git"))) {
            return producer
        }
        copyProducer(Path.of(System.getProperty("user.dir")), producer)
        git(producer, "init")
        git(producer, "config", "user.name", "dev")
        git(producer, "config", "user.email", "dev@example.com")
        git(producer, "add", "-A")
        git(producer, "commit", "-m", "producer")
        git(producer, "tag", "0.1.0")
        return producer
    }

    private fun clone(producer: Path, tag: String): Path {
        val checkout = tempDir.resolve("gradle-conventions")
        if (Files.exists(checkout)) {
            checkout.toFile().deleteRecursively()
        }
        git(tempDir, "clone", "--branch", tag, producer.toUri().toString(), checkout.toString())
        return checkout
    }

    private fun runner(consumer: Path) = GradleRunner.create()
        .withProjectDir(consumer.toFile())
        .withArguments("help")

    private fun copyProducer(from: Path, to: Path) {
        Files.walk(from).use { paths ->
            paths.forEach { path ->
                val relative = from.relativize(path)
                val first = relative.firstOrNull()?.toString().orEmpty()
                if (first == ".git" || first == ".gradle" || first == ".kotlin" || first == "build") {
                    return@forEach
                }
                val target = to.resolve(relative)
                if (Files.isDirectory(path)) {
                    target.createDirectories()
                } else {
                    target.parent.createDirectories()
                    Files.copy(path, target)
                }
            }
        }
    }

    private fun git(dir: Path, vararg args: String) {
        val emptyConfig = tempDir.resolve("empty-gitconfig")
        if (!Files.exists(emptyConfig)) {
            Files.createFile(emptyConfig)
        }
        val process = ProcessBuilder(
            listOf("git", "-c", "commit.gpgsign=false", "-c", "tag.gpgSign=false") + args,
        )
            .directory(dir.toFile())
            .apply {
                environment()["GIT_CONFIG_GLOBAL"] = emptyConfig.toAbsolutePath().toString()
                environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            }
            .inheritIO()
            .start()
        check(process.waitFor() == 0)
    }
}
