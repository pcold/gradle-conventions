package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.PinnedCheckout
import conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class SharedDetektRulesTest {
    @TempDir
    lateinit var projectDir: Path

    private val build by lazy { ConsumerBuild(projectDir) }

    @BeforeEach
    fun writeBuild() {
        write("gradle.properties", "conventions.version=${PinnedCheckout.VERSION}\norg.gradle.jvmargs=-Xmx640m\n")
        writeSettings(PinnedCheckout.path)
        writeModule()
        write("src/main/kotlin/sample/Compliant.kt", compliant)
    }

    @Test
    fun passesCompliantCode() {
        writeModule("testSourceSets.add(\"acceptance\")")
        val exempt = mapOf(
            "TestOnly" to testOnly,
            "Calls" to calls,
            "Transactions" to transactions,
            "Relaxed" to relaxedInTests,
            "InlineRoute" to inlineRoute,
        )
        listOf("src/test/kotlin", "src/testFixtures/kotlin", "specs").forEach { root ->
            exempt.forEach { (name, source) -> write("$root/sample/$name.kt", source) }
        }
        val result = build.succeeds("detekt")
        listOf(":detektMain", ":detektTest", ":detektTestFixtures", ":detektAcceptance").forEach {
            assertEquals(TaskOutcome.SUCCESS, result.task(it)!!.outcome, result.output)
        }
    }

    @Test
    fun reportsEveryForbiddenImport() {
        writeForbiddenImports()
        assertEquals(forbiddenImports, forbidden("import"))
    }

    @Test
    fun turnsOffKtorRules() {
        writeForbiddenImports()
        write("src/main/kotlin/sample/InlineRoute.kt", inlineRoute)
        assertTrue("RouteDispatcherShape" in ids(failingDetekt()))

        writeModule("enableKtorRules = false")
        val output = failingDetekt()
        assertEquals(forbiddenImports.filterNot { it.first == "ktor" }.toSet(), forbidden("import", output))
        assertTrue("RouteDispatcherShape" !in ids(output), output)
    }

    @Test
    fun reportsEveryForbiddenMethodCall() {
        write("src/main/kotlin/sample/Calls.kt", calls)
        write("src/main/kotlin/sample/Transactions.kt", transactions)
        assertEquals(forbiddenCalls + forbiddenTransactions, forbidden("method"))

        writeModule("enableJooqRules = false")
        assertEquals(forbiddenCalls, forbidden("method"))
    }

    @Test
    fun reportsGeneralRules() {
        write("src/main/kotlin/sample/Violations.kt", violations)
        write("src/main/kotlin/sample/Relaxed.kt", relaxedInTests)
        write("src/test/kotlin/sample/NotNull.kt", "package sample\n\nclass NotNull {\n    fun size(value: String?): Int = value!!.length\n}\n")
        val expected = setOf(
            "CanBeNonNullable", "CouldBeSequence", "DataClassShouldBeImmutable", "ElseCaseInsteadOfExhaustiveWhen", "ForEachOnRange",
            "ForbiddenAnnotation/java", "ForbiddenAnnotation/throws", "FunctionNaming", "GlobalCoroutineUsage", "InjectDispatcher",
            "InstanceOfCheckForException", "LateinitUsage", "LibraryCodeMustSpecifyReturnType", "LongMethod", "LongParameterList",
            "MultilineLambdaItParameter", "SealedResultError", "SpreadOperator", "SuspendFunSwallowedCancellation",
            "ThrowingExceptionsWithoutMessageOrCause", "TooGenericExceptionCaught", "UnnecessaryLet", "UnsafeCallOnNullableType",
            "UseDataClass", "VarInProduction",
        )
        val output = failingDetekt()
        assertEquals(expected, ids(output).filterNot { it.startsWith("ForbiddenMethodCall") }.toSet(), output)
    }

    @Test
    fun overlayExtendsAndRelaxesSharedRules() {
        writeForbiddenImports()
        write("src/main/kotlin/sample/Calls.kt", calls)
        write("src/main/kotlin/sample/Violations.kt", violations)
        write("src/main/kotlin/sample/Added.kt", added)
        write("src/test/kotlin/sample/Large.kt", large)
        write("detekt.yml", overlay)
        assertTrue("LargeClass" in ids(failingDetekt()))

        writeModule("detektConfig.from(\"detekt.yml\")")
        val output = failingDetekt()
        assertEquals(forbiddenImports.filterNot { it.first == "arrow" }.toSet() + ("local" to "java.util.Vector"), forbidden("import", output))
        assertEquals(forbiddenCalls + ("local" to "kotlin.io.println"), forbidden("method", output))
        assertTrue(output.contains("The annotation `kotlin.Deprecated` has been forbidden: Delete it. [ForbiddenAnnotation/local]"), output)
        assertTrue(output.contains("Dispatcher IO is used without dependency injection."), output)
        val relaxed = setOf("LargeClass", "LateinitUsage", "LongMethod")
        assertEquals(emptySet<String>(), ids(output).intersect(relaxed), output)
        assertTrue(ids(output).containsAll(setOf("ForbiddenAnnotation/java", "ForbiddenAnnotation/throws")), output)
    }

    @Test
    fun failsWhenBundledConfigNamesUnloadedRules() {
        val checkouts = ProducerCheckout(projectDir)
        val broken = checkouts.clone(PinnedCheckout.path, PinnedCheckout.VERSION, projectDir.resolve("broken/gradle-conventions"))
        val config = broken.resolve("src/main/resources/conventions/detekt.yml")
        config.writeText(config.readText().replace("ForbiddenImport/arrow:", "ForbiddenImports/arrow:") + "\nunloaded:\n  active: true\n")
        checkouts.git(broken, "tag", "-d", PinnedCheckout.VERSION)
        checkouts.commitAndTag(broken, PinnedCheckout.VERSION)
        writeSettings(broken)
        val output = build.failsOnce("Property 'unloaded' is misspelled or does not exist.", "check", "--continue").output
        assertTrue(output.contains("Property 'style>ForbiddenImports/arrow' is misspelled or does not exist."), output)
    }

    private fun forbidden(kind: String, output: String = failingDetekt()): Set<Pair<String, String>> =
        Regex("The $kind `(\\S+)` has been forbidden: .+ \\[Forbidden\\w+/(\\w+)]").findAll(output)
            .map { it.groupValues[2] to it.groupValues[1] }.toSet()

    private fun ids(output: String): Set<String> =
        Regex("\\.kt:\\d+:\\d+ .* \\[([\\w/]+)]").findAll(output).map { it.groupValues[1] }.toSet()

    private fun writeForbiddenImports() {
        val imported = forbiddenImports.map { it.second } + "kotlin.test.Test"
        imported.filterNot { it.startsWith("java.") || it.endsWith("Assertions.check") }.forEach {
            val name = it.substringAfterLast('.')
            val source = "package ${it.substringBeforeLast('.')};\n\npublic class $name {\n    public static void check() {}\n}\n"
            write("src/main/java/${it.replace('.', '/')}.java", source)
        }
        val imports = imported.withIndex().joinToString("\n") { (index, name) -> "import $name as Name$index" }
        write("src/main/kotlin/sample/Imports.kt", "package sample\n\n$imports\n\nclass Imports\n")
    }

    private fun writeSettings(plugins: Path) {
        write(
            "settings.gradle.kts",
            """
            pluginManagement { includeBuild("$plugins") }

            plugins {
                id("conventions.settings")
                id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
            }

            dependencyResolutionManagement { repositories { mavenCentral() } }
            """.trimIndent(),
        )
    }

    private fun writeModule(lint: String = "") {
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                alias(conventions.plugins.detekt)
                alias(conventions.plugins.ktlint)
                id("conventions.kotlin-jvm")
                id("conventions.kotlin-lint")
            }

            dependencies {
                implementation(conventions.jooq)
                implementation(conventions.jooq.kotlin.coroutines)
                implementation(conventions.kotest.assertions.core)
                implementation(conventions.kotlinx.coroutines.core)
            }

            listOf("testFixtures", "acceptance").forEach {
                sourceSets.create(it)
                configurations[it + "Implementation"].extendsFrom(configurations.implementation.get())
            }
            sourceSets["acceptance"].kotlin.setSrcDirs(listOf("specs"))

            kotlinLint { $lint }
            """.trimIndent(),
        )
    }

    private fun write(path: String, text: String) {
        val file = projectDir.resolve(path)
        file.parent.createDirectories()
        file.writeText(text)
    }

    private fun failingDetekt(): String = build.failsOnce("Analysis failed with", "detekt", "--continue").output

    private companion object {
        val forbiddenImports = setOf(
            "spring" to "org.springframework.stereotype.Stub",
            "jackson" to "com.fasterxml.jackson.databind.Stub",
            "jackson" to "tools.jackson.databind.Stub",
            "arrow" to "arrow.core.Stub",
            "jpa" to "javax.persistence.Stub",
            "jpa" to "jakarta.persistence.Stub",
            "koin" to "org.koin.core.Stub",
            "kodein" to "org.kodein.di.Stub",
            "dagger" to "dagger.hilt.Stub",
            "dagger" to "com.google.dagger.hilt.Stub",
            "inject" to "com.google.inject.Stub",
            "inject" to "javax.inject.Stub",
            "inject" to "jakarta.inject.Stub",
            "assertions" to "org.junit.jupiter.api.Assertions",
            "assertions" to "org.junit.jupiter.api.Assertions.check",
            "assertions" to "org.junit.jupiter.api.assertThrows",
            "assertions" to "org.junit.jupiter.api.fail",
            "assertions" to "org.junit.Assert",
            "assertions" to "junit.framework.Assert",
            "assertions" to "kotlin.test.Asserter",
            "assertions" to "kotlin.test.assertEquals",
            "assertions" to "kotlin.test.expect",
            "assertions" to "kotlin.test.fail",
            "assertions" to "org.assertj.core.api.Stub",
            "assertions" to "org.hamcrest.Stub",
            "reflection" to "kotlin.reflect.full.Stub",
            "reflection" to "kotlin.reflect.jvm.Stub",
            "reflection" to "java.lang.reflect.Method",
            "concurrency" to "java.util.concurrent.CompletableFuture",
            "concurrency" to "java.util.concurrent.Executors",
            "ktor" to "io.ktor.serialization.gson.Stub",
            "ktor" to "io.ktor.serialization.jackson.Stub",
            "ktor" to "io.ktor.serialization.jackson3.Stub",
            "ktor" to "io.ktor.server.plugins.di.Stub",
        )

        val forbiddenCalls = setOf(
            "runBlocking" to "kotlinx.coroutines.runBlocking",
            "runCatching" to "kotlin.runCatching",
            "concurrency" to "kotlin.concurrent.thread",
            "concurrency" to "kotlinx.coroutines.CoroutineScope",
            "elements" to "kotlin.collections.first",
            "elements" to "kotlin.collections.single",
            "elements" to "kotlin.sequences.first",
            "elements" to "kotlin.sequences.single",
        )

        val forbiddenTransactions = setOf(
            "jooq" to "org.jooq.DSLContext.transaction",
            "jooq" to "org.jooq.DSLContext.transactionResult",
            "jooq" to "org.jooq.DSLContext.transactionAsync",
            "jooq" to "org.jooq.DSLContext.transactionResultAsync",
            "jooq" to "org.jooq.DSLContext.transactionPublisher",
            "jooq" to "org.jooq.DSLContext.startTransaction",
            "jooq" to "org.jooq.impl.DSL.startTransaction",
            "jooq" to "org.jooq.kotlin.coroutines.transactionCoroutine",
        )

        val compliant =
            """
            package sample

            import io.kotest.matchers.nulls.shouldNotBeNull
            import java.lang.reflect.Type
            import java.nio.file.Path
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.coroutineScope
            import kotlinx.coroutines.launch
            import kotlinx.coroutines.runBlocking
            import kotlinx.coroutines.withContext

            class Compliant(private val type: Type, private val handler: (() -> Unit)?) {
                fun name(): String = type.typeName

                fun assertHandler() {
                    handler.shouldNotBeNull()
                }

                fun head(values: List<Int>): Int? = values.firstOrNull()

                @Suppress("ForbiddenMethodCall/runBlocking")
                fun block(): Unit = runBlocking { }

                suspend fun read(path: Path): String = withContext(Dispatchers.IO) { path.toFile().readText() }

                suspend fun run(action: suspend () -> Unit) {
                    coroutineScope { launch { action() } }
                }
            }
            """.trimIndent() + "\n"

        val testOnly =
            """
            package sample

            import java.lang.reflect.Method
            import java.util.concurrent.CompletableFuture
            import java.util.concurrent.Executors
            import kotlinx.coroutines.runBlocking

            class TestOnly {
                fun first(values: List<Int>): Int = runBlocking { values.first() }

                fun methods(): List<Method> = TestOnly::class.java.methods.toList()

                fun future(): CompletableFuture<Int> = CompletableFuture.supplyAsync({ 1 }, Executors.newSingleThreadExecutor())
            }
            """.trimIndent() + "\n"

        val inlineRoute =
            """
            package sample

            class InlineRoute {
                fun mount() {
                    routing { println("inline") }
                }

                private fun routing(block: () -> Unit): Unit = block()
            }
            """.trimIndent() + "\n"

        val calls =
            """
            package sample

            import kotlinx.coroutines.CoroutineScope
            import kotlinx.coroutines.runBlocking
            import kotlin.concurrent.thread
            import kotlin.coroutines.CoroutineContext

            class Calls {
                fun block(): Unit = runBlocking { }

                fun attempt(): Result<Int> = runCatching { 1 }

                fun start(): Thread = thread { }

                fun scope(context: CoroutineContext): CoroutineScope = CoroutineScope(context)

                fun elements(list: List<Int>, sequence: Sequence<Int>): List<Int> =
                    listOf(list.first(), list.single(), sequence.first(), sequence.single())
            }
            """.trimIndent() + "\n"

        val transactions =
            """
            package sample

            import org.jooq.DSLContext
            import org.jooq.Publisher
            import org.jooq.RowCountQuery
            import org.jooq.impl.DSL
            import org.jooq.kotlin.coroutines.transactionCoroutine
            import java.util.concurrent.CompletionStage

            class Transactions(private val dsl: DSLContext) {
                fun run(): Unit = dsl.transaction { _ -> }

                fun result(): Int = dsl.transactionResult { _ -> 1 }

                fun runAsync(): CompletionStage<*> = dsl.transactionAsync { _ -> }

                fun resultAsync(): CompletionStage<Int> = dsl.transactionResultAsync { _ -> 1 }

                fun publish(publisher: Publisher<Int>): Publisher<Int> = dsl.transactionPublisher { _ -> publisher }

                suspend fun suspending(): Int = dsl.transactionCoroutine { _ -> 1 }

                fun start(): List<RowCountQuery> = listOf(dsl.startTransaction(), DSL.startTransaction())
            }
            """.trimIndent() + "\n"

        val relaxedInTests =
            """
            package sample

            class Holder(val value: Int)

            class Relaxed {
                lateinit var label: String

                fun inferred() = System.nanoTime()

                fun `spaced name`(values: Array<String>): List<String> = listOf(*values)

                fun each() {
                    (1..3).forEach { println(it) }
                }

                fun reject(): Int = throw IndexOutOfBoundsException()

                fun attempt(action: () -> Unit) {
                    try {
                        action()
                    } catch (failure: Exception) {
                        if (failure is IllegalStateException) println(failure)
                        throw IllegalArgumentException("failed", failure)
                    }
                }

                fun chain(values: List<Int>): List<Int> = values.map { -it }.filter { it > 1 }.map { -it }.filter { it < 9 }

                fun text(value: Int): String = value.let { it.toString() }

                fun lines(values: List<Int>): List<Int> =
                    values.map {
                        val next = it + 1
                        next * 2
                    }

                fun many(${('a'..'l').joinToString { "$it: Int" }}): Int =
                    ${('a'..'l').joinToString(" + ")}
            }
            """.trimIndent() + "\n"

        val added =
            """
            package sample

            import java.util.Vector
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.withContext

            @Deprecated("old")
            class Added(private val values: Vector<Int>) {
                suspend fun print() {
                    withContext(Dispatchers.IO) { println(values) }
                }
            }
            """.trimIndent() + "\n"

        val violations =
            """
            package sample

            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.GlobalScope
            import kotlinx.coroutines.delay
            import kotlinx.coroutines.launch
            import kotlinx.coroutines.withContext
            import java.io.IOException
            import java.lang.Deprecated as JavaDeprecated

            enum class Level { LOW, HIGH }

            data class Mutable(var value: Int)

            @JavaDeprecated
            class Violations {
                lateinit var name: String

                fun launchGlobally() {
                    GlobalScope.launch { delay(1) }
                }

                suspend fun compute(): Int = withContext(Dispatchers.Default) { 1 }

                suspend fun swallow(): Result<Unit> = runCatching { delay(1) }

                @Throws(IOException::class)
                fun read(): Int = System.`in`.read()

                fun attempt(action: () -> Unit): Boolean =
                    try {
                        action()
                        true
                    } catch (failure: Exception) {
                        throw IllegalStateException("failed", failure)
                    }

                fun label(level: Level): String =
                    when (level) {
                        Level.LOW -> "low"
                        else -> "high"
                    }

                fun long() {
            ${(1..51).joinToString("\n") { "        println($it)" }.prependIndent("            ").trimIndent().prependIndent("        ")}
                }
            }
            """.trimIndent() + "\n"

        val large = "package sample\n\nclass Large {\n" + (1..601).joinToString("") { "    val value$it: Int = $it\n" } + "}\n"

        val overlay =
            """
            complexity:
              LargeClass:
                excludes: ['**/test/**']
              LongMethod:
                allowedLines: 60
            coroutines:
              InjectDispatcher:
                dispatcherNames: [IO]
            potential-bugs:
              LateinitUsage:
                active: false
            style:
              ForbiddenAnnotation/local:
                active: true
                annotations: [{ value: kotlin.Deprecated, reason: Delete it. }]
              ForbiddenImport/arrow:
                active: false
              ForbiddenImport/local:
                active: true
                forbiddenImports: [{ value: java.util.Vector, reason: Use a list. }]
              ForbiddenMethodCall/local:
                active: true
                methods: [{ value: kotlin.io.println, reason: Use a logger. }]
            """.trimIndent() + "\n"
    }
}
