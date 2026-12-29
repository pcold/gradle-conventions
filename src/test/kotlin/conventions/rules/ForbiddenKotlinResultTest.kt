package conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ForbiddenKotlinResultTest {
    @Test
    fun reportsTypeReferencesOnce() {
        listOf(
            "fun probe(): Result<Int> = TODO()",
            "fun probe(): kotlin.Result<Int> = TODO()",
            "fun probe(): R<Int> = TODO()",
            "fun probe(): List<Result<Int>?> = TODO()",
            "fun probe(block: (Result<Int>) -> Unit) = Unit",
            "fun Result<Int>.probe() = Unit",
            "val held: Result<Int>? = null",
            "fun probe(value: Any) = value is Result<*>",
            "val type = Result::class",
            "val read = Result<Int>::isSuccess",
            "typealias Outcome<T> = Result<T>",
        ).forEach { assertFindings(1, it) }
        assertFindings(2, "typealias Outcome<T> = Result<T>\n\nfun probe(): Outcome<Int> = TODO()")
    }

    @Test
    fun reportsFactoryCallsOnce() {
        listOf(
            "val made = Result.success(1)",
            "val made = kotlin.Result.success(1)",
            "val made = Result.Companion.failure<Int>(Exception())",
            "val made = R.success(1)",
            "val made = success(1)",
            "val made = listOf(1).map(::success)",
            "val made = listOf(1).map(Result.Companion::success)",
            "val made = runCatching { 1 }",
            "val made = kotlin.runCatching { 1 }",
            "val made = 1.runCatching { this + 1 }",
            "val made = runCatching { return@runCatching 1 }",
        ).forEach { assertFindings(1, it) }
        assertFindings(2, "val factory = Result\nval made = factory.success(1)")
    }

    @Test
    fun allowsOtherDeclarationsWithTheSameNames() {
        val code =
            """
            package sample

            sealed interface Result<out T> {
                data class Success<T>(val value: T) : Result<T>

                data object Failure : Result<Nothing>

                companion object {
                    fun <T> success(value: T): Result<T> = Success(value)
                }
            }

            fun <T> runCatching(block: () -> T): Result<T> = Result.success(block())

            fun probe(): Result<Int> = runCatching { 1 }

            fun read(result: Result<Int>) = when (result) {
                is Result.Success -> result.value
                Result.Failure -> null
            }
            """.trimIndent()
        assertEquals(emptyList<String>(), messages(code))
    }

    @Test
    fun allowsReadingAnInferredResult() {
        val library = "package library\n\nfun load() = kotlin.Result.success(1)\n"
        assertEquals(emptyList<String>(), messages("package sample\n\nval loaded = library.load().getOrNull()", library))
    }

    @Test
    fun namesTheReplacementType() {
        val code = "val made = runCatching { 1 }"
        val generic = "kotlin.Result is forbidden; use a sealed result type or a nullable value instead"
        assertEquals(listOf(generic), messages(code))
        assertEquals(listOf(generic), messages(code, replacementType = " "))
        val named = "kotlin.Result is forbidden; use `sample.Outcome` instead"
        assertEquals(listOf(named), messages(code, replacementType = "sample.Outcome"))
    }

    private fun assertFindings(count: Int, code: String) {
        val imports = "import kotlin.Result as R\nimport kotlin.Result.Companion.success\n"
        assertEquals(count, messages("package sample\n\nimport kotlin.Result\n$imports\n$code").size, code)
    }

    private fun messages(code: String, vararg dependencies: String, replacementType: String? = null): List<String> {
        val options = replacementType?.let { arrayOf("replacementType" to it) }.orEmpty()
        val rule = ForbiddenKotlinResult(TestConfig(*options))
        return rule.lintWithContext(createEnvironment(), code, *dependencies).map { it.message }
    }
}
