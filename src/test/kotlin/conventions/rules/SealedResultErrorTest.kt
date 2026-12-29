package conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SealedResultErrorTest {
    @Test
    fun reportsErrorTypesThatAreNotSealed() {
        listOf("String", "Throwable", "Loose", "Plain", "Code").forEach {
            assertEquals(listOf(unsealed(it)), messages("fun probe(): Result<Int, $it> = TODO()"))
        }
    }

    @Test
    fun acceptsSealedErrorsTheirFinalLeavesNothingAndTypeParameters() {
        val code =
            """
            fun sealed(): Result<Int, Refusal> = TODO()
            fun leaf(): Result<Int, Refusal.Missing> = TODO()
            fun singleton(): Result<Int, Refusal.Late> = TODO()
            fun infallible(): Result<Int, Nothing> = TODO()
            fun infallibleAlias(): Result<Int, Never> = TODO()
            fun <E> generic(result: Result<Int, E>): Result<Int, E> = result
            fun starred(result: Result<*, *>) = Unit
            """.trimIndent()
        assertEquals(emptyList<String>(), messages(code))
    }

    @Test
    fun readsParametersPropertiesNestedTypesAndAliases() {
        val code =
            """
            val held: Result<Int, String>? = null
            fun take(result: Result<Int, String>) = Unit
            fun many(): List<Result<Int, String>> = emptyList()
            fun aliased(): Result<Int, Reason> = TODO()
            """.trimIndent()
        assertEquals(List(4) { unsealed("String") }, messages(code))
    }

    @Test
    fun readsInferredReturnTypes() {
        assertEquals(List(2) { unsealed("String") }, messages("fun probe() = Result.Err(\"late\") as Result<Int, String>"))
        assertEquals(emptyList<String>(), messages("private val one: Int = 1\n\nfun probe() = one"))
    }

    @Test
    fun reportsTheStandardResultAndNamesTheConfiguredTypes() {
        listOf("fun probe(): kotlin.Result<Int> = TODO()", "fun probe() = runCatching { 1 }").forEach {
            assertEquals(listOf("kotlin.Result has no typed error; return fixture.Result"), messages(it))
            assertEquals(
                listOf("kotlin.Result has no typed error; return fixture.Result or fixture.Outcome"),
                messages(it, "resultTypes" to listOf("fixture.Outcome")),
            )
        }
    }

    @Test
    fun readsAdditionalResultTypes() {
        val code = "fun probe(): Outcome<Int, String> = TODO()"
        assertEquals(emptyList<String>(), messages(code))
        assertEquals(listOf(unsealed("String")), messages(code, "resultTypes" to listOf("fixture.Outcome")))
    }

    @Test
    fun requiresTheResultType() {
        assertRequiresName("SealedResultError", "resultType") { SealedResultError(it).lintWithContext(createEnvironment(), "") }
    }

    private fun unsealed(error: String): String =
        "`$error` is not a sealed error hierarchy; use one, so that a `when` over the error is exhaustive"

    private fun messages(code: String, vararg options: Pair<String, Any>): List<String> =
        SealedResultError(TestConfig("resultType" to "fixture.Result", *options))
            .lintWithContext(createEnvironment(), "$ERRORS\n$code", RESULTS).map { it.message }

    private companion object {
        val RESULTS =
            """
            package fixture

            sealed interface Result<out T, out E> {
                data class Ok<T>(val value: T) : Result<T, Nothing>
                data class Err<E>(val error: E) : Result<Nothing, E>
            }

            interface Outcome<out T, out E>
            """.trimIndent()

        val ERRORS =
            """
            import fixture.Outcome
            import fixture.Result

            sealed interface Refusal {
                data object Late : Refusal
                data class Missing(val field: String) : Refusal
            }
            open class Loose
            class Plain
            enum class Code { A }
            typealias Reason = String
            typealias Never = Nothing
            """.trimIndent()
    }
}
