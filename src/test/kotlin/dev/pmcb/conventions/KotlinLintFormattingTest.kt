package dev.pmcb.conventions

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.readText

class KotlinLintFormattingTest : KotlinLintFixture() {
    @Test
    fun formatsAfterNoCommentsFix() {
        writeModule(plugins = "id(\"dev.pmcb.conventions.no-comments\")")
        val plan = build("ktlintCheck", "ktlintFormat", "noCommentsFix", "--dry-run").output
        val fix = plan.indexOf(":noCommentsFix SKIPPED")
        listOf("Check", "Format").forEach {
            assertTrue(fix in 0 until plan.indexOf(":runKtlint${it}OverMainSourceSet SKIPPED"), plan)
        }
    }

    @Test
    fun rejectsConflictingEditorConfig() {
        write(".editorconfig", "root = true\n\n[*]\nmax_line_length = 80\n\n[*.{kt,kts}]\nmax_line_length = 120\nindent_size = unset\n")
        build("ktlintCheck")
        write("src/main/kotlin/.editorconfig", "[*.kt]\nktlint_standard_no-unit-return = disabled\n")
        listOf("ktlintCheck", "ktlintFormat").forEach {
            val conflict = buildAndFail("ktlint_standard_no-unit-return is disabled instead of enabled for ", it).output
            assertFalse(conflict.contains("max_line_length"), conflict)
        }
        writeModule("kotlinLint { formattingOverrides.put(\"ktlint_standard_no-unit-return\", \"disabled\") }\n")
        build("ktlintCheck")
    }

    @Test
    fun appliesFormattingOverridesWithoutEditorConfig() {
        write(
            "src/main/kotlin/sample/Styles.kt",
            """
            package sample

            import java.io.File

            class Styles {
                fun unit(): Unit {
                    println()
                }

                fun value(): Int {
                    return 1
                }
            }
            """.trimIndent() + "\n",
        )
        val rules = listOf("no-unused-imports", "no-unit-return", "function-expression-body")
        val messages = listOf("Unused import", "Unnecessary \"Unit\" return type", "Function body should be replaced with body expression")
        val failed = buildAndFail(messages.first(), "ktlintCheck").output
        messages.forEach { assertTrue(failed.contains(it), failed) }
        val overrides = rules.joinToString("\n") { "    formattingOverrides.put(\"ktlint_standard_$it\", \"disabled\")" }
        writeModule("kotlinLint {\n$overrides\n}\n")
        build("ktlintCheck")
    }

    @Test
    fun formatsSharedDirectoryBeforeAnyModuleReadsIt() {
        writeModules()
        write("shared/sample/Shared.kt", "package sample\n\nclass Shared {\n    val  value: Int = 1\n}\n")
        listOf("a", "b").forEach { writeModule("kotlinLint { additionalSources(\"main\").from(\"../shared\") }\n", it) }
        val arguments = arrayOf(":b:ktlintCheck", ":b:detekt", ":a:ktlintCheck", ":b:ktlintFormat", ":a:ktlintFormat", "--parallel")
        val result = consumer().succeedsFromClean(*arguments)
        val order = result.tasks.map { it.path }
        val format = "runKtlintFormatOverMainSourceSet"
        val lastFormat = order.indexOf(":b:$format")
        assertTrue(order.indexOf(":a:$format") in 0 until lastFormat, result.output)
        listOf(":a:runKtlintCheckOverMainSourceSet", ":b:runKtlintCheckOverMainSourceSet", ":b:detektMain").forEach {
            assertTrue(order.indexOf(it) > lastFormat, result.output)
        }
        assertTrue(projectDir.resolve("shared/sample/Shared.kt").readText().contains("val value"))
        build(*arguments)
    }
}
