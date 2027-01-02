package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ElseIfChainTest {
    @Test
    fun acceptsTwoBranches() {
        assertEquals(emptyList<String>(), messages("if (x == 1) a() else b()"))
        assertEquals(emptyList<String>(), messages("if (x == 1) a() else if (x == 2) b()"))
    }

    @Test
    fun reportsLongerChainsOnceHoweverTheyEnd() {
        mapOf(
            "if (x == 1) a() else if (x == 2) b() else c()" to 3,
            "if (x == 1) a() else if (x == 2) b() else if (x == 3) c()" to 3,
            "if (x == 1) a() else if (x == 2) b() else if (x == 3) c() else d()" to 4,
        ).forEach { (code, branches) ->
            assertEquals(listOf("an if / else if chain of $branches branches; use `when`"), messages(code), code)
        }
    }

    @Test
    fun countsAnIfNestedInABlockAsItsOwnChain() {
        assertEquals(emptyList<String>(), messages("if (x == 1) a() else {\n    if (x == 2) b() else c()\n}"))
        assertEquals(1, messages("if (x == 1) {\n    if (x == 2) a() else if (x == 3) b() else c()\n} else d()").size)
    }

    @Test
    fun acceptsWhen() {
        assertEquals(emptyList<String>(), messages("when (x) {\n    1 -> a()\n    2 -> b()\n    else -> c()\n}"))
    }

    @Test
    fun honorsMaxBranches() {
        val code = "if (x == 1) a() else if (x == 2) b() else c()"
        assertEquals(emptyList<String>(), messages(code, TestConfig("maxBranches" to 3)))
        assertEquals(1, messages("if (x == 1) a() else b()", TestConfig("maxBranches" to 1)).size)
    }

    private fun messages(body: String, config: Config = Config.empty): List<String> =
        ElseIfChain(config).lint("fun probe(x: Int) {\n$body\n}").map { it.message }
}
