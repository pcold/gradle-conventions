package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.test.TestConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.assertThrows

internal fun assertRequiresName(rule: String, option: String, lint: (Config) -> Unit) {
    val missing = "$rule is active, but its required option `$option` is not set. Set it to a fully qualified name."
    listOf(
        TestConfig(),
        TestConfig(option to " "),
        TestConfig("${option}s" to listOf("fixture.Name")),
    ).forEach { assertEquals(missing, assertThrows<IllegalArgumentException> { lint(it) }.message) }
    val unqualified = assertThrows<IllegalArgumentException> { lint(TestConfig(option to "Name")) }
    assertEquals("$rule needs fully qualified names in `$option` and `${option}s`, not `Name`.", unqualified.message)
}
