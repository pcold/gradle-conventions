package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
abstract class FrontendFixture {
    @TempDir
    lateinit var projectDir: Path

    protected val consumer by lazy { ConsumerBuild(projectDir, injectPlugins = true) }

    @BeforeEach
    fun writeConsumer() {
        write(
            "settings.gradle.kts",
            """
            pluginManagement { repositories { gradlePluginPortal() } }
            plugins { id("dev.pmcb.conventions.settings") }
            rootProject.name = "consumer"
            """.trimIndent(),
        )
        writeBuild()
        copyFrontend("ui")
    }

    protected fun copyFrontend(directory: String) {
        files.toFile().copyRecursively(projectDir.resolve(directory).toFile())
    }

    protected fun writeBuild(configuration: String = "", plugin: String = "base") = write(
        "build.gradle.kts",
        """
        plugins {
            `$plugin`
            id("dev.pmcb.conventions.frontend")
            alias(conventions.plugins.node.gradle)
        }
        """.trimIndent() + "\n$configuration\n",
    )

    protected fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    protected fun read(path: String): String = projectDir.resolve(path).readText()

    protected fun build(vararg arguments: String): BuildResult = consumer.succeedsOnce(*arguments)

    protected fun BuildResult.assertOutcome(task: String, expected: TaskOutcome) =
        assertEquals(expected, task(":$task")?.outcome, "$task\n$output")

    companion object {
        val files: Path = Path.of(FrontendFixture::class.java.getResource("/frontend")!!.toURI())
    }
}
