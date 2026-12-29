package conventions

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class SourceDependencyTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun appliesTaggedPluginFromGit() {
        val producer = tempDir.resolve("producer")
        copyProducer(Path.of(System.getProperty("user.dir")), producer)
        git(producer, "init")
        git(producer, "config", "user.name", "dev")
        git(producer, "config", "user.email", "dev@example.com")
        git(producer, "add", "-A")
        git(producer, "commit", "-m", "producer")
        git(producer, "tag", "0.1.0")

        val consumer = tempDir.resolve("consumer").createDirectories()
        consumer.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement {
                repositories {
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositories {
                    mavenCentral()
                }
            }
            sourceControl {
                gitRepository(uri("${producer.toUri()}")) {
                    producesModule("conventions:gradle-conventions")
                }
            }
            rootProject.name = "consumer"
            """.trimIndent() + "\n",
        )
        consumer.resolve("build.gradle.kts").writeText(
            """
            buildscript {
                repositories {
                    mavenCentral()
                }
                dependencies {
                    classpath("conventions:gradle-conventions:0.1.0")
                }
            }
            apply(plugin = "conventions.placeholder")
            """.trimIndent() + "\n",
        )

        val result = GradleRunner.create()
            .withProjectDir(consumer.toFile())
            .withArguments("help")
            .build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":help")!!.outcome)
    }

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
