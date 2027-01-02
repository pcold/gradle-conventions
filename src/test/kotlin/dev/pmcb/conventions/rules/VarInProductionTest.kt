package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class VarInProductionTest {
    @Test
    fun reportsVarWhereverItCanBeDeclared() {
        val code =
            """
            var topLevel = 1

            class Probe(var constructed: Int) {
                lateinit var member: String

                fun run() {
                    var local = 3
                    var (left, right) = 1 to 2
                }
            }
            """.trimIndent()
        val message = "`var` in production code; use a `val`, or suppress this rule with a reason"
        assertEquals(List(5) { message }, messages(code))
    }

    @Test
    fun acceptsValAndPlainParameters() {
        val code =
            """
            class Probe(val constructed: Int, plain: Int) {
                val member = plain

                fun run() {
                    val (left, right) = 1 to 2
                }
            }
            """.trimIndent()
        assertEquals(emptyList<String>(), messages(code))
    }

    @Test
    fun honorsSuppressionOnDeclarationAndClass() {
        listOf(
            "@Suppress(\"VarInProduction\") // because it is a cursor\nvar cursor = 0",
            "@Suppress(\"VarInProduction\") // because it is state\nclass Probe {\n    var member = 2\n}",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    private fun messages(code: String): List<String> = VarInProduction(Config.empty).lint(code).map { it.message }
}
