package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import dev.pmcb.conventions.nocomments.NoComments
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WaiverTest {
    @Test
    fun reportsReasonlessSuppressionOfEitherSharedRuleSet() {
        listOf(
            "VarInProduction",
            "conventions",
            "conventions:VarInProduction",
            "dev.pmcb.conventions.MoneyAsBinaryFloat",
            "detekt:CaughtExceptionLogging",
            "detekt.conventions:VarInProduction",
            "Detekt:VarInProduction/strict",
            "ForbiddenSuppress/Waiver",
            "NoComments",
            "NoComments:ForbiddenSuppress",
            "all",
            "detekt:ALL",
        ).forEach { target ->
            listOf("@Suppress(\"$target\")\nval n = 1", "@file:Suppress(\"$target\")\n\nval n = 1", "@SuppressWarnings(\"$target\")\nval n = 1")
                .forEach { code -> assertTrue(messages(code).single().startsWith("the suppression of "), code) }
        }
    }

    @Test
    fun ignoresOtherSuppressions() {
        listOf("UNCHECKED_CAST", "MagicNumber", "detekt:MagicNumber", "style:MagicNumber", "ktlint:standard:no-wildcard-imports").forEach {
            assertEquals(emptyList<String>(), messages("@Suppress(\"$it\")\nval n = 1"), it)
        }
        assertEquals(emptyList<String>(), messages("@Deprecated(\"VarInProduction\")\nval n = 1"))
    }

    @Test
    fun agreesWithNoCommentsOnWhatStatesReason() {
        val accepted = listOf(
            "$SUPPRESS // because it is a cursor\nvar n = 1",
            "$SUPPRESS // -- it is a cursor\nvar n = 1",
            "$SUPPRESS /* — it is a cursor */\nvar n = 1",
            "$SUPPRESS\n// : it is a cursor\nvar n = 1",
            "class Probe {\n    $SUPPRESS // because it is a cursor\n    var n = 1\n}",
            "@file:Suppress(\"MagicNumber\", \"VarInProduction\") // because it is a script\n\nvar n = 1",
        )
        val rejected = listOf(
            "$SUPPRESS // it is a cursor\nvar n = 1",
            "$SUPPRESS // because\nvar n = 1",
            "$SUPPRESS // --\nvar n = 1",
            "$SUPPRESS\n\n// because it is a cursor\nvar n = 1",
            "// because it is a cursor\n$SUPPRESS\nvar n = 1",
            "$SUPPRESS var n = 1 // because it is a cursor",
            "@Suppress(\n    \"VarInProduction\",\n) // because it is a cursor\nvar n = 1",
        )
        accepted.forEach { assertEquals(0 to 0, messages(it).size to comments(it), it) }
        rejected.forEach { assertEquals(1 to 1, messages(it).size to comments(it), it) }
    }

    @Test
    fun rejectsUnknownRuleSet() {
        val failure = assertThrows(IllegalArgumentException::class.java) { messages("val n = 1", "stlye") }
        assertTrue(failure.message!!.startsWith("Waiver found no rule set `stlye` from additionalRuleSetIds"), failure.message)
    }

    private fun messages(code: String, vararg ruleSetIds: String): List<String> =
        Waiver(TestConfig("additionalRuleSetIds" to ruleSetIds.toList())).lint(code).map { it.message }

    private fun comments(code: String): Int = NoComments(TestConfig("autoCorrect" to false)).lint(code).size

    private companion object {
        const val SUPPRESS = "@Suppress(\"VarInProduction\")"
    }
}
