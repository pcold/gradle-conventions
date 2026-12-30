package conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UnsafeMessageInterpolationTest {
    @Test
    fun reportsUnsafeValuesInEveryMessageCall() {
        val calls = listOf("trace", "debug", "info", "warn", "error").map { "log.$it { \"a \$row\" }" } + listOf(
            "log.info(failure) { \"a \$row\" }",
            "log.info(message = { \"a \$row\" }, failure = failure)",
            "log.info { println(1); \"a \$row\" }",
            "log.info { if (flag) return@info \"a \$row\"; \"b\" }",
            "log.info { return@info \"a \$row\" }",
            "auditLog.info { \"a \$row\" }",
            "log.atInfo { message = \"a \$row\" }",
            "log.atInfo { this.message = \"a \$row\" }",
            "log.atInfo { message += \"a \$row\" }",
            "error(\"a \$row\")",
            "require(flag) { \"a \$row\" }",
            "require(lazyMessage = { \"a \$row\" }, value = flag)",
            "check(flag) { \"a \$row\" }",
            "requireNotNull(name) { \"a \$row\" }",
            "checkNotNull(name) { \"a \$row\" }",
        )
        calls.forEach { assertEquals(listOf(unsafe("\$row", "of type Row")), messages(it), it) }
    }

    @Test
    fun acceptsOtherCallsAndMessagesWithoutValues() {
        listOf(
            "println(\"a \$row\")",
            "IllegalStateException(\"a \$row\")",
            "require(flag)",
            "log.info { \"a\" }",
            "log.info { }",
            "log.info { listOf(1).map { return@map \"a \$row\" }; \"b\" }",
            "Draft().message = \"a \$row\"",
            "error(REASON)",
            "error(\"a \" + REASON)",
            "error(Reasons.CLOSED)",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun reportsMessagesThatAreNotOneLiteral() {
        listOf(
            "error(name)", "error(\"a \" + name)", "error(build())", "log.info(::build)", "log.atInfo { message = name }",
            "log.info { \"a \$count \" + \"b\" }", "log.info { if (flag) \"a\" else \"b\" }",
        ).forEach {
            val expected = "this message is neither a constant nor a single string literal, so its content is unchecked"
            assertEquals(listOf(expected), messages(it), it)
        }
    }

    @Test
    fun acceptsConstantsAndSafeTypes() {
        listOf(
            "REASON", "Reasons.CLOSED", "3", "3L", "1.5", "flag", "UUID.randomUUID()", "Instant.now()", "LocalDate.now()", "Duration.ZERO",
            "Id(UUID.randomUUID())", "Key(\"k\")", "optionalId", "Reason.COST", "Row::class", "row::class.simpleName", "listOf(1, 2)",
            "setOf(Key(\"k\"))", "mapOf(Key(\"k\") to Reason.COST)", "bounded", "counts", "source",
            "mutableListOf(1)", "mutableSetOf(1)", "mutableMapOf(1 to 2)",
        ).forEach { assertEquals(emptyList<String>(), messages("error(\"a \${$it}\")"), it) }
    }

    @Test
    fun reportsConstantsThatCanChangeAndUnsafeTypes() {
        val text = "a String that is not a constant"
        mapOf(
            "name" to text,
            "failure.message" to text,
            "System.getProperty(\"user.home\")" to text,
            "Reasons.computed" to text,
            "Reasons.getter" to text,
            "Template().text" to text,
            "failure" to "of type IllegalStateException",
            "payload" to "of type Any",
            "shape" to "of type Shape",
            "java.math.BigDecimal.ONE" to "of type BigDecimal",
            "listOf(\"a\")" to "of type List",
            "setOf(row)" to "of type Set",
            "stars" to "of type List",
            "rows" to "of type MutableIterable",
            "sink" to "of type MutableList",
            "listOf(sink)" to "of type List",
            "Fields(listOf(\"a\"))" to "of type Fields",
            "Wrapped(row)" to "of type Wrapped",
            "value" to "of the type parameter T",
        ).forEach { (expression, reason) ->
            assertEquals(listOf(unsafe("\${$expression}", reason)), messages("error(\"a \${$expression}\")"), expression)
        }
    }

    @Test
    fun readsSmartCasts() {
        listOf("value is Int", "value is Reason", "payload is Int").forEach {
            val name = it.substringBefore(' ')
            assertEquals(emptyList<String>(), messages("if ($it) error(\"a \$$name\")"), it)
        }
        assertEquals(listOf(unsafe("\$value", "of an intersection type")), messages("if (value is Row) error(\"a \$value\")"))
    }

    @Test
    fun reportsEachUnsafeValue() {
        val expected = listOf(unsafe("\$row", "of type Row"), unsafe("\$payload", "of type Any"))
        assertEquals(expected, messages("error(\"a \$row and \$payload\")"))
    }

    @Test
    fun readsAdditionalSafeTypes() {
        val types = "additionalSafeTypes" to listOf("fixture.Row", "java.math.BigDecimal")
        listOf("row", "listOf(row)", "Wrapped(row)", "java.math.BigDecimal.ONE").forEach {
            assertEquals(emptyList<String>(), messages("error(\"a \${$it}\")", types), it)
        }
        assertEquals(listOf(unsafe("\$payload", "of type Any")), messages("error(\"a \$payload\")", types))
        val failure = assertThrows<IllegalArgumentException> { messages("", "additionalSafeTypes" to listOf("Row")) }
        assertEquals("UnsafeMessageInterpolation needs fully qualified names in `additionalSafeTypes`, not `Row`.", failure.message)
    }

    @Test
    fun readsAdditionalMessageCalls() {
        val calls = "additionalMessageCalls" to listOf("fixture.Failures.new*=0", "fixture.reject=1", "fixture.Audit.record=0", "fixture.Draft.Companion.of=0")
        listOf(
            "Failures.newFailure(\"a \$row\", \"type\")",
            "Failures.newFatalFailure(type = \"type\", message = \"a \$row\")",
            "reject(1, \"a \$row\")",
            "reject(message = \"a \$row\", code = 1)",
            "FileAudit().record(\"a \$row\")",
            "Draft.of(\"a \$row\")",
        ).forEach {
            assertEquals(emptyList<String>(), messages(it), it)
            assertEquals(listOf(unsafe("\$row", "of type Row")), messages(it, calls), it)
        }
        listOf("Failures.newFailure(\"a\", \"\$row\")", "Failures.newBuilder()", "Failures.other(\"\$row\")", "reject(1)").forEach {
            assertEquals(emptyList<String>(), messages(it, calls), it)
        }
        listOf("fixture.reject", "reject=1", "fixture.*.reject=1", "fixture.reject=x", "=0").forEach {
            val failure = assertThrows<IllegalArgumentException>(it) { messages("", "additionalMessageCalls" to listOf(it)) }
            assertEquals(
                "UnsafeMessageInterpolation needs entries such as `sample.Failures.reject=0` or `sample.Failures.new*=0` " +
                    "in `additionalMessageCalls`, not `$it`.",
                failure.message,
            )
        }
    }

    private fun unsafe(entry: String, reason: String): String =
        "`$entry` is $reason, so this message can expose its content; interpolate only constants and values of safe types"

    private fun messages(statement: String, vararg options: Pair<String, Any>): List<String> =
        UnsafeMessageInterpolation(TestConfig(*options))
            .lintWithContext(createEnvironment(), "$FIXTURE\n$PROBE\n    $statement\n}\n", LOGGING)
            .map { it.message }

    private companion object {
        const val LOGGING =
            "package io.github.oshai.kotlinlogging\n\nclass KLoggingEventBuilder { var message: String? = null }\ninterface KLogger {\n" +
                "    fun trace(message: () -> Any?)\n    fun debug(message: () -> Any?)\n    fun info(message: () -> Any?)\n" +
                "    fun warn(message: () -> Any?)\n    fun error(message: () -> Any?)\n" +
                "    fun info(failure: Throwable?, message: () -> Any?)\n    fun atInfo(block: KLoggingEventBuilder.() -> Unit)\n}\n"

        const val PROBE =
            "fun <T, B : Reason> probe(\n    log: KLogger, auditLog: AuditLog, row: Row, name: String, failure: IllegalStateException,\n" +
                "    flag: Boolean, payload: Any, shape: Shape, stars: List<*>, optionalId: Id?, value: T, bounded: B,\n    counts: MutableIterable<Int>, rows: MutableIterable<Row>, count: Int,\n    sink: MutableList<in Int>, source: MutableList<out Int>,\n) {"

        val FIXTURE =
            """
            package fixture

            import io.github.oshai.kotlinlogging.KLogger
            import java.time.Instant
            import java.time.LocalDate
            import java.util.UUID
            import kotlin.time.Duration

            const val REASON = "closed"

            object Reasons {
                val CLOSED = "closed"
                val computed: String = listOf("a").first()
                val getter: String = "a"
                    get() = field + computed
            }

            open class Template { open val text: String = "a" }
            class Draft {
                var message: String = ""
                companion object { fun of(message: String) = message }
            }
            data class Row(val name: String)
            sealed interface Shape
            enum class Reason { COST }
            @JvmInline value class Id(val value: UUID)
            @JvmInline value class Key(val value: String)
            @JvmInline value class Fields(val values: List<String>)
            @JvmInline value class Wrapped(val row: Row)

            interface AuditLog : KLogger { override fun info(message: () -> Any?) }
            interface Audit { fun record(message: String) }
            class FileAudit : Audit { override fun record(message: String) = Unit }

            object Failures {
                fun newFailure(message: String, type: String) = message + type
                fun newFatalFailure(message: String, type: String) = message + type
                fun newBuilder() = 1
                fun other(message: String) = message
            }

            fun reject(code: Int, message: String = "") = message + code
            fun build(): String = listOf("a").first()
            """.trimIndent()
    }
}
