package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SilentQueryParamTest {
    @Test
    fun reportsParsesChainedOnQueryParameters() {
        listOf(
            "call.request.queryParameters[\"limit\"]?.toIntOrNull()",
            "call.queryParameters[\"limit\"]?.toIntOrNull()",
            "queryParameters[\"id\"]?.let { it.toItemId() }",
        ).forEach {
            assertEquals(listOf("$MESSAGE fixture.queryParam"), messages(it), it)
            assertEquals(
                listOf("$MESSAGE fixture.queryParam or other.enumParam"),
                messages(it, "queryParserFunctions" to listOf("other.enumParam")),
            )
        }
    }

    @Test
    fun acceptsBareReadsOtherParametersAndTheParser() {
        listOf(
            "call.request.queryParameters[\"q\"]",
            "call.request.queryParameters[\"q\"] ?: \"\"",
            "call.request.queryParameters[\"q\"]?.length",
            "call.parameters[\"id\"]?.toItemId()",
            "call.queryParam(\"limit\", String::toIntOrNull)",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun requiresTheQueryParserFunction() {
        assertRequiresName("SilentQueryParam", "queryParserFunction") { SilentQueryParam(it).lint("", compile = false) }
    }

    private fun messages(expression: String, vararg options: Pair<String, Any>): List<String> =
        SilentQueryParam(TestConfig("queryParserFunction" to "fixture.queryParam", *options))
            .lint("fun probe() = $expression", compile = false).map { it.message }

    private companion object {
        const val MESSAGE = "a malformed query parameter can read as an absent one here; use"
    }
}
