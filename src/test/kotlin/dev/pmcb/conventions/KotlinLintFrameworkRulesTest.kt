package dev.pmcb.conventions

import org.gradle.testkit.runner.BuildResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.io.path.readText

class KotlinLintFrameworkRulesTest : KotlinLintFixture() {
    @Test
    fun checksResultsAndRoutesWithoutConfiguration() {
        writeModule(ktorDependencies)
        val documentation = Path.of(System.getProperty("user.dir"), "docs/conventions/dev.pmcb.conventions.kotlin-jvm.md").readText()
        val documented = documentation.substringAfter("```kotlin\n").substringBefore("```")
        write("src/main/kotlin/sample/OrderError.kt", "package sample\n\n$documented")
        write("src/main/kotlin/sample/Api.kt", sharedApi("itemRoutes()", "Result<Int, OrderError> = quantity(emptyMap(), 1)"))
        writeViolations("src/test/kotlin/sample")
        build("detekt", "ktlintCheck")

        writeViolations("src/main/kotlin/sample")
        val expected = setOf(
            listOf("Api", "`routing` holds only calls to route functions; move this into a `Route.xxxRoutes()` function", "RouteDispatcherShape"),
            listOf("Api", "`String` is not a sealed error hierarchy; declare the errors as a sealed type", "SealedResultError"),
            listOf("Attempt", "kotlin.Result has no typed error; return dev.pmcb.conventions.result.Result", "SealedResultError"),
        )
        val failed = buildAndFail("[RouteDispatcherShape]", "detekt")
        assertEquals(expected, messages(failed), failed.output)
    }

    @Test
    fun ktorConventionNeedsNoConfigurationForQueryParameters() {
        writeModule(plugins = "id(\"dev.pmcb.conventions.ktor\")")
        val root = Path.of(System.getProperty("user.dir"))
        val documentation = root.resolve("docs/conventions/dev.pmcb.conventions.ktor.md").readText()
        val documented = documentation.substringAfter("```kotlin\n").substringBefore("```")
        write("src/main/kotlin/sample/Items.kt", "package sample\n\n$documented")
        val parser = "src/ktor/kotlin/dev/pmcb/conventions/ktor/QueryParams.kt"
        write("src/main/kotlin/dev/pmcb/conventions/ktor/QueryParams.kt", root.resolve(parser).readText())
        build("detekt", "ktlintCheck")

        write("src/main/kotlin/sample/Limit.kt", limit("?.toIntOrNull()"))
        val message = "a malformed query parameter can read as an absent one here; use dev.pmcb.conventions.ktor.optionalQueryParam"
        val failed = buildAndFail("[SilentQueryParam]", "detekt")
        assertEquals(setOf(listOf("Limit", message, "SilentQueryParam")), messages(failed), failed.output)
    }

    @Test
    fun enforcesFrameworkRulesWithFixtureTypes() {
        writeFrameworkModule()
        write("src/main/kotlin/sample/Api.kt", api("get(\"/items\") { call.respondText(\"\") }", "call.respondText(\"\")", "String"))
        write("src/main/kotlin/sample/Work.kt", work("withContext(dispatcher) { transactor.run { 1 } }", "?.toIntOrNull()"))
        val shared = listOf("RouteDispatcherShape", "SealedResultError", "SilentQueryParam")
        write("detekt.yml", shared.joinToString("", "conventions:\n") { "  $it:\n    active: false\n" })
        build("detekt")

        write("detekt.yml", frameworkRules)
        val failed = buildAndFail("[RouteDispatcherShape]", "check")
        val expected = setOf(
            listOf("Api", "`routing` holds only calls to route functions; move this into a `Route.xxxModule()` function", "RouteDispatcherShape"),
            listOf("Api", "the body of `get` must be one call to a private `RoutingContext` function in this file", "RouteDispatcherShape"),
            listOf("Api", "`String` is not a sealed error hierarchy; declare the errors as a sealed type", "SealedResultError"),
            listOf("Api", "kotlin.Result has no typed error; return dev.pmcb.conventions.result.Result or fixture.Outcome", "SealedResultError"),
            listOf(
                "Work",
                "a call on `fixture.Transactor` inside `withContext`; drop the `withContext`, because `fixture.Transactor` picks its own dispatcher",
                "TransactorInWithContext",
            ),
            listOf(
                "Work",
                "a malformed query parameter can read as an absent one here; use fixture.intParam or fixture.longParam",
                "SilentQueryParam",
            ),
        )
        assertEquals(expected, messages(failed), failed.output)

        write("src/main/kotlin/sample/Api.kt", api("itemModule()", "list()", "Refusal", ": Long = System.nanoTime()"))
        write("src/main/kotlin/sample/Work.kt", work("transactor.run { withContext(dispatcher) { 1 } }", ""))
        build("check")
    }

