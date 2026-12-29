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
import kotlin.io.path.readText
import kotlin.io.path.writeText

class ReadmeSnippetTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun readmeSnippetAppliesPluginFromPinnedCheckout() {
        val producer = taggedProducer("0.1.0")
        val readme = Path.of(System.getProperty("user.dir"), "README.md").readText()
        val snippets = kotlinSnippets(readme)
        assertEquals(2, snippets.size)

        val consumer = tempDir.resolve("consumer").createDirectories()
        consumer.resolve("gradle.properties").writeText(propertiesSnippet(readme))
        consumer.resolve("settings.gradle.kts").writeText(snippets[0])
        consumer.resolve("build.gradle.kts").writeText(snippets[1])

        val checkout = consumer.resolve(includeBuildPath(snippets[0])).normalize()
        checkout.parent.createDirectories()
        git(tempDir, "clone", "--branch", cloneBranch(readme), producer.toUri().toString(), checkout.toString())

        val result = GradleRunner.create()
            .withProjectDir(consumer.toFile())
            .withArguments("help", "--configuration-cache")
            .build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":help")!!.outcome)
        val reused = GradleRunner.create()
            .withProjectDir(consumer.toFile())
            .withArguments("help", "--configuration-cache")
            .build()
        assertEquals(TaskOutcome.SUCCESS, reused.task(":help")!!.outcome)
        assertTrue(reused.output.contains("Configuration cache entry reused."))
    }

    @Test
    fun readmeSnippetFailsWhenCheckoutTagDiffersFromDeclaredVersion() {
        val producer = taggedProducer("0.1.0")
        producer.resolve("README.md").writeText("changed\n")
        git(producer, "add", "-A")
        git(producer, "commit", "-m", "later")
        git(producer, "tag", "0.2.0")

        val readme = Path.of(System.getProperty("user.dir"), "README.md").readText()
        val snippets = kotlinSnippets(readme)
        assertEquals(2, snippets.size)

        val consumer = tempDir.resolve("consumer").createDirectories()
        consumer.resolve("gradle.properties").writeText(propertiesSnippet(readme))
        consumer.resolve("settings.gradle.kts").writeText(snippets[0])
        consumer.resolve("build.gradle.kts").writeText(snippets[1])

        val checkout = consumer.resolve(includeBuildPath(snippets[0])).normalize()
        checkout.parent.createDirectories()
        git(tempDir, "clone", "--branch", "0.2.0", producer.toUri().toString(), checkout.toString())

        val result = GradleRunner.create()
            .withProjectDir(consumer.toFile())
            .withArguments("help")
            .buildAndFail()
        assertTrue(result.output.contains("gradle-conventions checkout is at tag 0.2.0 but the build requests 0.1.0."))
    }

    private fun taggedProducer(tag: String): Path {
        val producer = tempDir.resolve("producer")
        copyProducer(Path.of(System.getProperty("user.dir")), producer)
        git(producer, "init")
        git(producer, "config", "user.name", "dev")
        git(producer, "config", "user.email", "dev@example.com")
        git(producer, "add", "-A")
        git(producer, "commit", "-m", "producer")
        git(producer, "tag", tag)
        return producer
    }

    private fun kotlinSnippets(readme: String): List<String> = fenced(readme, "kotlin")

    private fun propertiesSnippet(readme: String): String {
        val snippets = fenced(readme, "properties")
        check(snippets.size == 1)
        return snippets[0]
    }

    private fun cloneBranch(readme: String): String {
        val snippets = fenced(readme, "sh")
        check(snippets.size == 1)
        val match = Regex("""--branch\s+(\S+)""").find(snippets[0])
        check(match != null)
        return match.groupValues[1]
    }

    private fun fenced(readme: String, language: String): List<String> {
        val pattern = Regex("```$language\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
        return pattern.findAll(readme).map { it.groupValues[1] }.toList()
    }

    private fun includeBuildPath(settingsSnippet: String): String {
        val match = Regex("""includeBuild\("([^"]+)"\)""").find(settingsSnippet)
        check(match != null)
        return match.groupValues[1]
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
