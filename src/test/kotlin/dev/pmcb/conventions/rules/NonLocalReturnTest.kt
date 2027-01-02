package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NonLocalReturnTest {
    @Test
    fun reportsReturnThatLeavesTheFunctionFromLambdaBody() {
        listOf(
            "items.forEach { if (it > 1) return it }",
            "items.forEach { item ->\n    println(item)\n    return item\n}",
            "items.forEach { outer -> items.forEach { if (it == outer) return it } }",
        ).forEach { assertEquals(listOf(MESSAGE), messages(it), it) }
    }

    @Test
    fun acceptsLambdaThatOnlyReturns() {
        listOf(
            "items.getOrElse(0) { return 1 }",
            "items.firstOrNull()?.let { found -> return found }",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun acceptsLabeledReturnsAndReturnsFromNestedFunctions() {
        listOf(
            "items.map { if (it > 1) return@map it else 0 }",
            "items.map named@{ if (it > 1) return@named it else 0 }",
            "items.map {\n    fun inner(): Int {\n        return it\n    }\n    inner()\n}",
            "items.map(fun(item: Int): Int {\n    return item\n})",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun honorsSuppression() {
        val body = "@Suppress(\"NonLocalReturn\")\nval found = items.map { if (it > 1) return it else 0 }"
        assertEquals(emptyList<String>(), messages(body))
    }

    private fun messages(body: String): List<String> =
        NonLocalReturn(Config.empty).lint("fun probe(items: List<Int>): Int {\n$body\n    return 0\n}").map { it.message }

    private companion object {
        const val MESSAGE =
            "this `return` leaves the enclosing function from inside a lambda; use `return@label`, or return outside the lambda"
    }
}
