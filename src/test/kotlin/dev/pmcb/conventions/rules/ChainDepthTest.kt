package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ChainDepthTest {
    @Test
    fun reportsTheFourthSafeCallOnce() {
        accepts("a?.b?.b?.b")
        reports("a?.b?.b?.b?.b", FOUR_SAFE_CALLS)
    }

    @Test
    fun plainDotNeitherCountsNorEndsTheChain() {
        accepts("a?.b?.b.x.x?.b")
        reports("a?.b?.b.x.x?.b?.b", FOUR_SAFE_CALLS)
    }

    @Test
    fun followsTheChainThroughAssertionsParenthesesAndIndexing() {
        accepts("a?.b?.b!!.b?.b")
        reports("a?.b?.b!!.b?.b?.b", FOUR_SAFE_CALLS)
        reports("(a?.b?.b)?.b?.b", FOUR_SAFE_CALLS)
        reports("(a?.b?.b?.b?.b)", FOUR_SAFE_CALLS)
        reports("a?.b?.all!![0].b?.b?.b", FOUR_SAFE_CALLS)
        reports("n.let { it }.also { }!!.run { this }.apply { }", FOUR_SCOPE_FUNCTIONS)
        accepts("n.all.also { }.apply { }[0].let { it }.also { }")
        accepts("(a?.b?.b ?: a)?.b?.b")
    }

    @Test
    fun countsChainsInArgumentsAndLambdasOnTheirOwn() {
        accepts("a?.b?.take(a?.b?.b)")
        accepts("a?.b?.let { it.b?.b?.b }")
        accepts("n.all[a?.b?.b.size].b?.b")
        reports("n.take(a?.b?.b?.b?.b)", FOUR_SAFE_CALLS)
    }

    @Test
    fun reportsTheFourthScopeFunctionInARow() {
        accepts("n.let { it }.also { }.run { this }")
        reports("n.let { it }.also { }.run { this }.apply { }", FOUR_SCOPE_FUNCTIONS)
        reports("n.let(::same).also(::println).run { this }.apply { }", FOUR_SCOPE_FUNCTIONS)
    }

    @Test
    fun countsAScopeFunctionThatStartsTheChain() {
        accepts("with(n) { this }.let { it }.also { }")
        listOf("with(n) { this }", "run { n }", "let { n }", "also { }", "apply { }").forEach {
            reports("$it.let { it }.also { }.apply { }", FOUR_SCOPE_FUNCTIONS)
        }
    }

    @Test
    fun anotherCallRestartsTheScopeFunctionCount() {
        accepts("n.let { it }.also { }.take(n).run { this }.apply { }")
    }

    @Test
    fun acceptsMembersThatShareAScopeFunctionName() {
        accepts("r.with(n).with(n).with(n).with(n)")
        accepts("r.apply(n).apply(n).apply(n).apply(n)")
        accepts("r.also { }.also { }.also { }.also { }")
        accepts("r.run().run().run().run()")
    }

    @Test
    fun honorsMaxLinks() {
        val lenient = TestConfig("maxLinks" to 4)
        assertEquals(emptyList<String>(), messages("a?.b?.b?.b?.b", lenient))
        assertEquals(emptyList<String>(), messages("n.let { it }.also { }.run { this }.apply { }", lenient))
        assertEquals(1, messages("a?.b?.b", TestConfig("maxLinks" to 1)).size)
    }

    private fun accepts(expression: String) = assertEquals(emptyList<String>(), messages(expression), expression)

    private fun reports(expression: String, message: String) = assertEquals(listOf(message), messages(expression), expression)

    private fun messages(expression: String, config: Config = Config.empty): List<String> {
        val declarations =
            """
            class Node(val b: Node?, val all: List<Node>) { fun take(node: Node?): Node = node ?: this }
            class Registry {
                fun with(node: Node) = this
                fun apply(node: Node) = this
                fun also(block: () -> Unit) = this
                fun run() = this
            }
            val Node?.x: Node? get() = this
            val Node?.size: Int get() = 0
            fun same(node: Node): Node = node
            """.trimIndent()
        val code = "$declarations\nfun Node.probe(a: Node?, n: Node, r: Registry) {\n    $expression\n}"
        return ChainDepth(config).lintWithContext(createEnvironment(), code).map { it.message }
    }

    private companion object {
        const val FOUR_SAFE_CALLS = "4 `?.` operators in one expression; extract a named val"
        const val FOUR_SCOPE_FUNCTIONS = "4 scope functions in a row; extract a named val"
    }
}
