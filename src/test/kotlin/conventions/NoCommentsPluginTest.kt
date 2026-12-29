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

class NoCommentsPluginTest {
    @TempDir
    lateinit var projectDir: Path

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

    @Test
    fun fixReportsTodosThenDeletesCommentsAndEmptiesTheBaseline() {
        val original = "// SPDX-License-Identifier: MIT\r\n\r\n// TODO: use the real answer\r\nfun answer(): Int = 42 // hidden\r\n" +
            "// ktlint-disable standard:filename -- TODO rename\r\n"
        writeFixture(original)
        val source = projectDir.resolve("src/main/kotlin/Sample.kt")
        val clean = source.resolveSibling("Clean.kt").apply { writeText("// hidden") }
        val baseline = projectDir.resolve("no-comments-baseline.xml")
        val reports = projectDir.resolve("build/reports/no-comments")
        runner("noCommentsBaseline", "--configuration-cache").build()
        val recorded = baseline.readText()
        assertTrue(recorded.contains("<ID>"), recorded)

        val preview = runner("noCommentsFix", "--preview", "--configuration-cache").build()
        assertTrue(preview.output.contains("NoComments: comment is not allowed."), preview.output)
        assertEquals(original, source.readText())
        assertEquals(recorded, baseline.readText())
        assertTodoReported(reports.resolve("todos-preview.md").readText())

        runner("noCommentsFix", "--configuration-cache").build()
        val fixed = "// SPDX-License-Identifier: MIT\r\n\r\nfun answer(): Int = 42\r\n" +
            "// ktlint-disable standard:filename -- TODO rename\r\n"
        assertEquals(fixed, source.readText())
        assertEquals("", clean.readText())
        val emptied = baseline.readText()
        assertTrue(!emptied.contains("<ID>"), emptied)
        val report = reports.resolve("todos-1.md")
        val reported = report.readText()
        assertTodoReported(reported)

        val second = runner("noCommentsFix", "check", "--configuration-cache").build()
        assertEquals(TaskOutcome.SUCCESS, second.task(":check")!!.outcome)
        assertEquals(listOf(fixed, "", emptied, reported), listOf(source, clean, baseline, report).map { it.readText() })

        source.writeText(fixed + "\n// Works around a slow start\n")
        runner("noCommentsFix", "--configuration-cache").build()
        assertEquals(reported, report.readText())
        assertTrue(reports.resolve("todos-2.md").readText().contains("src/main/kotlin/Sample.kt:6:1"))
        runner("noCommentsFix", "--preview", "--configuration-cache").build()
        assertTrue(Files.notExists(reports.resolve("todos-preview.md")))
        val order = runner("compileKotlin", "noCommentsFix", "--dry-run").build().output
        assertTrue(order.indexOf(":noCommentsFix SKIPPED") in 0 until order.indexOf(":compileKotlin SKIPPED"), order)
    }

    private fun assertTodoReported(report: String) {
        assertTrue(report.contains("src/main/kotlin/Sample.kt:3:1"), report)
        assertTrue(report.contains("// TODO: use the real answer"), report)
    }

    private fun writeFixture(source: String) {
        val producer = taggedProducer()
        projectDir.resolve("gradle.properties").writeText("conventions.version=0.1.0\n")
        projectDir.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement {
                includeBuild("$producer")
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
                id("conventions.no-comments") version "0.1.0"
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

    private fun taggedProducer(): Path {
        val producer = projectDir.resolve("gradle-conventions")
        copyProducer(Path.of(System.getProperty("user.dir")), producer)
        git(producer, "init")
        git(producer, "config", "user.name", "dev")
        git(producer, "config", "user.email", "dev@example.com")
        git(producer, "add", "-A")
        git(producer, "commit", "-m", "producer")
        git(producer, "tag", "0.1.0")
        return producer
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
        val emptyConfig = projectDir.resolve("empty-gitconfig")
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
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val error = process.errorStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output + error }
    }
}
