package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CaughtExceptionLoggingTest {
    @Test
    fun reportsSwallowedExceptions() {
        listOf(
            "",
            "work()",
            "println(e.message)",
            "listOf(1).forEach { println(it) }",
            "error(\"failed\")",
            "val later = { throw e }",
            "fun later(): Nothing = throw e",
            "fun later() = slf4j.warn(\"failed\", e)",
            "try {\n    work()\n} catch (inner: IllegalStateException) {\n    throw inner\n}",
        ).forEach { assertEquals(listOf(SWALLOWED), messages(it), it) }
        assertEquals(listOf(SWALLOWED), messages("work()", parameter = "_"))
    }

    @Test
    fun acceptsThrowAndLogsWithTheThrowable() {
        listOf(
            "throw e",
            "throw IllegalArgumentException(\"wrapped\", e)",
            "if (e.message == null) throw e",
            "e.message?.let { throw e }",
            "kotlinLog.info { \"falling back\" }\nthrow e",
            "kotlinLog.warn(e) { \"failed\" }\nkotlinLog.info { \"retrying\" }",
            "kotlinLog.warn(e) { \"failed\" }",
            "kotlinLog.error(e) { \"failed\" }",
            "kotlinLog.atWarn { cause = e }",
            "kotlinLog.atWarn { this.cause = e }",
            "kotlinLog.at(Level.WARN) { cause = e }",
            "kotlinLog.at(marker = \"audit\", level = Level.WARN) { cause = e }",
            "kotlinLog.catching(e)",
            "println(kotlinLog.throwing(e))",
            "slf4j.warn(\"failed\", e)",
            "slf4j.warn(\"{} failed\", \"id\", e)",
            "slf4j.atLevel(Level.ERROR).setCause(e).log(\"failed\")",
            "slf4j.atError().setCause(e).log(\"failed\")",
            "wrapped.error(\"failed\", e)",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun reportsQuietLevelsAndDroppedThrowables() {
        listOf("kotlinLog.debug(e) { \"failed\" }" to "debug", "kotlinLog.at(Level.INFO) { cause = e }" to "info").forEach { (body, level) ->
            assertEquals(listOf("a caught exception is logged at $level; log it at warn or error"), messages(body), body)
        }
        listOf(
            "kotlinLog.warn { \"failed\" }",
            "kotlinLog.info { \"failed\" }",
            "kotlinLog.at(Level.WARN) { println(e) }",
            "slf4j.warn(\"{} failed for {}\", e, \"id\")",
            "kotlinLog.warn { \"failed: \${e.message}\" }",
            "slf4j.warn(\"failed\", e.message)",
            "slf4j.atError().log(\"failed\")",
        ).forEach { assertEquals(listOf("this log drops the caught exception; pass it as the throwable"), messages(it), it) }
    }

    @Test
    fun replacesLoggerTypes() {
        val types = "loggerTypes" to listOf("sample.Journal")
        assertEquals(listOf(SWALLOWED), messages("Journal.warn(e)"))
        assertEquals(emptyList<String>(), messages("Journal.warn(e)", options = arrayOf(types)))
        assertEquals(listOf(SWALLOWED), messages("slf4j.warn(\"failed\", e)", options = arrayOf(types)))
    }

    private fun messages(body: String, parameter: String = "e", options: Array<Pair<String, Any>> = emptyArray()): List<String> {
        val code =
            "package sample\n\nimport io.github.oshai.kotlinlogging.KLogger\nimport org.slf4j.Logger\n\n" +
                "object Journal { fun warn(failure: Throwable) = println(failure) }\n" +
                "class Wrapped(private val inner: Logger) : Logger by inner {\n" +
                "    override fun error(message: String, vararg values: Any?) = inner.error(message, *values)\n}\n" +
                "enum class Level { INFO, WARN, ERROR }\n" +
                "fun work() = Unit\n" +
                "fun probe(kotlinLog: KLogger, slf4j: Logger, wrapped: Wrapped) {\n" +
                "    try {\n        work()\n    } catch ($parameter: IllegalStateException) {\n$body\n    }\n}"
        val rule = CaughtExceptionLogging(TestConfig(*options))
        return rule.lintWithContext(createEnvironment(), code, KOTLIN_LOGGING, SLF4J).map { it.message }
    }

    private companion object {
        const val SWALLOWED = "this catch swallows the exception; rethrow it, or log it at warn or error with the throwable"

        const val KOTLIN_LOGGING =
            "package io.github.oshai.kotlinlogging\n\nclass Event { var cause: Throwable? = null }\ninterface KLogger {\n" +
                "    fun debug(failure: Throwable?, message: () -> Any?)\n    fun warn(message: () -> Any?)\n" +
                "    fun warn(failure: Throwable?, message: () -> Any?)\n    fun error(failure: Throwable?, message: () -> Any?)\n" +
                "    fun atWarn(block: Event.() -> Unit)\n    fun at(level: Any, marker: Any? = null, block: Event.() -> Unit)\n" +
                "    fun info(message: () -> Any?)\n    fun catching(failure: Throwable)\n    fun throwing(failure: Throwable): Throwable\n}\n"

        const val SLF4J =
            "package org.slf4j\n\ninterface Builder {\n    fun setCause(failure: Throwable): Builder\n    fun log(message: String)\n}\n" +
                "interface Logger {\n    fun warn(message: String, vararg values: Any?)\n" +
                "    fun error(message: String, vararg values: Any?)\n    fun atError(): Builder\n    fun atLevel(level: Any): Builder\n}\n"
    }
}
