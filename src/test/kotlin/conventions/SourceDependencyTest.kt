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
        git(producer, "add", "-A")
        git(producer, "-c", "user.email=dev@example.com", "-c", "user.name=dev", "commit", "-m", "producer")
        git(producer, "tag", "0.1.0")

        val consumer = tempDir.resolve("consumer").createDirectories()
        consumer.resolve("settings.gradle.kts").writeText(
            """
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
        val process = ProcessBuilder(listOf("git") + args)
            .directory(dir.toFile())
            .inheritIO()
            .start()
        check(process.waitFor() == 0)
    }
}
