package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ThrowingCastTest {
    @Test
    fun reportsCastThatCanSucceed() {
        assertEquals(
            listOf("`as` throws on a mismatch; use `as?` and handle the null, or avoid the cast"),
            messages("fun probe(value: Any) = value as String"),
        )
    }

    @Test
    fun acceptsSafeCastSmartCastAndImportAlias() {
        val code =
            """
            import kotlin.collections.List as Items

            fun safe(value: Any): String? = value as? String
            fun smart(value: Any): Int = if (value is String) value.length else 0
            fun aliased(items: Items<Int>) = items.size
            """.trimIndent()
        assertEquals(emptyList<String>(), messages(code))
    }

    @Test
    fun honorsSuppression() {
        assertEquals(emptyList<String>(), messages("@Suppress(\"ThrowingCast\")\nfun probe(value: Any) = value as String"))
    }

    private fun messages(code: String): List<String> = ThrowingCast(Config.empty).lint(code).map { it.message }
}
