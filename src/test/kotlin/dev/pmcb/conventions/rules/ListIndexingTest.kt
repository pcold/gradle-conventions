package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ListIndexingTest {
    @Test
    fun reportsEveryKindOfList() {
        val message = "`items[0]` throws outside the bounds of the list; use getOrNull or check the bounds, " +
            "or suppress it with a reason where the size is proven"
        assertEquals(listOf(message), messages("fun probe(items: List<Int>) = items[0]"))
        assertEquals(listOf(message), messages("fun probe(items: MutableList<Int>) {\n    items[0] = 1\n}"))
        assertEquals(1, messages("fun probe(items: MutableList<Int>) = items[0]").size)
        assertEquals(1, messages("fun probe() = \"a b\".split(' ')[1]").size)
    }

    @Test
    fun reportsEveryKindOfIntIndex() {
        listOf(
            "fun platform(items: List<Int>) = items[Integer.valueOf(0)]",
            "fun cast(items: List<Int>, index: Any) = if (index is Int) items[index] else 0",
            "fun compound(items: MutableList<Int>) {\n    items[0] += 1\n}",
        ).forEach { assertEquals(1, messages(it).size, it) }
    }

    @Test
    fun acceptsCustomGetOperators() {
        listOf(
            "operator fun List<Int>.get(name: String) = name.length\nfun probe(items: List<Int>) = items[\"a\"]",
            "operator fun List<Int>.get(range: IntRange) = slice(range)\nfun probe(items: List<Int>) = items[0..1]",
            "operator fun List<List<Int>>.get(row: Int, column: Int) = row + column\nfun probe(items: List<List<Int>>) = items[0, 1]",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun acceptsMapsArraysStringsAndGetOrNull() {
        listOf(
            "fun map(items: Map<Int, Int>) = items[0]",
            "fun array(items: Array<Int>) = items[0]",
            "fun string(text: String) = text[0]",
            "fun checked(items: List<Int>) = items.getOrNull(0)",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun honorsSuppression() {
        assertEquals(emptyList<String>(), messages("@Suppress(\"ListIndexing\")\nfun probe() = listOf(1, 2)[1]"))
    }

    private fun messages(code: String): List<String> =
        ListIndexing(Config.empty).lintWithContext(createEnvironment(), code).map { it.message }
}
