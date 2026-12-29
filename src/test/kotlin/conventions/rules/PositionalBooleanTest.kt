package conventions.rules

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
    fun acceptsNamedBooleans() {
        reports("target(\"a\", active = true)")
        reports("Flagged(on = flag)")
    }

    @Test
    fun acceptsGenericAndVarargParameters() {
        reports("listOf(true, false)")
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

    private fun reports(call: String, vararg names: String) {
        val declarations =
            """
            fun target(name: String, active: Boolean, retired: Boolean = false) = Unit
            fun several(vararg flags: Boolean) = Unit
            class Flagged(val on: Boolean)
            """.trimIndent()
        val code = "$declarations\nfun probe(flag: Boolean) {\n    $call\n}"
        val messages = PositionalBoolean(Config.empty).lintWithContext(createEnvironment(), code).map { it.message }
        assertEquals(names.map { "a positional Boolean; pass it as `$it = …`" }, messages, call)
    }
}