    @Test
    fun failsWhenAnEnabledFrameworkRuleLacksItsRequiredName() {
        writeFrameworkModule()
        write("detekt.yml", "conventions:\n  TransactorInWithContext:\n    transactionType: ''\n    transactionTypes: ['fixture.Name']\n")
        buildAndFail("TransactorInWithContext is active, but its required option `transactionType` is not set.", "check")
    }

    private fun writeViolations(directory: String) {
        write("$directory/Api.kt", sharedApi("get(\"/inline\") { call.respondText(\"\") }", "Result<Int, String> = Result.Ok(1)"))
        write("$directory/Attempt.kt", "package sample\n\nfun attempt(): Result<Int> = Result.success(1)\n")
    }

    private fun messages(result: BuildResult): Set<List<String>> =
        Regex("""(\w+)\.kt:\d+:\d+ (.*) \[(\w+)]""").findAll(result.output).map { it.groupValues.drop(1) }.toSet()

    private fun writeFrameworkModule() {
        writeModule("$ktorDependencies\n\nkotlinLint { detektConfig.from(\"detekt.yml\") }")
        write("detekt.yml", "conventions:\n  active: true\n")
        write(
            "src/main/kotlin/fixture/Fixture.kt",
            """
            package fixture

            import io.ktor.server.application.ApplicationCall

            class Outcome<out T, out E>

            sealed interface Refusal

            class Transactor {
                suspend fun <T> run(block: suspend () -> T): T = block()
            }

            fun ApplicationCall.intParam(name: String): Int? = request.queryParameters[name]?.toInt()
            """.trimIndent() + "\n",
        )
    }

    private fun api(mount: String, handler: String, error: String, attempt: String = ": Result<Int> = Result.success(1)"): String =
        """
        package sample

        import fixture.Outcome
        import fixture.Refusal
        import io.ktor.server.application.Application
        import io.ktor.server.response.respondText
        import io.ktor.server.routing.Route
        import io.ktor.server.routing.RoutingContext
        import io.ktor.server.routing.get
        import io.ktor.server.routing.post
        import io.ktor.server.routing.routing

        fun Application.api() {
            routing {
                $mount
            }
        }

        fun Route.itemModule() {
            get("/items") { $handler }
            post("/items") { list() }
        }

        private suspend fun RoutingContext.list() {
            call.respondText("")
        }

        fun outcome(): Outcome<Int, $error> = Outcome()

        fun refused(): Outcome<Int, Refusal> = Outcome()

        fun attempt()$attempt
        """.trimIndent() + "\n"

    private fun sharedApi(mount: String, attempt: String): String =
        """
        package sample

        import dev.pmcb.conventions.result.Result
        import io.ktor.server.application.Application
        import io.ktor.server.response.respondText
        import io.ktor.server.routing.Route
        import io.ktor.server.routing.RoutingContext
        import io.ktor.server.routing.get
        import io.ktor.server.routing.routing

        fun Application.api() {
            routing {
                $mount
            }
        }

        fun Route.itemRoutes() {
            get("/items") { list() }
        }

        private suspend fun RoutingContext.list() {
            call.respondText("")
        }

        fun count(): $attempt
        """.trimIndent() + "\n"

    private fun work(transaction: String, parse: String): String =
        """
        package sample

        import fixture.Transactor
        import io.ktor.server.application.ApplicationCall
        import kotlinx.coroutines.CoroutineDispatcher
        import kotlinx.coroutines.withContext

        suspend fun work(
            transactor: Transactor,
            dispatcher: CoroutineDispatcher,
        ): Int = $transaction

        fun limit(call: ApplicationCall): Any? = call.request.queryParameters["limit"]$parse
        """.trimIndent() + "\n"

    private fun limit(parse: String): String =
        """
        package sample

        import io.ktor.server.application.ApplicationCall

        fun limit(call: ApplicationCall): Int? = call.request.queryParameters["limit"]$parse
        """.trimIndent() + "\n"

    private companion object {
        val ktorDependencies =
            """
            dependencies {
                implementation(conventions.ktor.server.core)
                implementation(conventions.kotlinx.coroutines.core)
            }
            """.trimIndent()

        val frameworkRules =
            """
            conventions:
              RouteDispatcherShape:
                routeFunctionSuffix: 'Module'
              SealedResultError:
                resultTypes: ['fixture.Outcome']
              SilentQueryParam:
                excludes: ['**/Fixture.kt']
                queryParserFunction: 'fixture.intParam'
                queryParserFunctions: ['fixture.longParam']
              TransactorInWithContext:
                active: true
                transactionType: 'fixture.Transactor'
            """.trimIndent() + "\n"
    }
}
