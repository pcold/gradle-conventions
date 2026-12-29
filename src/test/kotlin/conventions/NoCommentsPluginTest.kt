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

class NoCommentsPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val projectDir: Path by lazy { tempDir.resolve("consumer").createDirectories() }

    @Test
    fun checkFailsWhenSourceHasCommentThenPassesWithBaseline() {
        writeFixture("// hidden\nfun answer(): Int = 42\n")
        projectDir.resolve("detekt-baseline.xml").writeText("<SmellBaseline/>\n")
        val failed = runner("check", "--configuration-cache").buildAndFail()
        assertTrue(failed.output.contains("NoComments: comment is not allowed."), failed.output)

        runner("noCommentsBaseline", "--configuration-cache").build()
        assertTrue(projectDir.resolve("no-comments-baseline.xml").toFile().exists())
        assertEquals("<SmellBaseline/>\n", projectDir.resolve("detekt-baseline.xml").toFile().readText())
        val passed = runner("check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, passed.task(":check")!!.outcome)

        val cleaned = runner("clean", "check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, cleaned.task(":check")!!.outcome)
    }

    private fun writeFixture(source: String) {
        val checkouts = ProducerCheckout(tempDir)
        val checkout = checkouts.clone(checkouts.tagged("0.1.0"), "0.1.0", tempDir.resolve("gradle-conventions"))
        projectDir.resolve("gradle.properties").writeText("conventions.version=0.1.0\n")
        projectDir.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement {
                includeBuild("$checkout")
                repositories {
                    gradlePluginPortal()
                    mavenCentral()
                }
            }
            rootProject.name = "sample"
            """.trimIndent() + "\n",
        )
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("jvm") version "2.4.21"
                id("conventions.no-comments")
            }
            repositories { mavenCentral() }
            """.trimIndent() + "\n",
        )
        val src = projectDir.resolve("src/main/kotlin").createDirectories()
        src.resolve("Sample.kt").writeText(source)
    }

    private fun runner(vararg args: String) =
        GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withArguments(*args, "--stacktrace")
}
