package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ApplyOnDataClassTest {
    @Test
    fun reportsWrittenConstructedAndImplicitReceivers() {
        listOf(
            "fun probe(row: Row) = row.apply { println(id) }",
            "fun probe() = Row(1).apply { println(id) }",
            "fun probe(row: Row?) = row?.apply { println(id) }",
            "fun Row.probe() = apply { println(id) }",
        ).forEach { assertEquals(listOf("`apply` on a data class; use copy() with named arguments"), messages(it), it) }
    }

    @Test
    fun acceptsBuildersDataObjectsOtherScopeFunctionsAndMembersCalledApply() {
        listOf(
            "fun probe() = Builder().apply { add(1) }",
            "fun probe() = Settings.apply { level = 1 }",
            "fun probe(row: Row) = row.also { println(it) }",
            "fun probe(patch: Patch) = patch.apply(Row(1))",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    private fun messages(code: String): List<String> {
        val declarations =
            """
            data class Row(val id: Int)
            data object Settings { var level = 0 }
            class Builder { fun add(id: Int) = Unit }
            class Patch { fun apply(row: Row) = row }
            """.trimIndent()
        return ApplyOnDataClass(Config.empty).lintWithContext(createEnvironment(), "$declarations\n$code").map { it.message }
    }
}
