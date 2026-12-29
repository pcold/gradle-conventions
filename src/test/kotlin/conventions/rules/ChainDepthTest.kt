package conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ChainDepthTest {
    @Test
    fun reportsTheFourthSafeCallOnce() {
        accepts("a?.b?.c?.d")
        reports("a?.b?.c?.d?.e", FOUR_SAFE_CALLS)
    }

    @Test
    fun plainDotNeitherCountsNorEndsTheChain() {
        accepts("a?.b?.c.x.d?.e")
        reports("a?.b?.c.x.d?.e?.f", FOUR_SAFE_CALLS)
    }

    @Test
    fun countsChainsInArgumentsAndLambdasOnTheirOwn() {
        accepts("a?.b?.c(d?.e?.f)")
        accepts("a?.b?.let { it.c?.d?.e }")
        reports("f(a?.b?.c?.d?.e)", FOUR_SAFE_CALLS)
    }

    @Test
    fun reportsTheFourthScopeFunctionInARow() {
        accepts("a.let { it }.also { }.run { this }")
        reports("a.let { it }.also { }.run { this }.apply { }", FOUR_SCOPE_FUNCTIONS)
        reports("with(a) { this }.let { it }.also { }.apply { }", FOUR_SCOPE_FUNCTIONS)
    }

    @Test
    fun anotherCallRestartsTheScopeFunctionCount() {
        accepts("a.let { it }.also { }.trim().run { this }.apply { }")
    }

    @Test
    fun acceptsMembersThatShareAScopeFunctionName() {
        accepts("registry.with(a).with(b).with(c).with(d)")
        accepts("a.run().run().run().run()")
    }

    @Test
    fun honorsMaxLinks() {
        val lenient = TestConfig("maxLinks" to 4)
        assertEquals(emptyList<String>(), messages("a?.b?.c?.d?.e", lenient))
        assertEquals(emptyList<String>(), messages("a.let { it }.also { }.run { this }.apply { }", lenient))
        assertEquals(1, messages("a?.b?.c", TestConfig("maxLinks" to 1)).size)
    }

    private fun accepts(expression: String) = assertEquals(emptyList<String>(), messages(expression), expression)

    private fun reports(expression: String, message: String) = assertEquals(listOf(message), messages(expression), expression)

    private fun messages(expression: String, config: Config = Config.empty): List<String> =
        ChainDepth(config).lint("fun probe() {\n    $expression\n}").map { it.message }

    private companion object {
        const val FOUR_SAFE_CALLS = "4 `?.` operators in one expression; extract a named val"
        const val FOUR_SCOPE_FUNCTIONS = "4 scope functions in a row; extract a named val"
    }
}
