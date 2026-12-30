package conventions

import conventions.harness.Consumer
import conventions.harness.ConsumerBuild
import conventions.harness.PluginUnderTest
import conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class NoCommentsPluginTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun checkFailsWhenSourceHasCommentThenPassesWithBaseline() {
        val consumer = consumer()
        val detektBaseline = consumer.projectDir.resolve("detekt-baseline.xml")
        detektBaseline.writeText("<SmellBaseline/>\n")
        consumer.append("// hidden")
        consumer.build.fails("NoComments: comment is not allowed.", "check")

        consumer.build.succeeds("noCommentsBaseline")
        assertTrue(consumer.projectDir.resolve("no-comments-baseline.xml").exists())
        assertEquals("<SmellBaseline/>\n", detektBaseline.readText())
        val passed = consumer.build.succeeds("check")
        assertEquals(TaskOutcome.SUCCESS, passed.task(":noComments")!!.outcome)

        val cleaned = consumer.build.succeedsFromClean("check")
        assertEquals(TaskOutcome.SUCCESS, cleaned.task(":generateNoCommentsConfig")!!.outcome)
    }

    @Test
    fun checkUsesABaselineCreatedInTheSameBuild() {
        val consumer = consumer()
        consumer.append("// hidden")
        consumer.build.succeeds("check", "noCommentsBaseline")
    }

    @Test
    fun checkFailsAfterTheBaselineIsRemoved() {
        val consumer = consumer()
        consumer.append("// hidden")
        consumer.build.succeeds("check", "noCommentsBaseline")
        consumer.projectDir.resolve("no-comments-baseline.xml").toFile().delete()
        consumer.build.fails("NoComments: comment is not allowed.", "check")
    }

    @Test
    fun fixReportsTodosThenDeletesCommentsAndEmptiesTheBaseline() {
        val original = "// SPDX-License-Identifier: MIT\r\n\r\n// TODO: use the real answer\r\nfun answer(): Int = 42 // hidden\r\n" +
            "// ktlint-disable standard:filename -- TODO rename\r\n"
        val consumer = consumer()
        val projectDir = consumer.projectDir
        val build = fixing(consumer)
        val source = projectDir.resolve("src/main/kotlin/Sample.kt").apply { writeText(original) }
        val clean = source.resolveSibling("Clean.kt").apply { writeText("// hidden") }
        val baseline = projectDir.resolve("no-comments-baseline.xml")
        val reports = projectDir.resolve("build/reports/no-comments")
        consumer.build.succeeds("noCommentsBaseline")
        val recorded = baseline.readText()
        assertTrue(recorded.contains("<ID>"), recorded)

        val preview = build.succeeds("noCommentsFix", "--preview")
        assertTrue(preview.output.contains("NoComments: comment is not allowed."), preview.output)
        assertEquals(original, source.readText())
        assertEquals(recorded, baseline.readText())
        assertTodoReported(reports.resolve("todos-preview.md").readText())

        build.succeeds("noCommentsFix")
        val fixed = "// SPDX-License-Identifier: MIT\r\n\r\nfun answer(): Int = 42\r\n" +
            "// ktlint-disable standard:filename -- TODO rename\r\n"
        assertEquals(fixed, source.readText())
        assertEquals("", clean.readText())
        val emptied = baseline.readText()
        assertTrue(!emptied.contains("<ID>"), emptied)
        val report = reports.resolve("todos-1.md")
        val reported = report.readText()
        assertTodoReported(reported)

        val second = build.succeeds("noCommentsFix", "check")
        assertEquals(TaskOutcome.SUCCESS, second.task(":check")!!.outcome)
        assertEquals(listOf(fixed, "", emptied, reported), listOf(source, clean, baseline, report).map { it.readText() })

        source.writeText(fixed + "\n// Works around a slow start\n")
        build.succeeds("noCommentsFix")
        assertEquals(reported, report.readText())
        assertTrue(reports.resolve("todos-2.md").readText().contains("src/main/kotlin/Sample.kt:6:1"))
        build.succeeds("noCommentsFix", "--preview")
        assertTrue(Files.notExists(reports.resolve("todos-preview.md")))
        val order = consumer.build.succeeds("compileKotlin", "noCommentsFix", "--dry-run").output
        assertTrue(order.indexOf(":noCommentsFix SKIPPED") in 0 until order.indexOf(":compileKotlin SKIPPED"), order)
    }

    @Test
    fun fixDeletesExactlyTheCommentsTheRuleReports() {
        val ids = listOf("NoComments", "ForbiddenSuppress", "all", "ALL", "NoComments:ForbiddenSuppress", "detekt:NoComments", "detekt.all")
        val label = Regex("""\bc\d+\b""")
        var next = 0
        fun comment() = "c${next++}"
        val fixtures = mutableMapOf<String, String>()
        val suppressed = ids.flatMapIndexed { index, id ->
            val start = next
            fixtures["File$index.kt"] = "@file:Suppress(\"$id\")\n\nval file$index = 1 // ${comment()}\n"
            fixtures["Declarations$index.kt"] = listOf("Suppress", "SuppressWarnings").joinToString("\n") { annotation ->
                """
                /** ${comment()} */
                @$annotation("$id")
                class $annotation$index {
                    // ${comment()}
                    fun f() { /* ${comment()} */ }

                    @$annotation("$id") // ${comment()}
                    val a = 1 // TODO: ${comment()}
                }

                @$annotation("$id") fun f$annotation$index() { // ${comment()}
                }
                """.trimIndent() + "\n"
            }
            (start until next).map { "c$it" }
        }
        val kept = List(6) { comment() }
        fixtures["Allowed.kt"] = """
            // Copyright 2026 Example ${kept[0]}

            @Suppress("NoComments") // -- ${kept[1]}
            val a = 1 // ${comment()}

            @Suppress("all")
            // because ${kept[2]}
            val b = 1

            // ktlint-disable standard:filename -- ${kept[3]}
            // detekt:disable NoComments -- ${kept[4]}
            // detekt:disable NoComments ${comment()}
            val c = "// ${comment()}"
        """.trimIndent() + "\n"
        fixtures["generated/Generated.kt"] = "// ${kept[5]}\nval generated = 1\n"
        val consumer = consumer()
        val build = fixing(consumer)
        val sources = consumer.projectDir.resolve("src/main/kotlin")
        fixtures.forEach { (name, text) -> sources.resolve(name).apply { parent.createDirectories() }.writeText(text) }

        val output = build.fails("NoComments: comment is not allowed.", "noComments").output
        val reported = Regex("""(?m)^e: .*/src/main/kotlin/(\S+\.kt):(\d+):(\d+) NoComments: """).findAll(output).map { match ->
            val (name, line, column) = match.destructured
            label.find(fixtures.getValue(name).lines()[line.toInt() - 1], column.toInt() - 1)!!.value
        }.toList()
        build.succeeds("noCommentsFix")
        val deleted = fixtures.flatMap { (name, text) ->
            val left = label.findAll(sources.resolve(name).readText()).map { it.value }.toSet()
            label.findAll(text).map { it.value }.filterNot(left::contains)
        }

        assertEquals(reported.sorted(), deleted.sorted())
        assertEquals(emptyList<String>(), suppressed - deleted.toSet())
        assertEquals(emptyList<String>(), kept.filter(deleted::contains))
        assertEquals(suppressed.size + 2, deleted.size)
        consumer.build.succeeds("noComments")
    }

    private fun assertTodoReported(report: String) {
        assertTrue(report.contains("src/main/kotlin/Sample.kt:3:1"), report)
        assertTrue(report.contains("// TODO: use the real answer"), report)
    }

    private fun fixing(consumer: Consumer) = ConsumerBuild(
        consumer.projectDir,
        alwaysRuns = mapOf("noCommentsFix" to "It rewrites the sources it reads."),
    )

    private fun consumer() = Consumer(
        tempDir.resolve("consumer"),
        PluginUnderTest("conventions.no-comments"),
    )
}
