package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PositionalBooleanTest {
    @Test
    fun reportsTheNameTheArgumentShouldCarry() {
        reports("target(\"a\", true)", "active")
        reports("Flagged(flag)", "on")
        reports("target(\"a\", 1 > 0)", "active")
    }

    @Test
    fun reportsEveryPositionalBooleanInACall() {
        reports("target(\"a\", true, false)", "active", "retired")
        reports("target(\"a\", true, retired = false)", "active")
    }

    @Test
    fun reportsConstructorCallsOutsideExpressions() {
        declares("enum class State(val on: Boolean) { A(true) }", "on")
        declares("class Child : Base(true)", "ready")
        declares("class Child : Base {\n    constructor() : super(true)\n}", "ready")
        declares("class Child(val on: Boolean) {\n    constructor() : this(true)\n}", "on")
        declares("val child = object : Base(true) {}", "ready")
        declares("@Marked(true) class Child", "strict")
    }

    @Test
    fun acceptsNamedConstructorArgumentsOutsideExpressions() {
        declares("enum class State(val on: Boolean) { A(on = true) }")
        declares("class Child : Base(ready = true)")
        declares("class Child(val on: Boolean) {\n    constructor() : this(on = true)\n}")
        declares("@Marked(strict = true) class Child")
    }

    @Test
    fun acceptsNamedBooleans() {
        reports("target(\"a\", active = true)")
        reports("Flagged(on = flag)")
    }

    @Test
    fun acceptsGenericAndVarargParameters() {
        reports("listOf(true, false)")
        reports("Pair(true, \"a\")")
        reports("several(true, false)")
    }

    @Test
    fun acceptsContractChecks() {
        reports("require(flag) { \"off\" }")
        reports("check(flag)")
    }

    @Test
    fun acceptsCalleesWithoutParameterNames() {
        reports("java.util.concurrent.atomic.AtomicBoolean(true)")
        reports("val sink: (Boolean) -> Unit = { }\n    sink(true)")
    }

    private fun reports(call: String, vararg names: String) = declares("fun probe(flag: Boolean) {\n    $call\n}", *names)

    private fun declares(declaration: String, vararg names: String) {
        val declarations =
            """
            fun target(name: String, active: Boolean, retired: Boolean = false) = Unit
            fun several(vararg flags: Boolean) = Unit
            class Flagged(val on: Boolean)
            open class Base(val ready: Boolean)
            annotation class Marked(val strict: Boolean)
            """.trimIndent()
        val messages = PositionalBoolean(Config.empty)
            .lintWithContext(createEnvironment(), "$declarations\n$declaration").map { it.message }
        assertEquals(names.map { "a positional Boolean; pass it as `$it = …`" }, messages, declaration)
    }
}
